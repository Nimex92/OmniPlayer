package dev.nimex.omniplayer.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.nimex.omniplayer.ui.LocalDeps
import dev.nimex.omniplayer.ui.components.OmniIcons
import dev.nimex.omniplayer.ui.theme.OmniColors

/**
 * Franja violeta mientras la música suena en otro dispositivo: «Escuchando en [name]». Con [otherTab] (suena en este
 * mismo dispositivo, pero por otra conexión) dice «Suena en otra pestaña», como la web.
 */
@Composable
fun RemoteBanner(name: String, modifier: Modifier = Modifier, otherTab: Boolean = false) {
    Row(
        modifier.fillMaxWidth().background(OmniColors.Violet).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(OmniIcons.Speaker, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            if (otherTab) "Suena en otra pestaña" else "Escuchando en $name",
            color = Color.White, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** La franja de lo que dice el canal de dispositivos; nada si suena aquí (o sin conexión). */
@Composable
fun CurrentRemoteBanner(modifier: Modifier = Modifier) {
    val devices by LocalDeps.current.devices.state.collectAsStateWithLifecycle()
    val remote = devices.remote ?: return
    RemoteBanner(remote.name, modifier, otherTab = remote.deviceId == devices.selfId)
}
