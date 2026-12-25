package dev.nimex.omniplayer

import android.Manifest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Inicio de sesión → Inicio con «Tu mix» → un álbum → ▶ → el minirreproductor muestra la canción. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class SmokeTest {
    @get:Rule val compose = createEmptyComposeRule()

    @get:Rule val notifications: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)

    private val fake = FakeOmniServer()
    private lateinit var url: String
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun setUp() {
        url = fake.start()
        signOut()
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    @After
    fun tearDown() {
        signOut()
        scenario?.close()
        fake.stop()
    }

    @Test
    fun entrarAbrirUnAlbumYReproducir() {
        compose.logIn(url)
        compose.waitForText("Tu mix del día")
        compose.waitForText("Luz de invierno")
        compose.onNodeWithText("Luz de invierno").performClick()

        compose.waitForText("Primera luz")
        compose.onNodeWithContentDescription("Reproducir Luz de invierno").performClick()

        compose.waitUntilAtLeastOneExists(inMiniPlayer("Primera luz"), 15_000)
        compose.waitUntilAtLeastOneExists(inMiniPlayer("Marea Alta"), 5_000)
    }
}
