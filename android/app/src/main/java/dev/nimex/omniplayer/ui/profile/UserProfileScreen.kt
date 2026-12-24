package dev.nimex.omniplayer.ui.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.nimex.omniplayer.ui.LocalDeps
import dev.nimex.omniplayer.ui.components.Avatar
import dev.nimex.omniplayer.ui.components.BackBar
import dev.nimex.omniplayer.ui.components.CoverCard
import dev.nimex.omniplayer.ui.components.ErrorBox
import dev.nimex.omniplayer.ui.components.Loading
import dev.nimex.omniplayer.ui.components.SectionTitle
import dev.nimex.omniplayer.ui.theme.OmniColors

/** El perfil de otra persona: foto, nombre y sus listas públicas. Sin red: «Sin conexión.» */
@Composable
fun UserProfileScreen(id: String, onBack: () -> Unit, onOpenPlaylist: (String) -> Unit) {
    val deps = LocalDeps.current
    val vm: UserProfileViewModel = viewModel(key = "persona-$id") { UserProfileViewModel(id, deps.api, deps.connectivity) }
    val s by vm.state.collectAsStateWithLifecycle()
    val p = s.profile

    LazyColumn(Modifier.fillMaxSize()) {
        item(key = "atras") { BackBar(onBack) }
        if (s.offline && p == null) item(key = "offline") { ErrorBox("Sin conexión.") }
        if (s.loading && p == null) item(key = "cargando") { Loading() }
        s.error?.let { item(key = "error") { ErrorBox(it, onRetry = vm::load) } }
        if (p != null) {
            item(key = "cabecera") {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Avatar(p.name, p.avatarVersion?.let { deps.avatarUrl(p.id, it) }, 112.dp)
                    Spacer(Modifier.height(14.dp))
                    Text("Perfil", color = OmniColors.Lilac, style = MaterialTheme.typography.labelLarge)
                    Text(
                        p.name, color = OmniColors.Fog, style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center, maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        profileLine(p.publicPlaylistCount),
                        color = OmniColors.Haze, style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            item(key = "t-listas") { SectionTitle("Listas públicas") }
            if (p.playlists.isEmpty()) {
                item(key = "sin-listas") {
                    Text(
                        "Todavía no tiene listas públicas.", color = OmniColors.Haze,
                        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            } else {
                item(key = "listas") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        items(p.playlists, key = { it.id }) { l ->
                            CoverCard(
                                l.name, plural(l.trackCount, "canción", "canciones"), l.coverTrackIds.firstOrNull(),
                                onClick = { onOpenPlaylist(l.id) },
                            )
                        }
                    }
                }
            }
            item(key = "fin") { Spacer(Modifier.height(32.dp)) }
        }
    }
}
