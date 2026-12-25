package dev.nimex.omniplayer.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.nimex.omniplayer.ui.LocalDeps
import dev.nimex.omniplayer.ui.components.ArtistCard
import dev.nimex.omniplayer.ui.components.Avatar
import dev.nimex.omniplayer.ui.components.Cover
import dev.nimex.omniplayer.ui.components.CoverCard
import dev.nimex.omniplayer.ui.components.ErrorBox
import dev.nimex.omniplayer.ui.components.Loading
import dev.nimex.omniplayer.ui.components.OfflineBanner
import dev.nimex.omniplayer.ui.components.OmniIcons
import dev.nimex.omniplayer.ui.components.SectionTitle
import dev.nimex.omniplayer.ui.components.TrackRow
import dev.nimex.omniplayer.ui.components.trackOptions
import dev.nimex.omniplayer.ui.collection.downloadSingleTrack
import kotlinx.coroutines.launch
import dev.nimex.omniplayer.ui.components.shelf
import dev.nimex.omniplayer.ui.theme.OmniColors

@Composable
fun SearchScreen(
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenUser: (String) -> Unit,
    onOpenPlaylist: (String) -> Unit,
) {
    val deps = LocalDeps.current
    val vm: SearchViewModel = viewModel { SearchViewModel(deps.api, deps.connectivity, deps.offline) }
    val s by vm.state.collectAsStateWithLifecycle()
    val liked by deps.likes.liked.collectAsStateWithLifecycle()
    val done by deps.offline.doneIds.collectAsStateWithLifecycle(emptySet())
    val now by deps.player.nowPlaying.collectAsStateWithLifecycle()
    val online by deps.connectivity.online.collectAsStateWithLifecycle()
    val tracks = s.result.tracks
    val people = s.result.people
    val lists = s.result.playlists

    LazyColumn(Modifier.fillMaxSize()) {
        item(key = "titulo") {
            Text(
                "Buscar", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold,
                color = OmniColors.Fog, modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 8.dp),
            )
        }
        item(key = "caja") {
            OutlinedTextField(
                value = s.query,
                onValueChange = vm::setQuery,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                placeholder = { Text("Artistas, álbumes o canciones") },
                leadingIcon = { Icon(OmniIcons.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = OmniColors.Plum2,
                    unfocusedContainerColor = OmniColors.Plum2,
                    focusedBorderColor = OmniColors.Violet,
                    unfocusedBorderColor = OmniColors.Line,
                ),
            )
        }
        if (s.offline) item(key = "offline") { OfflineBanner("Sin conexión: se busca en lo descargado") }
        if (s.searching) item(key = "cargando") { Loading() }
        s.error?.let { item(key = "error") { ErrorBox(it) } }
        if (!s.searching && s.query.isNotBlank() && s.error == null && s.result.artists.isEmpty() &&
            s.result.albums.isEmpty() && tracks.isEmpty() && people.isEmpty() && lists.isEmpty()
        ) {
            item(key = "vacio") { ErrorBox("No hay resultados para «${s.query.trim()}».") }
        }
        if (people.isNotEmpty()) item(key = "personas") { SectionTitle("Personas") }
        items(people, key = { "u-${it.id}" }) { p ->
            val photo = p.avatarVersion?.let { v -> deps.avatarUrl(p.id, v) }
            ResultRow(p.name, "Perfil", onClick = { onOpenUser(p.id) }) { Avatar(p.name, photo, 48.dp) }
        }
        if (lists.isNotEmpty()) item(key = "listas") { SectionTitle("Listas") }
        items(lists, key = { "l-${it.id}" }) { l ->
            ResultRow(l.name, l.owner?.name?.let { "de $it" } ?: "Lista", onClick = { onOpenPlaylist(l.id) }) {
                Cover(l.coverTrackIds.firstOrNull(), Modifier.size(48.dp), RoundedCornerShape(6.dp))
            }
        }
        shelf("Artistas", s.result.artists) { _, a -> ArtistCard(a.name, a.coverTrackId, onClick = { onOpenArtist(a.id) }) }
        shelf("Álbumes", s.result.albums) { _, a ->
            CoverCard(a.title, a.artist, a.coverTrackId, onClick = { onOpenAlbum(a.id) })
        }
        if (tracks.isNotEmpty()) item(key = "canciones") { SectionTitle("Canciones") }
        itemsIndexed(tracks, key = { _, t -> "t-${t.id}" }) { i, t ->
            TrackRow(
                track = t,
                liked = t.id in liked,
                downloaded = t.id in done,
                current = now.track?.id == t.id,
                onClick = { deps.play(tracks, i, false, true) },
                onLike = { deps.likeToggle(t.id, t.id !in liked) },
                options = trackOptions(
                    t, online, t.id in done, deps.radio, onOpenAlbum, onOpenArtist,
                    onDownload = { tr -> deps.appScope.launch { downloadSingleTrack(deps.downloads, deps.messages, tr) } },
                ),
                addToPlaylist = online,
            )
        }
        item(key = "fin") { Spacer(Modifier.padding(12.dp)) }
    }
}

@Composable
private fun ResultRow(title: String, subtitle: String, onClick: () -> Unit, leading: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title, color = OmniColors.Fog, style = MaterialTheme.typography.bodyLarge, maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(subtitle, color = OmniColors.Haze, style = MaterialTheme.typography.bodySmall, maxLines = 1)
        }
    }
}
