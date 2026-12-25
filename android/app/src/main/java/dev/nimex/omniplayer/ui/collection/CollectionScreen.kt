package dev.nimex.omniplayer.ui.collection

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import dev.nimex.omniplayer.ui.components.ConfirmDialog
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
import dev.nimex.omniplayer.ui.components.trackOptions
import dev.nimex.omniplayer.ui.theme.OmniColors

/** Álbum, lista o «Tus me gusta». */
@Composable
fun CollectionScreen(
    kind: CollectionKind,
    id: String?,
    onBack: () -> Unit,
    onOpenUser: (String) -> Unit = {},
    onOpenAlbum: (String) -> Unit = {},
    onOpenArtist: (String) -> Unit = {},
) {
    val deps = LocalDeps.current
    val vm: CollectionViewModel = viewModel {
        CollectionViewModel(kind, id, deps.api, deps.connectivity, deps.offline, deps.downloads, deps.likes, deps.messages,
            deps.appScope, myId = deps.account.value?.id, playlists = deps.playlists,
        )
    }
    val s by vm.state.collectAsStateWithLifecycle()
    val liked by vm.liked.collectAsStateWithLifecycle()
    val done by vm.downloadedIds.collectAsStateWithLifecycle()
    val now by deps.player.nowPlaying.collectAsStateWithLifecycle()
    val online by deps.connectivity.online.collectAsStateWithLifecycle()
    var confirmRemove by rememberSaveable { mutableStateOf(false) }
    var confirmPublic by rememberSaveable { mutableStateOf(false) }
    val isPlaylist = kind == CollectionKind.PLAYLIST
    val theirs = isPlaylist && !s.mine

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
                    byline = s.owner?.takeIf { theirs }?.let { "de ${it.name}" },
                    onByline = { onOpenUser(s.owner!!.id) }.takeIf { theirs && !s.offline && s.owner?.id.orEmpty().isNotEmpty() },
                ) {
                    if (!s.offline || s.download.marked) {
                        DownloadButton(s.download, onClick = {
                            if (s.download.marked) confirmRemove = true else vm.toggleDownload()
                        })
                    }
                }
            }
            // Sin red no se cambia nada en el servidor: ni interruptor ni «Guardar».
            if (isPlaylist && !s.offline && !s.loading && s.error == null) item(key = "lista") {
                if (s.mine) {
                    PublicSwitch(
                        checked = s.isPublic,
                        onChange = { if (it) confirmPublic = true else vm.setPublic(false) },
                    )
                } else {
                    TextButton(
                        onClick = vm::toggleSaved,
                        modifier = Modifier.padding(horizontal = 8.dp).heightIn(min = 48.dp),
                    ) {
                        Text(
                            if (s.saved) "Quitar de tu biblioteca" else "Guardar en tu biblioteca",
                            color = OmniColors.Lilac,
                        )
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
                    options = trackOptions(
                        t, online, t.id in done, deps.radio,
                        onOpenAlbum = onOpenAlbum.takeIf { kind != CollectionKind.ALBUM },
                        onOpenArtist = onOpenArtist,
                        onDownload = vm::downloadTrack,
                    ),
                    addToPlaylist = online,
                    number = if (kind == CollectionKind.ALBUM) t.trackNo ?: (i + 1) else null,
                )
            }
            item(key = "fin") { Spacer(Modifier.padding(16.dp)) }
        }
    }

    if (confirmPublic) {
        ConfirmDialog(
            title = "¿Hacer pública esta lista?",
            text = "La verán todas las personas de este servidor.",
            action = "Hacer pública",
            onConfirm = { vm.setPublic(true) },
            onDismiss = { confirmPublic = false },
        )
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

/** «Pública» con su interruptor: toda la fila se pulsa y un lector de pantalla la lee como un interruptor. */
@Composable
private fun PublicSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Pública", color = OmniColors.Fog, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = OmniColors.Fog,
                checkedTrackColor = OmniColors.Violet,
                uncheckedThumbColor = OmniColors.Haze,
                uncheckedTrackColor = OmniColors.Plum2,
            ),
        )
    }
}
