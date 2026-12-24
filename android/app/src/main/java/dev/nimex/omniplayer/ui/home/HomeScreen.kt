package dev.nimex.omniplayer.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.nimex.omniplayer.ui.LocalDeps
import dev.nimex.omniplayer.ui.components.ArtistCard
import dev.nimex.omniplayer.ui.components.Avatar
import dev.nimex.omniplayer.ui.components.CoverCard
import dev.nimex.omniplayer.ui.components.downloadedLabel
import dev.nimex.omniplayer.ui.components.ErrorBox
import dev.nimex.omniplayer.ui.components.GradientPlayButton
import dev.nimex.omniplayer.ui.components.Loading
import dev.nimex.omniplayer.ui.components.OfflineBanner
import dev.nimex.omniplayer.ui.components.OmniIcons
import dev.nimex.omniplayer.ui.components.shelf
import dev.nimex.omniplayer.ui.theme.OmniColors

@Composable
fun HomeScreen(
    greeting: String,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenDownloaded: (String) -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenProfile: () -> Unit,
) {
    val deps = LocalDeps.current
    val vm: HomeViewModel = viewModel { HomeViewModel(deps.api, deps.connectivity, deps.offline) }
    val s by vm.state.collectAsStateWithLifecycle()

    LazyColumn(Modifier.fillMaxSize()) {
        item(key = "top") {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    greeting,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = OmniColors.Fog,
                    maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                val account by deps.account.collectAsStateWithLifecycle()
                account?.let { a ->
                    // El dibujo mide 36 dp; el área que se pulsa, 48 dp.
                    Box(
                        Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .semantics(mergeDescendants = true) { contentDescription = "Tu perfil" }
                            .clickable(role = Role.Button, onClick = onOpenProfile),
                        contentAlignment = Alignment.Center,
                    ) {
                        Avatar(a.name, a.avatarVersion?.let { deps.avatarUrl(a.id, it) }, 36.dp)
                    }
                }
                IconButton(onClick = onOpenDownloads) {
                    Icon(OmniIcons.Download, contentDescription = "Descargas y ajustes", tint = OmniColors.Fog)
                }
            }
        }
        if (s.offline) item(key = "offline") { OfflineBanner() }
        if (s.loading && s.mix.isEmpty() && s.recent.isEmpty()) item(key = "loading") { Loading() }
        s.error?.let { item(key = "error") { ErrorBox(it, onRetry = vm::load) } }

        shelf(
            "Tu mix",
            s.mix,
            action = {
                GradientPlayButton(
                    onClick = { deps.play(s.mix, 0, false, false) },
                    label = "Reproducir Tu mix",
                    size = 44.dp,
                )
            },
        ) { i, t ->
            CoverCard(t.title, t.artist, t.id.takeIf { t.hasCover }, onClick = { deps.play(s.mix, i, false, true) })
        }
        shelf("Escuchado hace poco", s.recent) { _, a ->
            CoverCard(a.title, a.artist, a.coverTrackId, onClick = { onOpenAlbum(a.id) })
        }
        for (b in s.because) {
            shelf("Porque escuchas ${b.artist.name}", b.artists) { _, a ->
                ArtistCard(a.name, a.coverTrackId, onClick = { onOpenArtist(a.id) })
            }
        }
        shelf("Redescubre", s.rediscover) { _, a ->
            CoverCard(a.title, a.artist, a.coverTrackId, onClick = { onOpenAlbum(a.id) })
        }
        shelf("Descargado", s.downloaded) { _, c ->
            CoverCard(c.title, downloadedLabel(c.key, c.ownerName), c.coverTrackId, onClick = { onOpenDownloaded(c.key) })
        }
        if (s.offline && s.downloaded.isEmpty()) {
            item(key = "nada") { ErrorBox("Aún no has descargado nada.") }
        }
        item(key = "fin") { androidx.compose.foundation.layout.Spacer(Modifier.padding(12.dp)) }
    }
}
