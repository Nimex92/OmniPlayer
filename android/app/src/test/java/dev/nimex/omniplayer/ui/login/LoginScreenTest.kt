package dev.nimex.omniplayer.ui.login

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.nimex.omniplayer.ui.theme.OmniTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LoginScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private var switches = 0

    private fun show() = compose.setContent {
        OmniTheme {
            LoginScreen(
                initialServer = "https://musica.example",
                initialEmail = "ana@x.org",
                sessionExpired = true,
                downloadedBytes = 38_000_000,
                onSwitchAccount = { switches++ },
                onLogin = { _, _, _ -> Result.failure(IllegalStateException()) },
            )
        }
    }

    @Test fun usarOtraCuentaPideConfirmacionAntesDeBorrarLasDescargas() {
        show()
        compose.onNodeWithText("Usar otra cuenta").performScrollTo().performClick()
        compose.onNodeWithText("Se borrarán las descargas de este móvil", substring = true).assertExists()
        assertEquals("sin confirmar no se cierra la sesión", 0, switches)
        compose.onNodeWithText("Cerrar sesión").performClick()
        compose.waitForIdle()
        assertEquals(1, switches)
    }

    @Test fun cancelarNoCierraLaSesion() {
        show()
        compose.onNodeWithText("Usar otra cuenta").performScrollTo().performClick()
        compose.onNodeWithText("Cancelar").performClick()
        compose.waitForIdle()
        assertEquals(0, switches)
        compose.onNodeWithText("Se borrarán las descargas de este móvil", substring = true).assertDoesNotExist()
    }
}
