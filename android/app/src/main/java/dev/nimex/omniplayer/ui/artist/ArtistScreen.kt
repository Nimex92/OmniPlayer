package dev.nimex.omniplayer.ui.artist

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.nimex.omniplayer.ui.LocalDeps
import dev.nimex.omniplayer.ui.components.BackBar
import dev.nimex.omniplayer.ui.components.CollectionHeader
import dev.nimex.omniplayer.ui.components.CoverCard
import dev.nimex.omniplayer.ui.components.ErrorBox
import dev.nimex.omniplayer.ui.components.Loading
import dev.nimex.omniplayer.ui.components.OfflineBanner
import dev.nimex.omniplayer.ui.components.SectionTitle
import dev.nimex.omniplayer.ui.components.TrackRow
import dev.nimex.omniplayer.ui.components.shelf
import dev.nimex.omniplayer.ui.components.trackOptions

@Composable
fun ArtistScreen(id: String, onBack: () -> Unit, onOpenAlbum: (String) -> Unit) {
    val deps = LocalDeps.current
    val vm: ArtistViewModel = viewModel { 
        ArtistViewModel(id, deps.api, deps.connectivity, deps.offline, deps.likes, deps.downloads, deps.messages, deps.appScope)
    }
    val s by vm.state.collectAsStateWithLifecycle()
    val liked by vm.liked.collectAsStateWithLifecycle()
    val done by vm.downloadedIds.collectAsStateWithLifecycle()
    val now by deps.player.nowPlaying.collectAsStateWithLifecycle()
    val online by deps.connectivity.online.collectAsStateWithLifecycle()

    LazyColumn(Modifier.fillMaxSize()) {
        item(key = "atras") { BackBar(onBack) }
        item(key = "cabecera") {
            CollectionHeader(
                label = "Artista",
                title = s.name,
                subtitle = s.subtitle,
                coverTrackId = s.coverTrackId,
                coverShape = CircleShape,
                onPlay = { deps.play(s.top, 0, false, false) }.takeIf { s.top.isNotEmpty() },
                onShuffle = { deps.play(s.top, s.top.indices.random(), true, false) }.takeIf { s.top.isNotEmpty() },
            )
        }
        if (s.offline) item(key = "offline") { OfflineBanner() }
        if (s.loading) item(key = "cargando") { Loading() }
        s.error?.let { item(key = "error") { ErrorBox(it, onRetry = vm::load) } }
        if (s.top.isNotEmpty()) item(key = "populares") { SectionTitle(if (s.offline) "Descargado" else "Populares") }
        itemsIndexed(s.top, key = { _, t -> "t-${t.id}" }) { i, t ->
            TrackRow(
                track = t,
                liked = t.id in liked,
                downloaded = t.id in done,
                current = now.track?.id == t.id,
                onClick = { deps.play(s.top, i, false, true) },
                onLike = { vm.toggleLike(t) },
                options = trackOptions(
                    t, online, t.id in done, deps.radio,
                    onOpenAlbum = onOpenAlbum, onOpenArtist = null, onDownload = vm::downloadTrack,
                ),
                addToPlaylist = online,
            )
        }
        shelf("Álbumes", s.albums) { _, a ->
            CoverCard(a.title, a.year?.toString() ?: "Álbum", a.coverTrackId, onClick = { onOpenAlbum(a.id) })
        }
        item(key = "fin") { Spacer(Modifier.padding(16.dp)) }
    }
}
