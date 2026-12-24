package dev.nimex.omniplayer.ui.components

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import dev.nimex.omniplayer.ui.theme.OmniColors

/** Pregunta antes de algo que no se puede deshacer. */
@Composable
fun ConfirmDialog(title: String, text: String, action: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onConfirm()
            }) { Text(action, color = OmniColors.Orchid) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
        containerColor = OmniColors.Plum2,
    )
}

/**
 * Cerrar sesión borra las descargas del móvil: se avisa con lo que ocupan. Lo usan «Cerrar sesión» (Descargas) y
 * «Usar otra cuenta» (sesión caducada).
 */
@Composable
fun LogoutConfirmDialog(
    downloadedBytes: Long,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    title: String = "¿Cerrar sesión?",
) {
    ConfirmDialog(
        title = title,
        text = "Se borrarán las descargas de este móvil (${formatBytes(downloadedBytes)}).",
        action = "Cerrar sesión",
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}
