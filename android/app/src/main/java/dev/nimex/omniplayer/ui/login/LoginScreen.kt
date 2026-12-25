package dev.nimex.omniplayer.ui.login

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.nimex.omniplayer.BuildConfig
import dev.nimex.omniplayer.R
import dev.nimex.omniplayer.api.User
import dev.nimex.omniplayer.ui.components.LogoutConfirmDialog
import dev.nimex.omniplayer.ui.components.OmniIcons
import dev.nimex.omniplayer.ui.theme.OmniColors
import dev.nimex.omniplayer.ui.theme.OmniGradient
import kotlinx.coroutines.launch

/** El violeta de la web mezclado al 38 % con el fondo: arriba de las pantallas de acceso, como en la web. */
private val AuthTop = Color(0xFF3C2868)

/** «https://musica.example.com/» → «musica.example.com», para enseñarlo sin el protocolo. */
internal fun serverLabel(url: String): String =
    url.trim().removePrefix("https://").removePrefix("http://").trimEnd('/').ifEmpty { url }

@Composable
fun LoginScreen(
    initialServer: String?,
    initialEmail: String?,
    sessionExpired: Boolean,
    /** Lo que ocupan las descargas, para el aviso de «Usar otra cuenta». */
    downloadedBytes: Long = 0,
    /** El servidor que se propone si no hay uno guardado (de android/local.properties al compilar). */
    defaultServer: String = BuildConfig.DEFAULT_SERVER,
    onSwitchAccount: () -> Unit,
    onLogin: suspend (server: String, email: String, password: String) -> Result<User>,
) {
    var server by rememberSaveable { mutableStateOf(initialServer ?: defaultServer) }
    // El servidor casi nunca cambia: va plegado y se abre con «Cambiar». Si no hay ninguno que proponer, va abierto.
    var editServer by rememberSaveable { mutableStateOf(server.isBlank()) }
    var email by rememberSaveable { mutableStateOf(initialEmail ?: "") }
    // La contraseña solo vive en memoria: no entra en el estado guardado de la pantalla.
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var confirmSwitch by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current

    val canSubmit = !busy && email.isNotBlank() && password.isNotEmpty() && server.isNotBlank()
    val submit = {
        if (canSubmit) {
            focus.clearFocus()
            busy = true
            error = null
            scope.launch {
                val r = onLogin(server.trim(), email.trim(), password)
                busy = false
                r.exceptionOrNull()?.let { error = it.message ?: "No se ha podido entrar." }
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(0f to AuthTop, 0.7f to OmniColors.Ink)),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 28.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 420.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Image(
                    painterResource(R.drawable.omni_logo),
                    contentDescription = null,
                    modifier = Modifier.size(76.dp).testTag("logo"),
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    "OmniPlayer",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = OmniColors.Fog,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "Tu música, en casa y fuera de ella.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = OmniColors.Haze,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(32.dp))

                if (sessionExpired) {
                    Notice("Tu sesión ha caducado. Vuelve a entrar para seguir.")
                    Spacer(Modifier.height(16.dp))
                }

                if (editServer) {
                    OmniField(
                        server, { server = it }, "Servidor", enabled = !busy,
                        keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                    )
                    Spacer(Modifier.height(12.dp))
                } else {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Servidor:", color = OmniColors.Haze, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.size(6.dp))
                        Text(
                            serverLabel(server),
                            color = OmniColors.Fog,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { editServer = true }, enabled = !busy) {
                            Text("Cambiar", color = OmniColors.Lilac)
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }

                OmniField(
                    email, { email = it }, "Correo", enabled = !busy,
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                )
                Spacer(Modifier.height(12.dp))
                OmniField(
                    password, { password = it }, "Contraseña", enabled = !busy,
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    actions = KeyboardActions(onDone = { submit() }),
                    visual = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    trailing = {
                        IconButton(onClick = { showPassword = !showPassword }) {
                            Icon(
                                if (showPassword) OmniIcons.VisibilityOff else OmniIcons.Visibility,
                                contentDescription = if (showPassword) "Ocultar contraseña" else "Mostrar contraseña",
                                tint = OmniColors.Haze,
                            )
                        }
                    },
                )

                error?.let {
                    Spacer(Modifier.height(14.dp))
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.height(24.dp))
                EnterButton(busy = busy, enabled = canSubmit, onClick = { submit() })

                if (sessionExpired) {
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = { confirmSwitch = true }, enabled = !busy) {
                        Text("Usar otra cuenta", color = OmniColors.Lilac)
                    }
                }
                Spacer(Modifier.height(28.dp))
                Text(
                    "¿No tienes cuenta? Pide una invitación a quien administra el servidor.",
                    color = OmniColors.Haze,
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                )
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

@Composable
private fun OmniField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    enabled: Boolean,
    keyboard: KeyboardOptions,
    actions: KeyboardActions = KeyboardActions.Default,
    visual: VisualTransformation = VisualTransformation.None,
    trailing: (@Composable () -> Unit)? = null,
) {
    OutlinedTextField(
        value, onChange, Modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = true,
        enabled = enabled,
        keyboardOptions = keyboard,
        keyboardActions = actions,
        visualTransformation = visual,
        trailingIcon = trailing,
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = OmniColors.Fog,
            unfocusedTextColor = OmniColors.Fog,
            disabledTextColor = OmniColors.Haze,
            focusedContainerColor = OmniColors.Plum,
            unfocusedContainerColor = OmniColors.Plum,
            disabledContainerColor = OmniColors.Plum,
            focusedBorderColor = OmniColors.Violet,
            unfocusedBorderColor = OmniColors.Line,
            disabledBorderColor = OmniColors.Line,
            focusedLabelColor = OmniColors.Lilac,
            unfocusedLabelColor = OmniColors.Haze,
            disabledLabelColor = OmniColors.Haze,
            cursorColor = OmniColors.Lilac,
        ),
    )
}

/** «Entrar»: la píldora con el degradado de la marca; mientras entra, un círculo de carga. */
@Composable
private fun EnterButton(busy: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(52.dp)
            .alpha(if (enabled || busy) 1f else 0.45f)
            .clip(CircleShape)
            .background(OmniGradient),
        contentAlignment = Alignment.Center,
    ) {
        TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxSize()) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(22.dp), color = OmniColors.Fog, strokeWidth = 2.5.dp)
                Spacer(Modifier.size(10.dp))
                Text("Entrando…", color = OmniColors.Fog, fontWeight = FontWeight.Bold)
            } else {
                Text(
                    "Entrar",
                    color = OmniColors.Fog,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
    }
}

@Composable
private fun Notice(text: String) {
    Text(
        text,
        color = OmniColors.Lilac,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(OmniColors.Plum2)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    )
}
