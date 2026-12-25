package dev.nimex.omniplayer

import android.Manifest
import android.graphics.Bitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Recorre Inicio, Álbum (descargándolo), Reproductor y Descargas con el servidor falso y guarda una captura de cada
 * una en `Android/data/dev.nimex.omniplayer/files/capturas/` (para sacarlas con `adb pull`).
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ScreenshotTour {
    @get:Rule val compose = createEmptyComposeRule()

    @get:Rule val notifications: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)

    private val fake = FakeOmniServer()
    private lateinit var url: String
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun setUp() {
        url = fake.start()
        signOut()
        // Para que la descarga no espere a una red sin datos medidos.
        runBlocking { testGraph.downloadSettings.setUseMobileData(true) }
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    @After
    fun tearDown() {
        signOut()
        runBlocking { testGraph.downloadSettings.setUseMobileData(false) }
        scenario?.close()
        fake.stop()
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        Thread.sleep(1_500) // portadas y animaciones
        val bmp = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        val dir = File(ApplicationProvider.getApplicationContext<OmniApp>().getExternalFilesDir(null), "capturas")
        dir.mkdirs()
        File(dir, "android-$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun capturas() {
        compose.logIn(url)
        compose.waitForText("Tu mix del día")
        compose.waitForText("Hecho para ti")
        shot("inicio")

        compose.onNodeWithText("Luz de invierno").performClick()
        compose.waitForText("Primera luz")
        compose.onNodeWithText("Descargar").performClick()
        compose.waitForText("Descargado", 60_000)
        shot("album")

        compose.onNodeWithContentDescription("Reproducir Luz de invierno").performClick()
        compose.waitUntilAtLeastOneExists(inMiniPlayer("Primera luz"), 15_000)
        compose.onNodeWithTag("minirreproductor").performClick()
        compose.waitUntilAtLeastOneExists(hasContentDescription("Cerrar el reproductor"), 5_000)
        shot("reproductor")

        compose.onNodeWithContentDescription("Cerrar el reproductor").performClick()
        compose.onNodeWithContentDescription("Atrás").performClick()
        compose.waitForText("Tu mix del día")
        compose.onNodeWithContentDescription("Descargas y ajustes").performClick()
        compose.waitForText("Descargar también con datos")
        shot("descargas")
    }
}
