package dev.nimex.omniplayer.ui.login

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.nimex.omniplayer.api.User
import dev.nimex.omniplayer.ui.components.LogoutConfirmDialog
import kotlinx.coroutines.launch

const val DEFAULT_SERVER = "https://musica.example.com"

@Composable
fun LoginScreen(
    initialServer: String?,
    initialEmail: String?,
    sessionExpired: Boolean,
    /** Lo que ocupan las descargas, para el aviso de «Usar otra cuenta». */
    downloadedBytes: Long = 0,
    onSwitchAccount: () -> Unit,
    onLogin: suspend (server: String, email: String, password: String) -> Result<User>,
) {
    var server by rememberSaveable { mutableStateOf(initialServer ?: DEFAULT_SERVER) }
    var email by rememberSaveable { mutableStateOf(initialEmail ?: "") }
    // La contraseña solo vive en memoria: no entra en el estado guardado de la pantalla.
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var confirmSwitch by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text("OmniPlayer", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onBackground)
        Spacer(Modifier.height(8.dp))
        if (sessionExpired) {
            Text("Tu sesión ha caducado. Vuelve a entrar.", color = MaterialTheme.colorScheme.onBackground)
            Spacer(Modifier.height(8.dp))
        }
        OutlinedTextField(
            server, { server = it }, Modifier.fillMaxWidth(), label = { Text("Servidor") },
            singleLine = true, enabled = !busy,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        )
        OutlinedTextField(
            email, { email = it }, Modifier.fillMaxWidth(), label = { Text("Correo") },
            singleLine = true, enabled = !busy,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
        )
        OutlinedTextField(
            password, { password = it }, Modifier.fillMaxWidth(), label = { Text("Contraseña") },
            singleLine = true, enabled = !busy,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        )
        error?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, color = MaterialTheme.colorScheme.error)
        }
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = {
                busy = true
                error = null
                scope.launch {
                    val r = onLogin(server, email, password)
                    busy = false
                    r.exceptionOrNull()?.let { error = it.message }
                }
            },
            enabled = !busy && email.isNotBlank() && password.isNotEmpty(),
            modifier = Modifier.fillMaxWidth(),
        ) { Text(if (busy) "Entrando…" else "Entrar") }
        if (sessionExpired) {
            TextButton(onClick = { confirmSwitch = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text("Usar otra cuenta")
            }
        }
    }

    // Usar otra cuenta cierra la sesión y borra las descargas: se pregunta antes, como en «Cerrar sesión».
    if (confirmSwitch) {
        LogoutConfirmDialog(
            downloadedBytes = downloadedBytes,
            title = "¿Usar otra cuenta?",
            onConfirm = onSwitchAccount,
            onDismiss = { confirmSwitch = false },
        )
    }
}
