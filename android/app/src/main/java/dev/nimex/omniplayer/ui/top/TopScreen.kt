package dev.nimex.omniplayer.ui.top

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.nimex.omniplayer.data.DownloadSummary
import dev.nimex.omniplayer.ui.LocalDeps
import dev.nimex.omniplayer.ui.collection.downloadSingleTrack
import dev.nimex.omniplayer.ui.components.ArtistCard
import dev.nimex.omniplayer.ui.components.BackBar
import dev.nimex.omniplayer.ui.components.ErrorBox
import dev.nimex.omniplayer.ui.components.Loading
import dev.nimex.omniplayer.ui.components.OfflineBanner
import dev.nimex.omniplayer.ui.components.SectionTitle
import dev.nimex.omniplayer.ui.components.TrackRow
import dev.nimex.omniplayer.ui.components.trackOptions
import dev.nimex.omniplayer.ui.theme.OmniColors
import kotlinx.coroutines.launch

private val RANGES = listOf("30d" to "Últimos 30 días", "all" to "Siempre")

/** Lo más escuchado: tus artistas y canciones de los últimos 30 días o de siempre. */
@Composable
fun TopScreen(
    onBack: () -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
) {
    val deps = LocalDeps.current
    val vm: TopViewModel = viewModel { TopViewModel(deps.api, deps.connectivity) }
    val s by vm.state.collectAsStateWithLifecycle()
    val liked by deps.likes.liked.collectAsStateWithLifecycle()
    val now by deps.player.nowPlaying.collectAsStateWithLifecycle()
    val online by deps.connectivity.online.collectAsStateWithLifecycle()
    val done by deps.offline.doneIds.collectAsStateWithLifecycle(emptySet())

    LazyColumn(Modifier.fillMaxSize().testTag("mas-escuchado")) {
        item(key = "atras") { BackBar(onBack) }
        item(key = "titulo") {
            Text(
                "Lo más escuchado", color = OmniColors.Fog, style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
        item(key = "pastillas") {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RANGES.forEach { (value, label) ->
                    FilterChip(
                        selected = s.range == value,
                        onClick = { vm.setRange(value) },
                        label = { Text(label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = OmniColors.Violet,
                            selectedLabelColor = OmniColors.Fog,
                            labelColor = OmniColors.Haze,
                        ),
                    )
                }
            }
        }
        if (s.offline) {
            item(key = "offline") { OfflineBanner() }
            return@LazyColumn
        }
        if (s.loading) item(key = "cargando") { Loading() }
        s.error?.let { item(key = "error") { ErrorBox(it, onRetry = vm::load) } }

        if (!s.loading && s.error == null && s.artists.isEmpty() && s.tracks.isEmpty()) {
            item(key = "vacio") {
                Text(
                    emptyTitle(s.range) + "\n" + EMPTY_HINT, color = OmniColors.Haze,
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
            return@LazyColumn
        }
        if (s.artists.isNotEmpty()) {
            item(key = "t-artistas") { SectionTitle("Tus artistas más escuchados") }
            item(key = "artistas") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(s.artists, key = { it.id }) { a ->
                        ArtistCard(
                            a.name, a.coverTrackId, onClick = { onOpenArtist(a.id) },
                            subtitle = if (a.plays == 1) "1 escucha" else "${a.plays} escuchas",
                        )
                    }
                }
            }
        }
        if (s.tracks.isNotEmpty()) {
            item(key = "t-canciones") { SectionTitle("Canciones") }
            itemsIndexed(s.tracks, key = { i, t -> "top-$i-${t.id}" }) { i, t ->
                TrackRow(
                    track = t,
                    liked = t.id in liked,
                    downloaded = t.id in done,
                    current = now.track?.id == t.id,
                    onClick = { deps.play(s.tracks, i, false, true) },
                    onLike = { deps.likeToggle(t.id, t.id !in liked) },
                    options = trackOptions(
                        t, online, t.id in done, deps.radio, onOpenAlbum, onOpenArtist,
                        onDownload = { tr -> deps.appScope.launch { downloadSingleTrack(deps.downloads, deps.messages, tr) } },
                    ),
                    addToPlaylist = online,
                )
            }
        }
    }
}
