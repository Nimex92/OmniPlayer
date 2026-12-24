package dev.nimex.omniplayer.downloads

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import dev.nimex.omniplayer.AppGraph
import dev.nimex.omniplayer.api.User
import dev.nimex.omniplayer.data.CollectionEntity
import dev.nimex.omniplayer.session.FakeCipher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * Los trabajos de WorkManager pueden arrancar el proceso sin la app ni el servicio: tienen que cargar la sesión
 * guardada ellos mismos. Se crean con la fábrica real de `AppGraph` y sin llamar antes a `restore()`.
 */
@RunWith(RobolectricTestRunner::class)
class WorkersSessionTest {
    private lateinit var context: Context
    private lateinit var server: MockWebServer
    private lateinit var audio: FakeAudio
    private lateinit var graph: AppGraph
    private val user = User("u1", "ana@x.org", "Ana", "user")

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().setExecutor(SynchronousExecutor()).build(),
        )
        audio = FakeAudio()
        server = MockWebServer().apply { dispatcher = audio; start() }
        graph = AppGraph(context, tokenCipher = FakeCipher())
        runBlocking(Dispatchers.IO) {
            graph.db.clearAllTables()
            graph.db.collections().upsert(CollectionEntity("album:al1", "Disco", null, 1))
            graph.db.collections().replaceTracks("album:al1", listOf("t1"))
        }
        File(context.filesDir, Downloads.MUSIC_DIR).deleteRecursively()
    }

    @After fun tearDown() {
        graph.db.close()
        server.shutdown()
    }

    private fun saveSession() = runBlocking {
        graph.sessionStore.save(server.url("/").toString(), "tok", user)
    }

    private inline fun <reified W : ListenableWorker> worker(): W =
        TestListenableWorkerBuilder<W>(context).setWorkerFactory(graph.workerFactory).build()

    @Test fun laDescargaCargaLaSesionGuardadaYBaja() = runBlocking {
        saveSession()
        val bytes = ByteArray(500) { (it % 7).toByte() }
        audio.audio["t1"] = bytes
        val result = worker<DownloadWorker>().doWork()
        assertEquals(ListenableWorker.Result.success(), result)
        assertEquals("done", graph.db.files().byTrack("t1")?.state)
        assertArrayEquals(bytes, File(context.filesDir, "music/t1.flac").readBytes())
        assertEquals("Bearer tok", server.takeRequest().getHeader("Authorization"))
    }

    @Test fun laSincronizacionCargaLaSesionYEncolaLaDescarga() = runBlocking {
        saveSession()
        val result = worker<SyncWorker>().doWork()
        assertEquals(ListenableWorker.Result.success(), result)
        val work = WorkManager.getInstance(context).getWorkInfosForUniqueWork(Downloads.DOWNLOAD_WORK).get()
        assertTrue("encola la descarga", work.isNotEmpty())
    }

    @Test fun sinSesionGuardadaTerminaSinHacerNada() = runBlocking {
        graph.sessionStore.clear()
        audio.audio["t1"] = ByteArray(10)
        assertEquals(ListenableWorker.Result.success(), worker<DownloadWorker>().doWork())
        assertEquals(0, server.requestCount)
        assertEquals(null, graph.db.files().byTrack("t1"))
    }

    @Test fun conLaSesionCaducadaFallaSinTocarLosArchivos() = runBlocking {
        saveSession()
        graph.sessionStore.clearToken()
        val part = File(context.filesDir, "music/t1.part").apply { parentFile!!.mkdirs(); writeBytes(ByteArray(50)) }
        audio.audio["t1"] = ByteArray(10)
        assertEquals(ListenableWorker.Result.failure(), worker<DownloadWorker>().doWork())
        assertEquals(0, server.requestCount)
        assertTrue("lo bajado se conserva", part.exists())
        assertFalse(File(context.filesDir, "music/t1.flac").exists())
    }
}
