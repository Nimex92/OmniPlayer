package dev.nimex.omniplayer.ui.collection

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.nimex.omniplayer.ui.components.MenuOption
import dev.nimex.omniplayer.ui.components.OmniIcons
import dev.nimex.omniplayer.ui.theme.OmniColors

/** El «⋯» de la cabecera de una lista o un álbum; sin opciones no se pinta. */
@Composable
fun HeaderMenu(description: String, options: List<MenuOption>) {
    if (options.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.size(48.dp)) {
            Icon(OmniIcons.More, contentDescription = description, tint = OmniColors.Fog)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { o ->
                DropdownMenuItem(
                    text = { Text(o.label, color = if (o.danger) OmniColors.Orchid else Color.Unspecified) },
                    enabled = o.enabled,
                    leadingIcon = { Icon(o.icon, contentDescription = null) },
                    onClick = {
                        open = false
                        o.onClick()
                    },
                )
            }
        }
    }
}
