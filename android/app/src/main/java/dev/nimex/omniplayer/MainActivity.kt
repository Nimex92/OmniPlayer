package dev.nimex.omniplayer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import dev.nimex.omniplayer.session.SessionState
import dev.nimex.omniplayer.ui.login.LoginScreen
import dev.nimex.omniplayer.ui.theme.OmniTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val session = (application as OmniApp).graph.session
        setContent {
            OmniTheme {
                val ready by session.ready.collectAsState()
                val state by session.state.collectAsState()
                val scope = rememberCoroutineScope()
                LaunchedEffect(Unit) { session.restore() }
                if (!ready) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
                } else when (val s = state) {
                    is SessionState.LoggedIn -> Column(
                        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        // Marcador: las pantallas reales llegan en la Tarea 8.
                        Text("Hola, ${s.user.name}", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onBackground)
                        Button(onClick = { scope.launch { session.logout() } }) { Text("Cerrar sesión") }
                    }
                    else -> LoginScreen(
                        initialServer = session.lastServer,
                        initialEmail = (s as? SessionState.Expired)?.email ?: session.lastEmail,
                        sessionExpired = s is SessionState.Expired,
                        onSwitchAccount = { scope.launch { session.logout() } },
                        onLogin = { server, email, pw -> session.login(server, email, pw) },
                    )
                }
            }
        }
    }
}
