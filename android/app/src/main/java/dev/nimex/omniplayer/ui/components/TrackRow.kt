package dev.nimex.omniplayer.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.nimex.omniplayer.api.Track
import dev.nimex.omniplayer.ui.theme.OmniColors

/**
 * Una canción de una lista: portada (o número), título, artista, ♥ y el menú con «Descargar esta canción».
 * [onDownload] null: sin la opción del menú.
 */
@Composable
fun TrackRow(
    track: Track,
    liked: Boolean,
    downloaded: Boolean,
    current: Boolean,
    onClick: () -> Unit,
    onLike: () -> Unit,
    onDownload: (() -> Unit)?,
    modifier: Modifier = Modifier,
    number: Int? = null,
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (number != null) {
            Text(
                number.toString(),
                color = if (current) OmniColors.Lilac else OmniColors.Haze,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.width(28.dp),
            )
        } else {
            Cover(track.id.takeIf { track.hasCover }, Modifier.size(48.dp), RoundedCornerShape(6.dp))
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                track.title,
                color = if (current) OmniColors.Lilac else OmniColors.Fog,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (downloaded) {
                    Icon(
                        OmniIcons.Downloaded, contentDescription = "Descargada", tint = OmniColors.Lilac,
                        modifier = Modifier.size(14.dp).padding(end = 2.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    track.artist,
                    color = OmniColors.Haze,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        IconButton(onClick = onLike) {
            Icon(
                if (liked) OmniIcons.Heart else OmniIcons.HeartOutline,
                contentDescription = if (liked) "Quitar de Tus me gusta" else "Añadir a Tus me gusta",
                tint = if (liked) OmniColors.Orchid else OmniColors.Haze,
            )
        }
        if (onDownload != null) {
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(OmniIcons.More, contentDescription = "Más opciones de ${track.title}", tint = OmniColors.Haze)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(if (downloaded) "Ya está descargada" else "Descargar esta canción") },
                        enabled = !downloaded,
                        leadingIcon = { Icon(OmniIcons.Download, contentDescription = null) },
                        onClick = {
                            menu = false
                            onDownload()
                        },
                    )
                }
            }
        }
    }
}
