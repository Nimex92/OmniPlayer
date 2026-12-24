package dev.nimex.omniplayer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import dev.nimex.omniplayer.data.DownloadSummary
import dev.nimex.omniplayer.session.SessionState
import dev.nimex.omniplayer.ui.OmniRoot
import dev.nimex.omniplayer.ui.PlayerConnection
import dev.nimex.omniplayer.ui.login.LoginScreen
import dev.nimex.omniplayer.ui.theme.OmniTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var player: PlayerConnection? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val graph = (application as OmniApp).graph
        val session = graph.session
        graph.startAppSync()
        val connection = PlayerConnection(this).also { player = it }
        setContent {
            OmniTheme {
                val ready by session.ready.collectAsState()
                val state by session.state.collectAsState()
                val scope = rememberCoroutineScope()
                val downloaded by graph.downloads.progress.collectAsState(DownloadSummary(0, 0, 0, 0))
                LaunchedEffect(Unit) { session.restore() }
                if (!ready) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
                } else when (val s = state) {
                    is SessionState.LoggedIn -> OmniRoot(graph, connection, s.user)
                    else -> LoginScreen(
                        downloadedBytes = downloaded.bytes,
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

    override fun onDestroy() {
        player?.release()
        player = null
        super.onDestroy()
    }
}
