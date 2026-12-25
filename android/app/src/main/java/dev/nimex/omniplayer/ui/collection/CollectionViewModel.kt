package dev.nimex.omniplayer.ui.collection

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.nimex.omniplayer.api.LibraryApi
import dev.nimex.omniplayer.api.PlaylistDetail
import dev.nimex.omniplayer.api.PlaylistEntry
import dev.nimex.omniplayer.api.PlaylistOwner
import dev.nimex.omniplayer.api.Track
import dev.nimex.omniplayer.data.OfflineLibrary
import dev.nimex.omniplayer.downloads.DownloadControls
import dev.nimex.omniplayer.downloads.Downloads
import dev.nimex.omniplayer.likes.Likes
import dev.nimex.omniplayer.playback.Connectivity
import dev.nimex.omniplayer.playlists.Playlists
import dev.nimex.omniplayer.ui.Messages
import dev.nimex.omniplayer.ui.attempt
import dev.nimex.omniplayer.ui.components.formatDuration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class CollectionKind { ALBUM, PLAYLIST, LIKES, MIX }

/** Estado del botón «Descargar» / «Descargado» de una colección. */
data class DownloadUi(
    val marked: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val failed: Int = 0,
    val busy: Boolean = false,
) {
    val complete: Boolean get() = marked && total > 0 && done >= total
}

data class CollectionState(
    val label: String = "",
    val title: String = "",
    val subtitle: String = "",
    val coverTrackId: String? = null,
    val tracks: List<Track> = emptyList(),
    val loading: Boolean = true,
    val error: String? = null,
    val offline: Boolean = false,
    val download: DownloadUi = DownloadUi(),
    /** Dueño de la lista si es de otra persona (o el tuyo); null en álbumes y «Tus me gusta». */
    val owner: PlaylistOwner? = null,
    /** Lista tuya (o sin dueño): puedes hacerla pública. */
    val mine: Boolean = true,
    val isPublic: Boolean = false,
    /** Lista de otra persona guardada en tu biblioteca. */
    val saved: Boolean = false,
    /** Entradas de la lista, en orden (vacía fuera de las listas); su `id` es la identidad, no la de la canción. */
    val entries: List<PlaylistEntry> = emptyList(),
    /** Artista del álbum (null fuera de los álbumes). */
    val artistId: String? = null,
    val isPlaylist: Boolean = false,
    /** Lo que se ve viene de lo descargado, no del servidor. */
    val cached: Boolean = false,
) {
    /** Solo una lista tuya y con red se puede reordenar, vaciar, renombrar o borrar. */
    val editable: Boolean get() = isPlaylist && mine && !offline && !cached && error == null
}

/** Álbum, lista o «Tus me gusta»: cabecera, canciones, descarga y ♥. Sin red, lo descargado de la colección. */
class CollectionViewModel(
    private val kind: CollectionKind,
    private val id: String?,
    private val api: LibraryApi,
    private val connectivity: Connectivity,
    private val offline: OfflineLibrary,
    private val downloads: DownloadControls,
    private val likes: Likes,
    private val messages: Messages,
    /** Ámbito de la app para el ♥ (null en las pruebas: el del `ViewModel`). */
    private val appScope: CoroutineScope? = null,
    /** Tu id de usuario: una lista con otro dueño es ajena. */
    private val myId: String? = null,
    /** Edición de listas (null en las pruebas que no la usan). */
    private val playlists: Playlists? = null,
) : ViewModel() {
    val key: String = when (kind) {
        CollectionKind.ALBUM -> "album:$id"
        CollectionKind.PLAYLIST -> "playlist:$id"
        CollectionKind.LIKES -> Downloads.LIKES
        CollectionKind.MIX -> Downloads.MIX
    }

    private val _state = MutableStateFlow(
        CollectionState(
            label = when (kind) {
                CollectionKind.ALBUM -> "Álbum"
                CollectionKind.PLAYLIST -> "Lista"
                CollectionKind.LIKES -> "Lista"
                CollectionKind.MIX -> "Lista"
            },
            title = when (kind) {
                CollectionKind.LIKES -> "Tus me gusta"
                CollectionKind.MIX -> MIX_TITLE
                else -> ""
            },
        ),
    )
    val state: StateFlow<CollectionState> = _state.asStateFlow()

    val liked: StateFlow<Set<String>> = likes.liked

    /** Número de la última edición mandada: la respuesta de una anterior ya no pisa el estado. */
    private var editVersion = 0

    /** Orden (por entrada) que tiene el servidor, o el último que se le ha mandado. */
    private var sentOrder: List<Long>? = emptyList()

    /** Hay movimientos sin soltar: lo que llegue del servidor no toca el orden de la pantalla. */
    private var dragging = false
    private val queue = ArrayDeque<Edit>()
    private var running = false

    /** Llegó una lista nueva del servidor mientras había ediciones o una lectura en curso: se vuelve a leer al terminar. */
    private var pendingReload = false

    val downloadedIds: StateFlow<Set<String>> =
        offline.doneIds.stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    init {
        viewModelScope.launch {
            combine(downloads.isMarked(key), downloads.progressOf(key)) { marked, p -> marked to p }
                .collect { (marked, p) ->
                    _state.update {
                        it.copy(
                            download = it.download.copy(
                                marked = marked, done = p.done, total = p.total, failed = p.failed,
                            ),
                        )
                    }
                }
        }
        if (kind == CollectionKind.PLAYLIST && playlists != null) {
            viewModelScope.launch {
                playlists.changed.collect { if (it.id == id) onAddedElsewhere(it) }
            }
        }
        load()
    }

    /** Se han añadido canciones a esta lista desde otra pantalla: si no hay nada en curso se aplica, si no se relee al terminar. */
    private fun onAddedElsewhere(p: PlaylistDetail) {
        if (running || queue.isNotEmpty() || dragging || _state.value.loading) {
            pendingReload = true
            return
        }
        // Una lectura anterior que aún no haya vuelto sería vieja.
        editVersion++
        applyDetail(p)
    }

    private fun reloadIfPending() {
        if (pendingReload && !running && queue.isEmpty() && !dragging) {
            pendingReload = false
            load()
        }
    }

    fun load() {
        viewModelScope.launch {
            doLoad()
            reloadIfPending()
        }
    }

    private suspend fun doLoad() {
        val online = connectivity.online.value
        val version = editVersion
        _state.update { it.copy(loading = true, error = null, offline = !online) }
        val loaded = if (online) attempt { fetch() } else null
        if (loaded != null) {
            // Si hubo ediciones mientras se leía, la lectura puede ser vieja: no se aplica.
            if (version != editVersion || running || queue.isNotEmpty()) {
                _state.update { it.copy(loading = false) }
                return
            }
            sentOrder = loaded.entries.map { it.id }
            _state.update {
                val base = loaded.copy(loading = false, download = it.download, label = it.label)
                if (dragging) base.copy(entries = it.entries, tracks = it.tracks) else base
            }
            return
        }
        // Sin red (o el servidor no responde): lo descargado de esta colección.
        val tracks = attempt { offline.tracksOf(key) }.orEmpty()
        val stored = attempt { offline.collections.first().firstOrNull { it.key == key } }
        // Mismas guardas que con lo leído: si hubo ediciones o se está arrastrando, esto ya es viejo.
        if (version != editVersion || running || queue.isNotEmpty() || dragging) {
            _state.update { it.copy(loading = false) }
            return
        }
        val title = stored?.title
        val ownerName = stored?.ownerName
        _state.update {
            it.copy(
                loading = false,
                offline = !online,
                title = title ?: it.title.ifEmpty { tracks.firstOrNull()?.album.orEmpty() },
                subtitle = if (kind == CollectionKind.MIX) mixSubtitle(tracks) else countLabel(tracks.size),
                coverTrackId = it.coverTrackId ?: tracks.firstOrNull { t -> t.hasCover }?.id,
                tracks = tracks,
                // Lo que había en pantalla (quizá un orden que el servidor rechazó) ya no vale.
                entries = emptyList(),
                cached = true,
                isPlaylist = kind == CollectionKind.PLAYLIST,
                // Sin red no se sabe el id del dueño: solo se muestra su nombre.
                owner = ownerName?.let { n -> PlaylistOwner("", n) },
                mine = ownerName == null,
                error = when {
                    tracks.isNotEmpty() -> null
                    online -> "No se ha podido cargar."
                    else -> "Sin conexión: esto no está descargado."
                },
            )
        }
    }

    private suspend fun fetch(): CollectionState = when (kind) {
        CollectionKind.ALBUM -> {
            val (album, tracks) = api.album(id!!)
            CollectionState(
                title = album.title,
                subtitle = listOfNotNull(album.artist, album.year?.toString(), countLabel(tracks.size))
                    .joinToString(" · "),
                coverTrackId = album.coverTrackId ?: tracks.firstOrNull { it.hasCover }?.id,
                tracks = tracks,
                artistId = album.artistId,
            )
        }
        CollectionKind.PLAYLIST -> {
            val p = api.playlist(id!!)
            val tracks = p.entries.map { it.track }
            CollectionState(
                title = p.name,
                subtitle = "${countLabel(tracks.size)} · ${formatDuration(p.durationMs)}",
                coverTrackId = p.coverTrackIds.firstOrNull() ?: tracks.firstOrNull { it.hasCover }?.id,
                tracks = tracks,
                owner = p.owner,
                mine = p.owner == null || p.owner.id == myId,
                isPublic = p.isPublic,
                saved = p.saved,
                entries = p.entries,
                isPlaylist = true,
            )
        }
        CollectionKind.LIKES -> {
            val tracks = api.likedTracks()
            CollectionState(
                title = "Tus me gusta",
                subtitle = countLabel(tracks.size),
                coverTrackId = tracks.firstOrNull { it.hasCover }?.id,
                tracks = tracks,
            )
        }
        CollectionKind.MIX -> {
            val mix = api.mix()
            generatedFor = mix.generatedFor
            CollectionState(
                title = MIX_TITLE,
                subtitle = mixSubtitle(mix.tracks),
                coverTrackId = mix.tracks.firstOrNull { it.hasCover }?.id,
                tracks = mix.tracks,
            )
        }
    }

    /** Fecha (`yyyy-MM-dd`) del mix que se ve; null hasta que se lee del servidor. */
    private var generatedFor: String? = null

    /** Mientras se guarda el mix como lista: un segundo toque no crea otra. */
    private var saving = false

    /** «Guardar como lista»: crea «Mix del <día> de <mes>» con todas las canciones y llama a [onCreated] con su id. */
    fun saveMixAsList(onCreated: (String) -> Unit) {
        val date = generatedFor ?: return
        val tracks = _state.value.tracks
        if (kind != CollectionKind.MIX || tracks.isEmpty() || playlists == null) return
        if (saving) return
        saving = true
        viewModelScope.launch {
            try {
                val name = mixListName(date)
                val created = playlists.create(name) ?: return@launch
                if (playlists.addTracks(created.id, name, tracks) != null) onCreated(created.id)
            } finally {
                saving = false
            }
        }
    }

    /** Cambia el orden solo en pantalla, mientras se arrastra; [commitOrder] lo manda. */
    fun move(from: Int, to: Int) {
        _state.update { s ->
            if (from !in s.entries.indices || to !in s.entries.indices || from == to) return@update s
            dragging = true
            val next = s.entries.toMutableList().apply { add(to, removeAt(from)) }
            s.copy(entries = next, tracks = next.map { it.track })
        }
    }

    /** Al soltar: manda el orden actual si es distinto del que tiene el servidor. */
    fun commitOrder() {
        if (!dragging) return
        dragging = false
        val ids = _state.value.entries.map { it.id }
        if (ids == sentOrder) { reloadIfPending(); return }
        sentOrder = ids
        enqueue(Edit(reorder = true) { playlists?.reorder(id!!, ids) })
    }

    /** «Subir» (-1) y «Bajar» (+1): mover y mandar de una vez. */
    fun moveBy(index: Int, delta: Int) {
        move(index, index + delta)
        commitOrder()
    }

    fun removeEntry(entryId: Long) {
        val before = _state.value.entries
        if (before.none { it.id == entryId }) return
        val next = before.filter { it.id != entryId }
        _state.update { it.copy(entries = next, tracks = next.map { e -> e.track }) }
        sentOrder = sentOrder?.filter { it != entryId }
        enqueue(Edit(reorder = false) { playlists?.removeEntry(id!!, entryId) })
    }

    private class Edit(val reorder: Boolean, val send: suspend () -> PlaylistDetail?)

    /**
     * Las ediciones van de una en una: si llega otra mientras una está en vuelo, espera su turno
     * (y una orden nueva sustituye a otra orden que aún no se ha mandado). Así el servidor acaba
     * con lo último que se mandó.
     */
    private fun enqueue(edit: Edit) {
        editVersion++
        if (edit.reorder && queue.lastOrNull()?.reorder == true) queue.removeLast()
        queue.addLast(edit)
        if (!running) pump()
    }

    private fun pump() {
        running = true
        viewModelScope.launch {
            var last: PlaylistDetail? = null
            var failed = false
            try {
                while (queue.isNotEmpty()) {
                    val detail = queue.removeFirst().send()
                    if (detail == null) { failed = true; break }
                    last = detail
                }
            } finally {
                if (failed) queue.clear()
                running = false
            }
            if (failed) {
                pendingReload = false
                // El servidor no tiene lo que se ve: vuelve a leerlo (Playlists ya ha avisado).
                sentOrder = null
                load()
            } else {
                if (last != null && !dragging) applyDetail(last)
                reloadIfPending()
            }
        }
    }

    fun rename(name: String) {
        viewModelScope.launch {
            if (playlists?.rename(id!!, name) == true) _state.update { it.copy(title = name) }
        }
    }

    /** Borra la lista y, si ha ido bien, llama a [onDeleted] (para salir de la pantalla). */
    fun delete(onDeleted: () -> Unit) {
        viewModelScope.launch {
            if (playlists?.delete(id!!) == true) onDeleted()
        }
    }

    private fun applyDetail(p: PlaylistDetail) {
        val tracks = p.entries.map { it.track }
        sentOrder = p.entries.map { it.id }
        _state.update {
            it.copy(
                entries = p.entries,
                tracks = tracks,
                subtitle = "${countLabel(tracks.size)} · ${formatDuration(p.durationMs)}",
                coverTrackId = p.coverTrackIds.firstOrNull() ?: tracks.firstOrNull { t -> t.hasCover }?.id,
            )
        }
    }

    /** «Descargar» marca la colección; «Descargado» la quita del móvil. */
    fun toggleDownload() {
        val s = _state.value
        if (s.download.busy) return
        viewModelScope.launch {
            _state.update { it.copy(download = it.download.copy(busy = true)) }
            try {
                if (s.download.marked) {
                    downloads.unmark(key)
                } else {
                    downloads.mark(key, s.title, s.coverTrackId, ownerName = s.owner?.name.takeIf { !s.mine })
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                messages.show("No se ha podido descargar. Comprueba la conexión.")
            } finally {
                _state.update { it.copy(download = it.download.copy(busy = false)) }
            }
        }
    }

    /** Hace pública o privada una lista tuya; si el servidor no responde, el interruptor vuelve atrás. */
    fun setPublic(value: Boolean) {
        val before = _state.value.isPublic
        if (before == value) return
        _state.update { it.copy(isPublic = value) }
        viewModelScope.launch {
            try {
                api.setPlaylistPublic(id!!, value)
                messages.show(if (value) "Ahora la lista es pública" else "Ahora la lista es privada")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(isPublic = before) }
                messages.show("No se ha podido cambiar. Comprueba la conexión.")
            }
        }
    }

    /** Guarda o quita de tu biblioteca una lista de otra persona; al quitarla también se borra su descarga. */
    fun toggleSaved() {
        val s = _state.value
        val save = !s.saved
        viewModelScope.launch {
            try {
                if (save) {
                    api.savePlaylist(id!!)
                } else {
                    api.unsavePlaylist(id!!)
                    if (s.download.marked) downloads.unmark(key)
                }
                _state.update { it.copy(saved = save) }
                messages.show(if (save) "Guardada en tu biblioteca" else "Quitada de tu biblioteca")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                messages.show("No se ha podido cambiar. Comprueba la conexión.")
            }
        }
    }

    fun downloadTrack(track: Track) {
        viewModelScope.launch { downloadSingleTrack(downloads, messages, track) }
    }

    /** En [likeScope] (el de la app): el ♥ se apunta aunque se salga de la pantalla. */
    fun toggleLike(track: Track) {
        likeScope.launch { likes.set(track.id, track.id !in likes.liked.value) }
    }

    private val likeScope get() = appScope ?: viewModelScope
}

/** «Descargar esta canción»: marca `track:<id>` y avisa de cómo ha ido. */
suspend fun downloadSingleTrack(downloads: DownloadControls, messages: Messages, track: Track) {
    try {
        downloads.mark("track:${track.id}", track.title, track.id.takeIf { track.hasCover })
        messages.show("Descargando «${track.title}»")
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        messages.show("No se ha podido descargar. Comprueba la conexión.")
    }
}

const val MIX_TITLE = "Tu mix del día"
private const val MIX_TEXT = "Lo que más escuchas y cosas parecidas de tu biblioteca. Cambia cada día."

private fun mixSubtitle(tracks: List<Track>): String {
    val ms = tracks.sumOf { it.durationMs ?: 0L }
    return "$MIX_TEXT · ${countLabel(tracks.size)} · ${formatDuration(ms)}"
}

private val MONTHS = listOf(
    "enero", "febrero", "marzo", "abril", "mayo", "junio",
    "julio", "agosto", "septiembre", "octubre", "noviembre", "diciembre",
)

/** «2026-12-25» -> «Mix del 25 de diciembre» (sin zona horaria: es la fecha tal cual). */
fun mixListName(generatedFor: String): String {
    val parts = generatedFor.take(10).split("-")
    val month = parts.getOrNull(1)?.toIntOrNull()?.let { MONTHS.getOrNull(it - 1) }
    val day = parts.getOrNull(2)?.toIntOrNull()
    return if (month != null && day != null) "Mix del $day de $month" else "Mix del día"
}

fun countLabel(n: Int) = if (n == 1) "1 canción" else "$n canciones"
