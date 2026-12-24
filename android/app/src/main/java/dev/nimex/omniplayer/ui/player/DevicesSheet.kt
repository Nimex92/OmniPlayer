package dev.nimex.omniplayer.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.nimex.omniplayer.devices.DeviceInfo
import dev.nimex.omniplayer.devices.LinkStatus
import dev.nimex.omniplayer.ui.LocalDeps
import dev.nimex.omniplayer.ui.components.OmniIcons
import dev.nimex.omniplayer.ui.theme.OmniColors
import kotlinx.coroutines.launch

private const val MAX_DEVICE_NAME = 60

/**
 * Botón «Dispositivos»: abre el selector. Solo con el canal abierto (sin red no aparece). En lila mientras suena en
 * otro dispositivo.
 */
@Composable
fun DevicesButton(modifier: Modifier = Modifier) {
    val devices by LocalDeps.current.devices.state.collectAsStateWithLifecycle()
    var open by rememberSaveable { mutableStateOf(false) }
    // Si el canal se cae con la hoja abierta, se cierra (y no vuelve a salir sola al reconectar).
    LaunchedEffect(devices.status) { if (devices.status != LinkStatus.OPEN) open = false }
    if (devices.status != LinkStatus.OPEN) return
    IconButton(onClick = { open = true }, modifier = modifier) {
        Icon(
            OmniIcons.Speaker,
            contentDescription = "Dispositivos",
            tint = if (devices.remote != null) OmniColors.Lilac else OmniColors.Haze,
        )
    }
    if (open) DevicesSheet(onDismiss = { open = false })
}

/**
 * Los dispositivos de la cuenta conectados ahora, el que suena en lila. Pulsar otro le pasa la música; el propio
 * («Este dispositivo») se puede renombrar ahí mismo, como en la web.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DevicesSheet(onDismiss: () -> Unit) {
    val link = LocalDeps.current.devices
    val state by link.state.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = OmniColors.Plum2) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(bottom = 16.dp)) {
            Text(
                "Dispositivos", color = OmniColors.Fog, style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            for (d in state.devices) {
                val self = d.id == state.selfId
                if (self && editing) {
                    RenameForm(initial = d.name, onDone = { editing = false })
                    continue
                }
                DeviceRow(
                    device = d,
                    self = self,
                    active = d.id == state.activeId,
                    onChoose = {
                        if (d.id != state.activeId) link.transfer(d.id)
                        onDismiss()
                    },
                    onRename = { editing = true },
                )
            }
            if (state.devices.size <= 1) {
                Text(
                    "Abre OmniPlayer con tu cuenta en otro dispositivo para verlo aquí.",
                    color = OmniColors.Haze, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun DeviceRow(device: DeviceInfo, self: Boolean, active: Boolean, onChoose: () -> Unit, onRename: () -> Unit) {
    val tint = if (active) OmniColors.Lilac else OmniColors.Haze
    Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier
                .weight(1f)
                .clickable(onClick = onChoose)
                .semantics { if (active) selected = true }
                .padding(horizontal = 24.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                if (device.kind == "phone") OmniIcons.Phone else OmniIcons.Computer,
                contentDescription = null, tint = tint, modifier = Modifier.size(24.dp),
            )
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    device.name, color = if (active) OmniColors.Lilac else OmniColors.Fog,
                    style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (self) Text("Este dispositivo", color = OmniColors.Haze, style = MaterialTheme.typography.bodySmall)
            }
            if (active) {
                Spacer(Modifier.width(8.dp))
                Icon(OmniIcons.Speaker, contentDescription = null, tint = OmniColors.Lilac, modifier = Modifier.size(20.dp))
            }
        }
        if (self) {
            TextButton(onClick = onRename) { Text("Cambiar nombre", color = OmniColors.Haze) }
        }
    }
}

/** «Nombre del dispositivo» (1–60 caracteres). «Guardar» lo manda al canal; si no vale, lo dice. */
@Composable
private fun RenameForm(initial: String, onDone: () -> Unit) {
    val link = LocalDeps.current.devices
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf(initial) }
    var error by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)) {
        OutlinedTextField(
            value = text,
            onValueChange = {
                if (it.length <= MAX_DEVICE_NAME) text = it
                error = null
            },
            label = { Text("Nombre del dispositivo") },
            singleLine = true,
            isError = error != null,
            modifier = Modifier.fillMaxWidth(),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = OmniColors.Violet,
                focusedLabelColor = OmniColors.Lilac,
                cursorColor = OmniColors.Lilac,
            ),
        )
        error?.let {
            Spacer(Modifier.height(4.dp))
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDone) { Text("Cancelar", color = OmniColors.Haze) }
            TextButton(onClick = {
                scope.launch {
                    if (link.rename(text)) onDone() else error = "Escribe un nombre de 1 a 60 caracteres."
                }
            }) { Text("Guardar", color = OmniColors.Orchid) }
        }
    }
}
