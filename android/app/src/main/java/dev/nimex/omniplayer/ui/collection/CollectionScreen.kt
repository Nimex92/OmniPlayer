package dev.nimex.omniplayer.ui.collection

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.nimex.omniplayer.ui.LocalDeps
import dev.nimex.omniplayer.ui.components.BackBar
import dev.nimex.omniplayer.ui.components.CollectionHeader
import dev.nimex.omniplayer.ui.components.DownloadButton
import dev.nimex.omniplayer.ui.components.ErrorBox
import dev.nimex.omniplayer.ui.components.Loading
import dev.nimex.omniplayer.ui.components.OfflineBanner
import dev.nimex.omniplayer.ui.components.TrackRow
import dev.nimex.omniplayer.ui.theme.OmniColors

/** Álbum, lista o «Tus me gusta». */
@Composable
fun CollectionScreen(kind: CollectionKind, id: String?, onBack: () -> Unit) {
    val deps = LocalDeps.current
    val vm: CollectionViewModel = viewModel {
        CollectionViewModel(kind, id, deps.api, deps.connectivity, deps.offline, deps.downloads, deps.likes, deps.messages,
            deps.appScope,
        )
    }
    val s by vm.state.collectAsStateWithLifecycle()
    val liked by vm.liked.collectAsStateWithLifecycle()
    val done by vm.downloadedIds.collectAsStateWithLifecycle()
    val now by deps.player.nowPlaying.collectAsStateWithLifecycle()
    var confirmRemove by rememberSaveable { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize()) {
            item(key = "atras") { BackBar(onBack) }
            item(key = "cabecera") {
                CollectionHeader(
                    label = s.label,
                    title = s.title,
                    subtitle = s.subtitle,
                    coverTrackId = s.coverTrackId,
                    onPlay = { deps.play(s.tracks, 0, false, false) }.takeIf { s.tracks.isNotEmpty() },
                    onShuffle = { deps.play(s.tracks, s.tracks.indices.random(), true, false) }
                        .takeIf { s.tracks.isNotEmpty() },
                ) {
                    if (!s.offline || s.download.marked) {
                        DownloadButton(s.download, onClick = {
                            if (s.download.marked) confirmRemove = true else vm.toggleDownload()
                        })
                    }
                }
            }
            if (s.offline) item(key = "offline") { OfflineBanner() }
            if (s.loading) item(key = "cargando") { Loading() }
            s.error?.let { item(key = "error") { ErrorBox(it, onRetry = vm::load) } }
            itemsIndexed(s.tracks, key = { i, t -> "$i-${t.id}" }) { i, t ->
                TrackRow(
                    track = t,
                    liked = t.id in liked,
                    downloaded = t.id in done,
                    current = now.track?.id == t.id,
                    onClick = { deps.play(s.tracks, i, false, true) },
                    onLike = { vm.toggleLike(t) },
                    onDownload = { vm.downloadTrack(t) },
                    number = if (kind == CollectionKind.ALBUM) t.trackNo ?: (i + 1) else null,
                )
            }
            item(key = "fin") { Spacer(Modifier.padding(16.dp)) }
        }
    }

    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("¿Quitar la descarga?") },
            text = { Text("«${s.title}» dejará de estar en el móvil. Las canciones que estén en otras descargas se quedan.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmRemove = false
                    vm.toggleDownload()
                }) { Text("Quitar", color = OmniColors.Orchid) }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Cancelar") } },
            containerColor = OmniColors.Plum2,
        )
    }
}
