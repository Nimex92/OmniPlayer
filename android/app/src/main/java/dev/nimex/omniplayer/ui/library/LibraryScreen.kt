package dev.nimex.omniplayer.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.nimex.omniplayer.ui.LocalDeps
import dev.nimex.omniplayer.ui.collection.countLabel
import dev.nimex.omniplayer.ui.components.Cover
import dev.nimex.omniplayer.ui.components.ErrorBox
import dev.nimex.omniplayer.ui.components.Loading
import dev.nimex.omniplayer.ui.components.OfflineBanner
import dev.nimex.omniplayer.ui.components.OmniIcons
import dev.nimex.omniplayer.ui.theme.OmniColors
import dev.nimex.omniplayer.ui.theme.OmniGradient

private val TABS = listOf("Listas", "Artistas", "Álbumes")

@Composable
fun LibraryScreen(
    onOpenLikes: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenPlaylist: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenAlbum: (String) -> Unit,
) {
    val deps = LocalDeps.current
    val vm: LibraryViewModel = viewModel { LibraryViewModel(deps.api, deps.connectivity, deps.playlists) }
    val s by vm.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }

    LazyColumn(Modifier.fillMaxSize()) {
        item(key = "titulo") {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 16.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Biblioteca", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold,
                    color = OmniColors.Fog, modifier = Modifier.weight(1f),
                )
                if (!s.offline) {
                    IconButton(onClick = { vm.create(onOpenPlaylist) }) {
                        Icon(OmniIcons.Add, contentDescription = "Crear lista", tint = OmniColors.Fog)
                    }
                }
            }
        }
        item(key = "megusta") {
            EntryRow("Tus me gusta", "Lista", OmniIcons.Heart, onOpenLikes)
        }
        item(key = "descargas") {
            EntryRow("Descargas", "Lo que tienes en el móvil", OmniIcons.Downloaded, onOpenDownloads)
        }
        if (s.offline) {
            item(key = "offline") { OfflineBanner() }
            return@LazyColumn
        }
        item(key = "pestanas") {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TABS.forEachIndexed { i, label ->
                    FilterChip(
                        selected = tab == i,
                        onClick = { tab = i },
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
        if (s.loading) item(key = "cargando") { Loading() }
        s.error?.let { item(key = "error") { ErrorBox(it, onRetry = vm::load) } }
        when (tab) {
            0 -> {
                items(s.playlists, key = { "p-${it.id}" }) { p ->
                    ItemRow(p.name, "Lista · ${countLabel(p.trackCount)}", p.coverTrackIds.firstOrNull(), RoundedCornerShape(6.dp)) {
                        onOpenPlaylist(p.id)
                    }
                }
                items(s.saved, key = { "g-${it.id}" }) { p ->
                    val by = p.owner?.name?.let { "Lista · de $it" } ?: "Lista"
                    ItemRow(p.name, by, p.coverTrackIds.firstOrNull(), RoundedCornerShape(6.dp)) { onOpenPlaylist(p.id) }
                }
            }
            1 -> items(s.artists, key = { "ar-${it.id}" }) { a ->
                ItemRow(a.name, "Artista", a.coverTrackId, CircleShape) { onOpenArtist(a.id) }
            }
            else -> items(s.albums, key = { "al-${it.id}" }) { a ->
                ItemRow(a.title, "Álbum · ${a.artist}", a.coverTrackId, RoundedCornerShape(6.dp)) { onOpenAlbum(a.id) }
            }
        }
        item(key = "fin") { Spacer(Modifier.padding(12.dp)) }
    }
}

@Composable
private fun EntryRow(title: String, subtitle: String, icon: ImageVector, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(56.dp).clip(RoundedCornerShape(6.dp)).background(OmniGradient),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, contentDescription = null, tint = OmniColors.Fog) }
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, color = OmniColors.Fog, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = OmniColors.Haze, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun ItemRow(title: String, subtitle: String, coverTrackId: String?, shape: Shape, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(coverTrackId, Modifier.size(56.dp), shape)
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
