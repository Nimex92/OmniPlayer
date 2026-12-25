package dev.nimex.omniplayer.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.nimex.omniplayer.api.Track
import dev.nimex.omniplayer.ui.LocalDeps
import dev.nimex.omniplayer.ui.theme.OmniColors
import kotlinx.coroutines.launch

/** «Añadir a lista»: «Nueva lista» y, debajo, mis listas. Al elegir añade [tracks] y se cierra. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToPlaylistSheet(tracks: List<Track>, onDismiss: () -> Unit) {
    val playlists = LocalDeps.current.playlists
    val mine by playlists.mine.collectAsStateWithLifecycle()
    // Con la lista al día, «Nueva lista» elige bien el siguiente número.
    LaunchedEffect(Unit) { playlists.refresh() }
    // El trabajo sigue aunque se cierre la hoja (que sale del árbol al cerrarse).
    val appScope = LocalDeps.current.appScope

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = OmniColors.Plum2) {
        Text(
            "Añadir a lista", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
            color = OmniColors.Fog, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )
        LazyColumn {
            item(key = "nueva") {
                SheetRow("Nueva lista", icon = true) {
                    onDismiss()
                    appScope.launch {
                        val created = playlists.create() ?: return@launch
                        playlists.addTracks(created.id, created.name, tracks)
                    }
                }
            }
            items(mine, key = { it.id }) { l ->
                SheetRow(l.name, icon = false) {
                    onDismiss()
                    appScope.launch { playlists.addTracks(l.id, l.name, tracks) }
                }
            }
        }
        Spacer(Modifier.size(16.dp))
    }
}

@Composable
private fun SheetRow(text: String, icon: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onClick).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon) {
            Icon(OmniIcons.Add, contentDescription = null, tint = OmniColors.Lilac, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(16.dp))
        }
        Text(
            text, color = if (icon) OmniColors.Lilac else OmniColors.Fog, style = MaterialTheme.typography.bodyLarge,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}
