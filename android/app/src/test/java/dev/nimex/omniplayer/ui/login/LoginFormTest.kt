package dev.nimex.omniplayer.ui.login

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextReplacement
import dev.nimex.omniplayer.api.User
import dev.nimex.omniplayer.session.LoginException
import dev.nimex.omniplayer.ui.theme.OmniTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LoginFormTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val calls = mutableListOf<Triple<String, String, String>>()

    private fun show(server: String? = "https://musica.example", defaultServer: String = "", result: Result<User> = Result.failure(LoginException("Correo o contraseña incorrectos."))) =
        compose.setContent {
            OmniTheme {
                LoginScreen(
                    initialServer = server,
                    initialEmail = null,
                    defaultServer = defaultServer,
                    sessionExpired = false,
                    onSwitchAccount = {},
                    onLogin = { s, e, p -> calls += Triple(s, e, p); result },
                )
            }
        }

    @Test fun muestraElLogoYElServidorPlegado() {
        show()
        compose.onNodeWithTag("logo").assertExists()
        compose.onNodeWithText("musica.example").assertExists()
        compose.onNodeWithText("Servidor").assertDoesNotExist()
        compose.onNodeWithText("Cambiar").performClick()
        compose.onNodeWithText("Servidor").assertExists()
    }

    @Test fun sinServidorGuardadoProponeElDeCasa() {
        show(server = null, defaultServer = "https://casa.example/")
        compose.onNodeWithText("casa.example").assertExists()
        compose.onNodeWithText("Servidor").assertDoesNotExist()
    }

    @Test fun sinServidorQueProponerPideEscribirlo() {
        show(server = null, defaultServer = "")
        compose.onNodeWithText("Servidor").assertExists()
        compose.onNodeWithText("Cambiar").assertDoesNotExist()
    }

    @Test fun laContrasenaSePuedeVer() {
        show()
        compose.onNodeWithContentDescription("Mostrar contraseña").performClick()
        compose.onNodeWithContentDescription("Ocultar contraseña").assertExists()
    }

    @Test fun elTecladoEntraDesdeLaContrasenaYEnseñaElError() {
        show()
        compose.onNodeWithText("Correo").performTextReplacement("ana@x.org")
        compose.onNodeWithText("Contraseña").performTextReplacement("secreta")
        compose.onNodeWithText("Contraseña").performImeAction()
        compose.waitForIdle()
        assertEquals(listOf(Triple("https://musica.example", "ana@x.org", "secreta")), calls)
        compose.onNodeWithText("Correo o contraseña incorrectos.").assertExists()
    }

    @Test fun sinCorreoNiContrasenaNoSeEnvia() {
        show()
        compose.onNodeWithText("Contraseña").performImeAction()
        compose.waitForIdle()
        assertEquals(emptyList<Triple<String, String, String>>(), calls)
    }
}
