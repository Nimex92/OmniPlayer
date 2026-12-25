package dev.nimex.omniplayer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.nimex.omniplayer.ui.theme.OmniColors

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Row(
        modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 20.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold, fontSize = 20.sp),
            color = OmniColors.Fog,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        action?.invoke()
    }
}

/** Fila horizontal de tarjetas con su título. */
fun <T> LazyListScope.shelf(
    title: String,
    items: List<T>,
    action: (@Composable () -> Unit)? = null,
    card: @Composable (index: Int, item: T) -> Unit,
) {
    if (items.isEmpty()) return
    item(key = "shelf-$title") {
        Column {
            SectionTitle(title, action = action)
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(items.size) { i -> card(i, items[i]) }
            }
        }
    }
}

/** Tarjeta cuadrada (álbum, canción, colección descargada). */
@Composable
fun CoverCard(
    title: String,
    subtitle: String,
    coverTrackId: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Int = 144,
) {
    Column(
        modifier
            .width(width.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
    ) {
        Cover(coverTrackId, Modifier.fillMaxWidth().aspectRatio(1f), RoundedCornerShape(10.dp))
        Spacer(Modifier.height(8.dp))
        Text(
            title, color = OmniColors.Fog, style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Text(
            subtitle, color = OmniColors.Haze, style = MaterialTheme.typography.bodySmall,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Tarjeta redonda de artista. */
@Composable
fun ArtistCard(
    name: String, coverTrackId: String?, onClick: () -> Unit, modifier: Modifier = Modifier, subtitle: String = "Artista",
) {
    Column(
        modifier.width(120.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Cover(coverTrackId, Modifier.fillMaxWidth().aspectRatio(1f), CircleShape)
        Spacer(Modifier.height(8.dp))
        Text(
            name, color = OmniColors.Fog, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
        Text(subtitle, color = OmniColors.Haze, style = MaterialTheme.typography.bodySmall)
    }
}

/** Pastilla de acceso rápido: portada pequeña y título (2 líneas como mucho). */
@Composable
fun QuickAccessPill(title: String, coverTrackId: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .height(56.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(OmniColors.Plum3)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(coverTrackId, Modifier.size(56.dp), RectangleShape)
        Text(
            title, color = OmniColors.Fog, style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
        )
    }
}

/** Portada en mosaico 2×2 con las 4 primeras si hay 4; si no, la primera sola. */
@Composable
fun MosaicCover(trackIds: List<String>, modifier: Modifier = Modifier) {
    if (trackIds.size >= 4) {
        Column(modifier.clip(RoundedCornerShape(10.dp))) {
            for (row in 0..1) {
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    for (col in 0..1) {
                        Cover(trackIds[row * 2 + col], Modifier.weight(1f).fillMaxHeight(), RectangleShape)
                    }
                }
            }
        }
    } else {
        Cover(trackIds.firstOrNull(), modifier, RoundedCornerShape(10.dp))
    }
}
