package dev.nimex.omniplayer

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import dev.nimex.omniplayer.session.SessionState
import kotlinx.coroutines.runBlocking

val testGraph: AppGraph get() = ApplicationProvider.getApplicationContext<OmniApp>().graph

/** Deja la app sin sesión (y sin descargas) antes y después de cada prueba. */
fun signOut() = runBlocking {
    val session = testGraph.session
    session.restore()
    if (session.state.value != SessionState.LoggedOut) session.logout()
}

@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
fun ComposeTestRule.waitForText(text: String, timeoutMs: Long = 15_000) =
    waitUntilAtLeastOneExists(hasText(text), timeoutMs)

/** Inicia sesión en el formulario contra el servidor falso. */
fun ComposeTestRule.logIn(serverUrl: String) {
    waitForText("Entrar")
    onNodeWithText("Cambiar").performClick()
    onNodeWithText("Servidor").performTextReplacement(serverUrl)
    onNodeWithText("Correo").performTextReplacement("lucia@example.com")
    onNodeWithText("Contraseña").performTextReplacement("contraseña-de-prueba")
    onNodeWithText("Entrar").performClick()
}

fun inMiniPlayer(text: String) = hasTestTag("minirreproductor") and hasText(text)
