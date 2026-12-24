package dev.nimex.omniplayer.ui.profile

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.nimex.omniplayer.ui.LocalDeps
import dev.nimex.omniplayer.ui.components.Avatar
import dev.nimex.omniplayer.ui.theme.OmniColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream

private const val MAX_NAME = 80

/** Cambiar el nombre (1–80 caracteres) y la foto. La foto se sube nada más elegirla; el nombre, al guardar. */
@Composable
fun EditProfileDialog(
    name: String,
    imageUrl: String?,
    hasPhoto: Boolean,
    saving: Boolean,
    onSave: (String) -> Unit,
    onPickPhoto: (bytes: ByteArray, mimeType: String) -> Unit,
    onRemovePhoto: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val messages = LocalDeps.current.messages
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf(name) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val (bytes, type) = withContext(Dispatchers.IO) { readPhoto(context, uri) }
            if (bytes != null) onPickPhoto(bytes, type) else messages.show("No se ha podido leer la foto.")
        }
    }
    val valid = text.trim().length in 1..MAX_NAME

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Editar perfil") },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Avatar(text.ifBlank { name }, imageUrl, 64.dp)
                    Column {
                        TextButton(
                            onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            enabled = !saving,
                        ) { Text("Cambiar foto", color = OmniColors.Lilac) }
                        if (hasPhoto) TextButton(onClick = onRemovePhoto, enabled = !saving) {
                            Text("Quitar foto", color = OmniColors.Haze)
                        }
                    }
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { if (it.length <= MAX_NAME) text = it },
                    label = { Text("Nombre") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = OmniColors.Violet,
                        focusedLabelColor = OmniColors.Lilac,
                        cursorColor = OmniColors.Lilac,
                    ),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(text.trim()); onDismiss() }, enabled = valid && !saving) {
                Text("Guardar", color = if (valid) OmniColors.Orchid else OmniColors.Haze)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
        containerColor = OmniColors.Plum2,
    )
}

/** Lee la foto elegida (como mucho un byte más del límite, para que el modelo de vista la rechace sin cargarla entera). */
private fun readPhoto(context: Context, uri: Uri): Pair<ByteArray?, String> {
    val type = context.contentResolver.getType(uri) ?: "image/jpeg"
    val bytes = try {
        context.contentResolver.openInputStream(uri)?.use { readAtMost(it, MAX_AVATAR_BYTES + 1) }
    } catch (e: java.io.IOException) {
        null
    }
    return bytes to type
}

internal fun readAtMost(input: InputStream, limit: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buf = ByteArray(64 * 1024)
    var left = limit
    while (left > 0) {
        val n = input.read(buf, 0, minOf(buf.size, left))
        if (n < 0) break
        out.write(buf, 0, n)
        left -= n
    }
    return out.toByteArray()
}
