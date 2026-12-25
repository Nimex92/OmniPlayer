package dev.nimex.omniplayer.auto

import androidx.media3.common.MediaItem
import dev.nimex.omniplayer.api.OmniApi
import dev.nimex.omniplayer.data.OmniDatabase
import dev.nimex.omniplayer.data.RoomOfflineLibrary
import dev.nimex.omniplayer.playback.Connectivity
import kotlinx.coroutines.flow.first

/**
 * Búsqueda desde el coche (texto o voz). Con red, `/search`: canciones (`track:<id>`, suena esa), álbumes
 * (`album:<id>`, suena el álbum entero) y artistas (`artist:<id>`, se abren). Sin red (o sin sesión con la que
 * pedir al servidor), solo en lo descargado y sin llamar al servidor. Con el texto en blanco no busca.
 */
class AutoSearch(
    private val api: OmniApi,
    db: OmniDatabase,
    private val connectivity: Connectivity,
    private val canUseServer: () -> Boolean = { true },
) {
    private val offline = RoomOfflineLibrary(db)
    private val tree = BrowseTree(api, db, connectivity, canUseServer)

    private fun online() = connectivity.online.value && canUseServer()

    suspend fun search(query: String): List<MediaItem> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        if (!online()) return offline.search(q).map { tree.song("${BrowseTree.TRACK}${it.id}", it) }
        val result = remote { api.search(q) }
        return result.tracks.map { tree.song("${BrowseTree.TRACK}${it.id}", it) } +
            result.albums.map { tree.albumFolder(it, playable = true) } +
            result.artists.map(tree::artistFolder)
    }

    /**
     * «Pon … en OmniPlayer» por voz: las canciones encontradas (o, si no hay, el primer álbum). Sin texto, el mix
     * con red y todo lo descargado sin ella. Null si no hay nada que poner.
     */
    suspend fun queueForVoice(query: String): AutoQueue? {
        val q = query.trim()
        val tracks = when {
            q.isEmpty() && online() -> remote { api.mix().tracks }
            q.isEmpty() -> offline.downloadedTracks.first()
            !online() -> offline.search(q)
            else -> {
                val result = remote { api.search(q) }
                result.tracks.ifEmpty {
                    val album = result.albums.firstOrNull()
                    if (album != null) remote { api.album(album.id) }.second else emptyList()
                }
            }
        }
        return tracks.takeIf { it.isNotEmpty() }?.let { AutoQueue(it, 0) }
    }
}
