package dev.nimex.omniplayer.auto

import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaConstants
import androidx.media3.session.SessionError
import dev.nimex.omniplayer.api.Album
import dev.nimex.omniplayer.api.ApiException
import dev.nimex.omniplayer.api.Artist
import dev.nimex.omniplayer.api.OmniApi
import dev.nimex.omniplayer.api.Track
import dev.nimex.omniplayer.api.UnauthorizedException
import dev.nimex.omniplayer.data.OmniDatabase
import dev.nimex.omniplayer.data.RoomOfflineLibrary
import dev.nimex.omniplayer.downloads.Downloads
import dev.nimex.omniplayer.playback.Connectivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.serialization.SerializationException
import java.io.IOException

/** No se ha podido abrir una carpeta del coche: [message] se enseña en la pantalla del coche. */
@OptIn(UnstableApi::class)
class BrowseException(message: String, val code: Int = SessionError.ERROR_IO) : Exception(message)

/** Canciones para poner en cola y en cuál empezar. */
data class AutoQueue(val tracks: List<Track>, val startIndex: Int)

/** El coche suena como «android-auto» en las escuchas; el resto, como «android». */
fun playClient(fromCar: Boolean): String = if (fromCar) "android-auto" else "android"

/** ¿Es Android Auto (la app del móvil que proyecta en el coche)? */
fun isCarPackage(packageName: String): Boolean = packageName == ANDROID_AUTO_PACKAGE

const val ANDROID_AUTO_PACKAGE = "com.google.android.projection.gearhead"

/** Interfaz del sistema (controles multimedia de la barra y la pantalla de bloqueo). */
const val SYSTEM_UI_PACKAGE = "com.android.systemui"

/** App de Google (Asistente: «pon … en OmniPlayer»). */
const val GOOGLE_APP_PACKAGE = "com.google.android.googlequicksearchbox"

/**
 * ¿Puede un controlador ver la biblioteca (navegar, buscar, poner carpetas o buscar por voz)? Solo la propia app, el
 * coche (Android Auto o Automotive), el sistema (la notificación, SystemUI, el uid del sistema o quien tenga
 * `MEDIA_CONTENT_CONTROL`) y el Asistente de Google. Los demás (otras apps, auriculares y Bluetooth) siguen teniendo
 * play, pausa, saltar y reanudar, pero no ven nada de la biblioteca de la cuenta.
 */
fun canBrowseLibrary(
    packageName: String,
    ownPackage: String,
    carController: Boolean,
    systemController: Boolean,
    mediaContentControl: Boolean,
): Boolean =
    packageName == ownPackage ||
        carController || isCarPackage(packageName) ||
        systemController || packageName == SYSTEM_UI_PACKAGE || mediaContentControl ||
        packageName == GOOGLE_APP_PACKAGE

/**
 * Árbol que se navega desde Android Auto. Ids:
 * - Carpetas: `root`, `home` (Tu mix y álbumes recientes), `likes`, `playlists`, `playlist:<id>`, `downloaded`,
 *   `downloaded:all`, `downloaded:<colección>`, `artists`, `artist:<id>`, `albums`, `album:<id>`.
 * - Canciones: `<carpeta>#<id de la canción>` (al elegirla suena la carpeta entera desde ella) o `track:<id>`
 *   (suelta, p. ej. en la búsqueda). Los ids del servidor no llevan `#`.
 *
 * Sin red (o sin sesión con la que pedir al servidor, [canUseServer]) solo se ve lo descargado y nunca se llama al
 * servidor; los «me gusta», álbumes y listas descargados se siguen abriendo por su id normal.
 */
@OptIn(UnstableApi::class)
class BrowseTree(
    private val api: OmniApi,
    db: OmniDatabase,
    private val connectivity: Connectivity,
    private val canUseServer: () -> Boolean = { true },
    private val clock: () -> Long = { SystemClock.elapsedRealtime() },
) {
    private val offline = RoomOfflineLibrary(db)

    /**
     * Canciones de cada carpeta tal y como se enseñaron en el coche (durante [SHOWN_TTL_MS]): al elegir una, suena lo
     * que se vio (p. ej. el mix de Inicio) aunque el servidor haya cambiado mientras.
     */
    private val shown = HashMap<String, Pair<Long, List<Track>>>()

    /**
     * Sube con cada [forget]: una carpeta que se estaba pidiendo cuando cambió la cuenta no se apunta (si no, la cuenta
     * nueva podría poner en cola el mix de la anterior).
     */
    private var generation = 0L

    /** Olvida lo enseñado (al cambiar de cuenta). */
    fun forget() = synchronized(shown) {
        generation++
        shown.clear()
    }

    private fun generation(): Long = synchronized(shown) { generation }

    /** Apunta lo enseñado de [folder] si la cuenta no ha cambiado desde [since]; de paso quita lo caducado. */
    private fun remember(folder: String, tracks: List<Track>, since: Long): List<Track> {
        synchronized(shown) {
            if (since != generation) return tracks
            val now = clock()
            shown.entries.removeAll { now - it.value.first > SHOWN_TTL_MS }
            shown[folder] = now to tracks
        }
        return tracks
    }

    /** Número de carpetas apuntadas (para las pruebas). */
    internal fun shownCount(): Int = synchronized(shown) { shown.size }

    private fun recalled(folder: String): List<Track>? = synchronized(shown) {
        val (at, tracks) = shown[folder] ?: return null
        if (clock() - at > SHOWN_TTL_MS) {
            shown.remove(folder)
            return null
        }
        tracks
    }

    fun online(): Boolean = connectivity.online.value && canUseServer()

    suspend fun root(): MediaItem = folder(ROOT, "OmniPlayer", mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)

    /** Hijos de [parentId], página [page] de [pageSize] (sin paginar, como mucho [MAX_ITEMS]). */
    suspend fun children(parentId: String, page: Int = 0, pageSize: Int = Int.MAX_VALUE): List<MediaItem> {
        val size = pageSize.coerceIn(1, MAX_ITEMS)
        val start = page.toLong().coerceAtLeast(0) * size
        if (start > Int.MAX_VALUE) return emptyList()
        if (parentId == ALBUMS) {
            requireOnline()
            return remote { api.albums(start.toInt(), size, "title") }.map(::albumFolder)
        }
        val all = allChildren(parentId)
        return all.drop(start.toInt()).take(size)
    }

    private suspend fun allChildren(parentId: String): List<MediaItem> {
        val since = generation()
        return allChildren(parentId, since)
    }

    private suspend fun allChildren(parentId: String, since: Long): List<MediaItem> = when {
        parentId == ROOT -> if (online()) {
            listOf(
                folder(HOME, "Inicio"),
                folder(LIKES, "Tus me gusta", mediaType = MediaMetadata.MEDIA_TYPE_PLAYLIST),
                folder(PLAYLISTS, "Listas", mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS, grid = true),
                folder(DOWNLOADED, "Descargado"),
                folder(ARTISTS, "Artistas", mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS, grid = true),
                folder(ALBUMS, "Álbumes", mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS, grid = true),
            )
        } else {
            listOf(folder(DOWNLOADED, "Descargado"))
        }
        parentId == HOME -> {
            requireOnline()
            val mix = remote { api.mix().tracks }
            val recent = remote { api.recentAlbums() }
            songs(HOME, remember(HOME, mix, since)) + recent.map(::albumFolder)
        }
        parentId == PLAYLISTS -> {
            requireOnline()
            val own = remote { api.playlists() }
            // Las guardadas de otras personas van después; si fallan solo ellas, se sirven las propias.
            val saved = try {
                remote { api.savedPlaylists() }
            } catch (e: BrowseException) {
                emptyList()
            }
            (own.map { it to false } + saved.map { it to true }).map { (it, theirs) ->
                val count = "${it.trackCount} canciones"
                folder(
                    "$PLAYLIST${it.id}", it.name,
                    subtitle = if (theirs && it.owner != null) "de ${it.owner.name} · $count" else count,
                    coverTrackId = it.coverTrackIds.firstOrNull(), mediaType = MediaMetadata.MEDIA_TYPE_PLAYLIST,
                )
            }
        }
        parentId == ARTISTS -> {
            requireOnline()
            remote { api.artists() }.map(::artistFolder)
        }
        parentId.startsWith(ARTIST) -> {
            requireOnline()
            remote { api.artist(parentId.removePrefix(ARTIST)) }.second.map(::albumFolder)
        }
        parentId == DOWNLOADED -> {
            val collections = offline.collections.first().filterNot { it.key.startsWith("track:") }
            listOf(folder(DOWNLOADED_ALL, "Todas las canciones", mediaType = MediaMetadata.MEDIA_TYPE_PLAYLIST)) +
                collections.map {
                    folder(
                        "$DOWNLOADED_PREFIX${it.key}", it.title, coverTrackId = it.coverTrackId,
                        mediaType = if (it.key.startsWith("album:")) {
                            MediaMetadata.MEDIA_TYPE_ALBUM
                        } else {
                            MediaMetadata.MEDIA_TYPE_PLAYLIST
                        },
                    )
                }
        }
        else -> songs(parentId, remember(parentId, collectionTracks(parentId) ?: throw unknown(), since))
    }

    /**
     * Cola para un id elegido en el coche; null si el id no es del árbol (p. ej. el id de canción que manda la
     * propia app). Una canción de una carpeta pone la carpeta entera desde ella; una carpeta, desde el principio.
     */
    suspend fun queueFor(mediaId: String): AutoQueue? {
        if (mediaId.startsWith(TRACK)) return AutoQueue(listOf(track(mediaId.removePrefix(TRACK))), 0)
        val hash = mediaId.lastIndexOf('#')
        if (hash < 0) {
            val tracks = collectionTracks(mediaId) ?: return null
            return AutoQueue(tracks, 0)
        }
        val parent = mediaId.substring(0, hash)
        val trackId = mediaId.substring(hash + 1)
        val tracks = recalled(parent) ?: collectionTracks(parent) ?: return null
        val index = tracks.indexOfFirst { it.id == trackId }
        // La carpeta ha cambiado desde que se enseñó: suena solo la canción.
        if (index < 0) return AutoQueue(listOf(track(trackId)), 0)
        return AutoQueue(tracks, index)
    }

    /** Canciones de una carpeta de canciones; null si [id] no lo es. */
    private suspend fun collectionTracks(id: String): List<Track>? = when {
        id == HOME -> {
            requireOnline()
            remote { api.mix().tracks }
        }
        id == LIKES -> serverOrDownloaded(Downloads.LIKES) { api.likedTracks() }
        id.startsWith(PLAYLIST) ->
            serverOrDownloaded(id) { api.playlist(id.removePrefix(PLAYLIST)).entries.map { it.track } }
        id.startsWith(ALBUM) -> serverOrDownloaded(id) { api.album(id.removePrefix(ALBUM)).second }
        id == DOWNLOADED_ALL -> offline.downloadedTracks.first()
        id.startsWith(DOWNLOADED_PREFIX) -> offline.tracksOf(id.removePrefix(DOWNLOADED_PREFIX))
        else -> null
    }

    /** Con red, del servidor; sin ella, lo descargado de la colección [key] (si no hay nada, «sin conexión»). */
    private suspend fun serverOrDownloaded(key: String, fetch: suspend () -> List<Track>): List<Track> {
        if (online()) return remote { fetch() }
        val local = offline.tracksOf(key)
        if (local.isEmpty()) throw offlineError()
        return local
    }

    private suspend fun track(id: String): Track {
        if (online()) return remote { api.track(id) }
        return offline.downloadedTracks.first().firstOrNull { it.id == id } ?: throw offlineError()
    }

    private fun requireOnline() {
        if (!online()) throw offlineError()
    }

    private fun offlineError() = BrowseException("Sin conexión. Solo puedes escuchar lo descargado.")

    private fun unknown() = BrowseException("No se encuentra.", SessionError.ERROR_BAD_VALUE)

    // --- elementos ---

    /** Portada por `CoverProvider` (`content://`): el coche la carga en su proceso, sin nuestro Bearer. */
    private fun cover(trackId: String?): Uri? = trackId?.let { CoverProvider.uriFor(it) }

    /**
     * Canción del árbol. Sin la `Track` entera en los extras (el coche manda solo el id y la lista viaja por binder):
     * al elegirla, [queueFor] la vuelve a buscar.
     */
    internal fun song(id: String, track: Track): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .setAlbumTitle(track.album)
            .setTrackNumber(track.trackNo)
            .setDiscNumber(track.discNo)
            .setDurationMs(track.durationMs)
            .setArtworkUri(if (track.hasCover) cover(track.id) else null)
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .build()
        return MediaItem.Builder().setMediaId(id).setMediaMetadata(metadata).build()
    }

    private fun songs(parent: String, tracks: List<Track>) = tracks.map { song("$parent#${it.id}", it) }

    internal fun albumFolder(album: Album, playable: Boolean = false): MediaItem = folder(
        "$ALBUM${album.id}", album.title, subtitle = album.artist, coverTrackId = album.coverTrackId,
        mediaType = MediaMetadata.MEDIA_TYPE_ALBUM, playable = playable,
    )

    internal fun artistFolder(artist: Artist): MediaItem = folder(
        "$ARTIST${artist.id}", artist.name, coverTrackId = artist.coverTrackId,
        mediaType = MediaMetadata.MEDIA_TYPE_ARTIST, grid = true,
    )

    /**
     * Carpeta navegable (o, con [playable], un elemento que suena entero al elegirlo, sin abrirse). [grid]: sus
     * hijos se enseñan en cuadrícula.
     */
    private fun folder(
        id: String,
        title: String,
        subtitle: String? = null,
        coverTrackId: String? = null,
        mediaType: Int = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
        grid: Boolean = false,
        playable: Boolean = false,
    ): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setArtist(subtitle)
            .setArtworkUri(cover(coverTrackId))
            .setIsBrowsable(!playable)
            .setIsPlayable(playable)
            .setMediaType(mediaType)
        if (grid) {
            metadata.setExtras(
                Bundle().apply {
                    putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE, MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM)
                    putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE, MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM)
                },
            )
        }
        return MediaItem.Builder().setMediaId(id).setMediaMetadata(metadata.build()).build()
    }

    companion object {
        const val ROOT = "root"
        const val HOME = "home"
        const val LIKES = "likes"
        const val PLAYLISTS = "playlists"
        const val PLAYLIST = "playlist:"
        const val DOWNLOADED = "downloaded"
        const val DOWNLOADED_PREFIX = "downloaded:"
        const val DOWNLOADED_ALL = "downloaded:all"
        const val ARTISTS = "artists"
        const val ARTIST = "artist:"
        const val ALBUMS = "albums"
        const val ALBUM = "album:"
        const val TRACK = "track:"

        /** Cuánto vale lo enseñado de una carpeta para elegir una canción. */
        const val SHOWN_TTL_MS = 10 * 60 * 1000L

        /** Lo más que se manda al coche de una vez (y lo más que deja pedir el servidor por página). */
        const val MAX_ITEMS = 500
    }
}

/** Llama al servidor: los fallos se convierten en [BrowseException] con un mensaje para el coche. */
@OptIn(UnstableApi::class)
internal suspend fun <T> remote(block: suspend () -> T): T = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (e: UnauthorizedException) {
    throw BrowseException(
        "Tu sesión ha caducado. Abre OmniPlayer en el móvil para volver a entrar.",
        SessionError.ERROR_SESSION_AUTHENTICATION_EXPIRED,
    )
} catch (e: ApiException) {
    throw BrowseException("No se ha podido cargar: ${e.message}")
} catch (e: SerializationException) {
    throw BrowseException("No se ha podido cargar: respuesta del servidor no válida.")
} catch (e: IOException) {
    throw BrowseException("No se ha podido cargar. Comprueba la conexión.")
}
