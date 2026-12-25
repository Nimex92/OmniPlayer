package dev.nimex.omniplayer.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.nimex.omniplayer.ui.theme.OmniColors

const val MAX_PLAYLIST_NAME = 100

/** Pide un nombre de 1 a 100 caracteres (el de una lista). */
@Composable
fun NameDialog(title: String, initial: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(initial) }
    val valid = text.trim().length in 1..MAX_PLAYLIST_NAME
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { if (it.length <= MAX_PLAYLIST_NAME) text = it },
                label = { Text("Nombre") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = OmniColors.Violet,
                    focusedLabelColor = OmniColors.Lilac,
                    cursorColor = OmniColors.Lilac,
                ),
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(text.trim()); onDismiss() }, enabled = valid) {
                Text("Guardar", color = if (valid) OmniColors.Orchid else OmniColors.Haze)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
        containerColor = OmniColors.Plum2,
    )
}
