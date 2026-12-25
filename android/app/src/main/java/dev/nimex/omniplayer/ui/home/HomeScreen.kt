package dev.nimex.omniplayer.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import dev.nimex.omniplayer.ui.components.ExternalImage
import dev.nimex.omniplayer.ui.components.MosaicCover
import dev.nimex.omniplayer.ui.components.QuickAccessPill
import dev.nimex.omniplayer.ui.components.SectionTitle
import dev.nimex.omniplayer.ui.theme.OmniGradient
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
    onOpenMix: () -> Unit,
    onOpenTop: () -> Unit,
    onOpenExternal: (Long) -> Unit,
    onOpenDownloaded: (String) -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenProfile: () -> Unit,
) {
    val deps = LocalDeps.current
    val vm: HomeViewModel = viewModel { HomeViewModel(deps.api, deps.connectivity, deps.offline, deps.libraryChanged) }
    val s by vm.state.collectAsStateWithLifecycle()

    LazyColumn(Modifier.fillMaxSize().testTag("inicio")) {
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
        if (s.loading && s.mix.isEmpty() && s.quick.isEmpty()) item(key = "loading") { Loading() }
        s.error?.let { item(key = "error") { ErrorBox(it, onRetry = vm::load) } }

        if (s.quick.isNotEmpty()) {
            item(key = "quick") {
                Column(
                    Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (pair in s.quick.chunked(2)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (a in pair) {
                                QuickAccessPill(a.title, a.coverTrackId, { onOpenAlbum(a.id) }, Modifier.weight(1f))
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
        if (s.mix.isNotEmpty() || s.top.isNotEmpty()) {
            item(key = "shelf-para-ti") {
                Column {
                    SectionTitle("Hecho para ti")
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        if (s.mix.isNotEmpty()) {
                            item(key = "mix") {
                                ForYouCard(
                                    "Tu mix del día", mainArtists(s.mix), onOpenMix, "Reproducir Tu mix del día",
                                    onPlay = { deps.play(s.mix, 0, false, false) },
                                ) {
                                    MosaicCover(
                                        s.mix.filter { it.hasCover }.distinctBy { it.albumId }.take(4).map { it.id },
                                        Modifier.fillMaxSize(),
                                    )
                                }
                            }
                        }
                        if (s.top.isNotEmpty()) {
                            item(key = "top") {
                                ForYouCard(
                                    "Tus más escuchadas", "Lo que más has escuchado este mes", onOpenTop,
                                    "Reproducir Tus más escuchadas",
                                    onPlay = { deps.play(s.top, 0, false, false) },
                                ) {
                                    Box(
                                        Modifier.fillMaxSize().background(OmniGradient),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(OmniIcons.Speaker, null, tint = OmniColors.Fog, modifier = Modifier.size(56.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        for (b in s.because) {
            shelf("Porque escuchas ${b.artist.name}", b.artists) { _, a ->
                ArtistCard(a.name, a.coverTrackId, onClick = { onOpenArtist(a.id) })
            }
        }
        shelf("Descubre fuera de tu biblioteca", s.discover) { _, a ->
            Column(
                Modifier.width(120.dp).clip(RoundedCornerShape(10.dp)).clickable { onOpenExternal(a.deezerId) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ExternalImage(deps.externalPictureUrl(a.deezerId), Modifier.fillMaxWidth().aspectRatio(1f), CircleShape)
                Spacer(Modifier.height(8.dp))
                Text(
                    a.name, color = OmniColors.Fog, style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                Text("Artista", color = OmniColors.Haze, style = MaterialTheme.typography.bodySmall)
            }
        }
        shelf("Redescubre", s.rediscover) { _, a ->
            CoverCard(a.title, a.artist, a.coverTrackId, onClick = { onOpenAlbum(a.id) })
        }
        shelf("Añadidos hace poco", s.added) { _, a ->
            CoverCard(a.title, a.artist, a.coverTrackId, onClick = { onOpenAlbum(a.id) })
        }
        shelf("Tus artistas", s.artists) { _, a ->
            ArtistCard(a.name, a.coverTrackId, onClick = { onOpenArtist(a.id) })
        }
        shelf("Álbumes", s.albums) { _, a ->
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

/** Tarjeta de «Hecho para ti»: portada con su ▶ encima, título y subtítulo; tocarla abre su página. */
@Composable
private fun ForYouCard(
    title: String,
    subtitle: String,
    onOpen: () -> Unit,
    playLabel: String,
    onPlay: () -> Unit,
    cover: @Composable () -> Unit,
) {
    Column(Modifier.width(160.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onOpen)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(10.dp))) {
            cover()
            GradientPlayButton(
                onClick = onPlay, label = playLabel, size = 44.dp,
                modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            title, color = OmniColors.Fog, style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Text(
            subtitle, color = OmniColors.Haze, style = MaterialTheme.typography.bodySmall,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
}
