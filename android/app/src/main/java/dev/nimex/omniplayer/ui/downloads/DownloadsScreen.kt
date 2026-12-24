package dev.nimex.omniplayer.ui.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.nimex.omniplayer.ui.Account
import dev.nimex.omniplayer.ui.LocalDeps
import dev.nimex.omniplayer.ui.components.BackBar
import dev.nimex.omniplayer.ui.components.ConfirmDialog
import dev.nimex.omniplayer.ui.components.Cover
import dev.nimex.omniplayer.ui.components.LogoutConfirmDialog
import dev.nimex.omniplayer.ui.components.SectionTitle
import dev.nimex.omniplayer.ui.components.formatBytes
import dev.nimex.omniplayer.ui.theme.OmniColors
import dev.nimex.omniplayer.ui.theme.OmniGradient

private enum class Confirm { REMOVE_ALL, LOGOUT }

/** Descargas y ajustes. */
@Composable
fun DownloadsScreen(onBack: () -> Unit, onOpenDownloaded: (String) -> Unit) {
    val deps = LocalDeps.current
    val vm: DownloadsViewModel = viewModel { DownloadsViewModel(deps.downloads, deps.offline, deps.messages, deps.logout) }
    val s by vm.state.collectAsStateWithLifecycle()
    var confirm by rememberSaveable { mutableStateOf<Confirm?>(null) }
    val sum = s.summary

    LazyColumn(Modifier.fillMaxSize()) {
        item(key = "atras") { BackBar(onBack, "Descargas y ajustes") }
        item(key = "resumen") {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(OmniColors.Plum2)
                    .padding(16.dp),
            ) {
                Text(
                    if (sum.total == 0) "No hay nada descargado" else "${sum.done} de ${sum.total} canciones en el móvil",
                    color = OmniColors.Fog, style = MaterialTheme.typography.titleMedium,
                )
                Text("Ocupan ${formatBytes(sum.bytes)}", color = OmniColors.Haze, style = MaterialTheme.typography.bodyMedium)
                if (sum.total > 0) {
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = { sum.done / sum.total.toFloat() },
                        modifier = Modifier.fillMaxWidth(),
                        color = OmniColors.Lilac,
                        trackColor = OmniColors.Plum3,
                    )
                    if (s.missing > 0) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            if (s.missing == 1) "Falta 1 por descargar" else "Faltan ${s.missing} por descargar",
                            color = OmniColors.Haze, style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
        if (s.collections.isNotEmpty()) item(key = "t-descargado") { SectionTitle("Descargado") }
        items(s.collections, key = { "c-${it.key}" }) { c ->
            Row(
                Modifier.fillMaxWidth().clickable { onOpenDownloaded(c.key) }.padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Cover(c.coverTrackId, Modifier.size(48.dp), RoundedCornerShape(6.dp))
                Spacer(Modifier.width(12.dp))
                Text(
                    c.title, color = OmniColors.Fog, modifier = Modifier.weight(1f), maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                TextButton(onClick = { vm.remove(c.key) }) { Text("Quitar", color = OmniColors.Haze) }
            }
        }
        if (s.failed.isNotEmpty()) {
            item(key = "t-fallido") {
                SectionTitle("No se han podido descargar") {
                    TextButton(onClick = vm::retry) { Text("Reintentar", color = OmniColors.Lilac) }
                }
            }
            items(s.failed, key = { "f-${it.id}" }) { t ->
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Text(t.title, color = OmniColors.Fog, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(t.artist, color = OmniColors.Haze, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        item(key = "ajustes") {
            Column {
                SectionTitle("Ajustes")
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Descargar también con datos", color = OmniColors.Fog)
                        Text(
                            "Si no, solo se descarga con wifi.",
                            color = OmniColors.Haze, style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Switch(
                        checked = s.useMobileData,
                        onCheckedChange = vm::setUseMobileData,
                        colors = SwitchDefaults.colors(checkedTrackColor = OmniColors.Violet),
                    )
                }
                Spacer(Modifier.height(16.dp))
                OutlinedButton(
                    onClick = { confirm = Confirm.REMOVE_ALL },
                    enabled = sum.total > 0 || s.collections.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                ) { Text("Quitar todas las descargas") }
            }
        }
        item(key = "cuenta") {
            Column {
                SectionTitle("Tu cuenta")
                deps.account?.let { AccountRow(it) }
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = { confirm = Confirm.LOGOUT },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = OmniColors.Plum3, contentColor = OmniColors.Fog),
                ) { Text("Cerrar sesión", fontWeight = FontWeight.SemiBold) }
                Spacer(Modifier.height(32.dp))
            }
        }
    }

    when (confirm) {
        Confirm.REMOVE_ALL -> ConfirmDialog(
            title = "¿Quitar todas las descargas?",
            text = "Se borrará del móvil toda la música descargada. Podrás volver a descargarla.",
            action = "Quitar todo",
            onConfirm = vm::removeAll,
            onDismiss = { confirm = null },
        )
        Confirm.LOGOUT -> LogoutConfirmDialog(
            downloadedBytes = sum.bytes,
            onConfirm = vm::logout,
            onDismiss = { confirm = null },
        )
        null -> Unit
    }
}

/** La inicial en el círculo de la marca, el nombre y, debajo, el correo y el servidor. */
@Composable
private fun AccountRow(account: Account) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(OmniGradient),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                (account.name.trim().ifEmpty { account.email }).take(1).uppercase(),
                color = OmniColors.Fog,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            if (account.name.isNotBlank()) {
                Text(account.name, color = OmniColors.Fog, style = MaterialTheme.typography.titleMedium, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
            Text(
                listOf(account.email, account.server).filter { it.isNotBlank() }.joinToString(" · "),
                color = OmniColors.Haze,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
