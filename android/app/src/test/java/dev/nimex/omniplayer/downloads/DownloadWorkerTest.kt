package dev.nimex.omniplayer.downloads

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import dev.nimex.omniplayer.api.OmniApi
import dev.nimex.omniplayer.data.CollectionEntity
import dev.nimex.omniplayer.data.FileEntity
import dev.nimex.omniplayer.data.OmniDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** Audio falso: cada canción con sus bytes; responde a `Range` como el servidor (206) salvo que se diga. */
class FakeAudio : Dispatcher() {
    val audio = ConcurrentHashMap<String, ByteArray>()
    val status = ConcurrentHashMap<String, Int>()
    @Volatile var honorRange = true

    override fun dispatch(request: RecordedRequest): MockResponse {
        val url = request.requestUrl!!
        val id = url.pathSegments.getOrNull(3) ?: return MockResponse().setResponseCode(404)
        status[id]?.let { return MockResponse().setResponseCode(it).setBody("""{"error":"no"}""") }
        val bytes = audio[id] ?: return MockResponse().setResponseCode(404)
        val range = request.getHeader("Range")
        if (range != null && honorRange) {
            val start = range.removePrefix("bytes=").removeSuffix("-").toInt()
            return MockResponse().setResponseCode(206)
                .setHeader("Content-Type", "audio/flac")
                .setHeader("Content-Range", "bytes $start-${bytes.size - 1}/${bytes.size}")
                .setBody(Buffer().write(bytes, start, bytes.size - start))
        }
        return MockResponse().setHeader("Content-Type", if (id == "t2") "audio/mpeg" else "audio/flac")
            .setBody(Buffer().write(bytes))
    }
}

@RunWith(RobolectricTestRunner::class)
class DownloadWorkerTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var context: Context
    private lateinit var server: MockWebServer
    private lateinit var audio: FakeAudio
    private lateinit var db: OmniDatabase
    private lateinit var filesDir: File
    private lateinit var workManager: WorkManager
    private lateinit var downloads: Downloads
    private lateinit var downloader: Downloader
    private lateinit var scope: CoroutineScope
    private var canWrite = true

    private fun bytes(n: Int, seed: Int) = ByteArray(n) { ((it * 31 + seed) % 251).toByte() }

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().setExecutor(SynchronousExecutor()).build(),
        )
        workManager = WorkManager.getInstance(context)
        audio = FakeAudio()
        server = MockWebServer().apply { dispatcher = audio; start() }
        db = Room.inMemoryDatabaseBuilder(context, OmniDatabase::class.java).allowMainThreadQueries().build()
        filesDir = tmp.newFolder("files")
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val settings = DownloadSettings(
            PreferenceDataStoreFactory.create(scope = scope) { File(tmp.root, "descargas.preferences_pb") },
        )
        val api = OmniApi(server.url("/"), OkHttpClient(), { "tok" })
        downloads = Downloads(db, api, workManager, settings, filesDir, canWrite = { canWrite })
        downloader = Downloader(db, api, OkHttpClient(), { "tok" }, filesDir, canWrite = { canWrite })
        runBlocking {
            db.collections().upsert(CollectionEntity("album:al1", "Disco", null, 1))
            db.collections().replaceTracks("album:al1", listOf("t1", "t2"))
        }
    }

    @After fun tearDown() {
        db.close()
        server.shutdown()
        scope.cancel()
    }

    @Test fun descargaLasCancionesQueFaltanYQuedanDoneConSuTamano() = runBlocking {
        audio.audio["t1"] = bytes(1000, 1)
        audio.audio["t2"] = bytes(700, 2)
        assertEquals(Downloader.Outcome.DONE, downloader.run())

        val f1 = db.files().byTrack("t1")!!
        assertEquals("done", f1.state)
        assertEquals(1000L, f1.bytes)
        assertEquals("music/t1.flac", f1.path)
        assertArrayEquals(bytes(1000, 1), File(filesDir, "music/t1.flac").readBytes())
        val f2 = db.files().byTrack("t2")!!
        assertEquals("done", f2.state)
        assertEquals(700L, f2.bytes)
        assertEquals("music/t2.mp3", f2.path)
        assertFalse(File(filesDir, "music/t1.part").exists())

        val req = server.takeRequest()
        assertEquals("original", req.requestUrl!!.queryParameter("quality"))
        assertEquals("Bearer tok", req.getHeader("Authorization"))
    }

    @Test fun conUnPartDe100BytesPideElRestoConRange() = runBlocking {
        val full = bytes(1000, 3)
        audio.audio["t1"] = full
        audio.audio["t2"] = bytes(10, 4)
        File(filesDir, "music/t1.part").apply { parentFile!!.mkdirs(); writeBytes(full.copyOf(100)) }

        assertEquals(Downloader.Outcome.DONE, downloader.run())
        val first = server.takeRequest()
        assertTrue(first.path!!.startsWith("/api/v1/tracks/t1/stream"))
        assertEquals("bytes=100-", first.getHeader("Range"))
        assertArrayEquals(full, File(filesDir, "music/t1.flac").readBytes())
        assertEquals(1000L, db.files().byTrack("t1")!!.bytes)
    }

    @Test fun siElServidorDa200EnVezDe206EmpiezaDeCero() = runBlocking {
        val full = bytes(1000, 5)
        audio.audio["t1"] = full
        audio.audio["t2"] = bytes(10, 6)
        audio.honorRange = false
        File(filesDir, "music/t1.part").apply { parentFile!!.mkdirs(); writeBytes(ByteArray(100) { 9 }) }

        assertEquals(Downloader.Outcome.DONE, downloader.run())
        assertArrayEquals(full, File(filesDir, "music/t1.flac").readBytes())
    }

    @Test fun unaCancionQueDa404QuedaFailedYLaOtraDone() = runBlocking {
        audio.audio["t2"] = bytes(10, 7)
        assertEquals(Downloader.Outcome.DONE, downloader.run())
        val f1 = db.files().byTrack("t1")!!
        assertEquals("failed", f1.state)
        assertTrue(f1.error!!.isNotBlank())
        assertEquals("done", db.files().byTrack("t2")!!.state)
    }

    @Test fun un401ParaYNoMarcaNadaComoFallido() = runBlocking {
        audio.status["t1"] = 401
        audio.audio["t2"] = bytes(10, 8)
        File(filesDir, "music/t1.part").apply { parentFile!!.mkdirs(); writeBytes(ByteArray(50)) }
        assertEquals(Downloader.Outcome.UNAUTHORIZED, downloader.run())
        assertTrue(db.files().byTrack("t1")?.state != "failed")
        assertTrue("lo descargado se conserva", File(filesDir, "music/t1.part").exists())
        assertNull("no sigue con las demás", db.files().byTrack("t2"))
    }

    @Test fun sinRedPideReintentarYNoMarcaFallido() = runBlocking {
        server.shutdown()
        assertEquals(Downloader.Outcome.RETRY, downloader.run())
        assertTrue(db.files().byTrack("t1")?.state != "failed")
    }

    @Test fun sinCuentaNoEscribeNada() = runBlocking {
        canWrite = false
        audio.audio["t1"] = bytes(10, 1)
        audio.audio["t2"] = bytes(10, 2)
        assertEquals(Downloader.Outcome.STOPPED, downloader.run())
        assertNull(db.files().byTrack("t1"))
        assertFalse(File(filesDir, "music").exists())
    }

    @Test fun lasCancionesMarcadasDuranteLaDescargaTambienSeBajan() = runBlocking {
        audio.audio["t1"] = bytes(10, 1)
        audio.audio["t2"] = bytes(10, 2)
        audio.audio["t3"] = bytes(10, 3)
        // Al pedir t1 se marca otra colección: el mismo trabajo la recoge.
        val inner = audio
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.path!!.startsWith("/api/v1/tracks/t1/")) runBlocking {
                    db.collections().upsert(CollectionEntity("track:t3", "t3", null, 2))
                    db.collections().replaceTracks("track:t3", listOf("t3"))
                }
                return inner.dispatch(request)
            }
        }
        assertEquals(Downloader.Outcome.DONE, downloader.run())
        assertEquals("done", db.files().byTrack("t3")?.state)
    }

    @Test fun elTrabajoTerminaBienYPideReintentoSinRed() = runBlocking {
        audio.audio["t1"] = bytes(10, 1)
        audio.audio["t2"] = bytes(10, 2)
        val factory = OmniWorkerFactory(downloader = { downloader }, downloads = { downloads }, account = { WorkAccount.ACTIVE })
        val ok = TestListenableWorkerBuilder<DownloadWorker>(context).setWorkerFactory(factory).build().doWork()
        assertEquals(ListenableWorker.Result.success(), ok)

        db.collections().replaceTracks("album:al1", listOf("t1", "t2", "t4"))
        server.shutdown()
        val retry = TestListenableWorkerBuilder<DownloadWorker>(context).setWorkerFactory(factory).build().doWork()
        assertEquals(ListenableWorker.Result.retry(), retry)
    }

    @Test fun laRestriccionDeRedEsWifiPorDefectoYCualquieraConDatos() = runBlocking {
        downloads.enqueue()
        fun network(name: String) = workManager.getWorkInfosForUniqueWork(name).get()
            .single { !it.state.isFinished }.constraints.requiredNetworkType
        assertEquals(NetworkType.UNMETERED, network(Downloads.DOWNLOAD_WORK))
        assertEquals(NetworkType.UNMETERED, network(Downloads.SYNC_WORK))

        downloads.setUseMobileData(true)
        assertTrue(downloads.useMobileData.first())
        assertEquals(NetworkType.CONNECTED, network(Downloads.DOWNLOAD_WORK))
        assertEquals("la sincronización sigue solo con wifi", NetworkType.UNMETERED, network(Downloads.SYNC_WORK))

        downloads.setUseMobileData(false)
        assertEquals(NetworkType.UNMETERED, network(Downloads.DOWNLOAD_WORK))
    }

    @Test fun ajustePorDefectoSinDatosMoviles() = runBlocking {
        val s = DownloadSettings(
            PreferenceDataStoreFactory.create(scope = scope) { File(tmp.root, "otro.preferences_pb") },
        )
        assertFalse(s.useMobileData.first())
        s.setUseMobileData(true)
        assertTrue(s.useMobileData.first())
    }

    @Test fun syncWorkerRefrescaYEncola() = runBlocking {
        val factory = OmniWorkerFactory(downloader = { downloader }, downloads = { downloads }, account = { WorkAccount.ACTIVE })
        val result = TestListenableWorkerBuilder<SyncWorker>(context).setWorkerFactory(factory).build().doWork()
        assertEquals(ListenableWorker.Result.success(), result)
        assertTrue(workManager.getWorkInfosForUniqueWork(Downloads.DOWNLOAD_WORK).get().isNotEmpty())
    }

    @Test fun unaCancionYaDescargadaNoSeVuelveAPedir() = runBlocking {
        val f = File(filesDir, "music/t1.flac").apply { parentFile!!.mkdirs(); writeText("ya") }
        db.files().upsert(FileEntity("t1", "done", f.length(), "music/t1.flac", null, 1))
        audio.audio["t2"] = bytes(10, 2)
        assertEquals(Downloader.Outcome.DONE, downloader.run())
        assertEquals(1, server.requestCount)
    }

    // --- respuestas que no son audio o llegan incompletas ---

    @Test fun unaPaginaHtmlNoSeGuardaComoCancion() = runBlocking {
        audio.audio["t2"] = bytes(10, 2)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.path!!.startsWith("/api/v1/tracks/t1/")) {
                    MockResponse().setHeader("Content-Type", "text/html; charset=utf-8")
                        .setBody("<html>Comprobando tu navegador…</html>")
                } else {
                    audio.dispatch(request)
                }
        }
        assertEquals(Downloader.Outcome.DONE, downloader.run())
        val f1 = db.files().byTrack("t1")!!
        assertEquals("failed", f1.state)
        assertEquals("El servidor no ha devuelto audio", f1.error)
        assertFalse(File(filesDir, "music/t1.part").exists())
        assertFalse(File(filesDir, "music/t1.audio").exists())
        assertEquals("done", db.files().byTrack("t2")!!.state)
    }

    @Test fun jsonTampocoPeroOctetStreamSi() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.path!!.startsWith("/api/v1/tracks/t1/")) {
                    MockResponse().setHeader("Content-Type", "application/json").setBody("""{"error":"x"}""")
                } else {
                    MockResponse().setHeader("Content-Type", "application/octet-stream").setBody(Buffer().write(bytes(20, 1)))
                }
        }
        downloader.run()
        assertEquals("failed", db.files().byTrack("t1")!!.state)
        assertEquals("done", db.files().byTrack("t2")!!.state)
        assertEquals("music/t2.audio", db.files().byTrack("t2")!!.path)
    }

    @Test fun siElTamanoNoCoincideConElTotalNoQuedaDone() = runBlocking {
        val full = bytes(1000, 3)
        audio.audio["t2"] = bytes(10, 4)
        File(filesDir, "music/t1.part").apply { parentFile!!.mkdirs(); writeBytes(full.copyOf(100)) }
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.path!!.startsWith("/api/v1/tracks/t1/")) {
                    // Dice que la canción entera mide 2000 bytes, pero 100 + 900 = 1000.
                    MockResponse().setResponseCode(206).setHeader("Content-Type", "audio/flac")
                        .setHeader("Content-Range", "bytes 100-999/2000")
                        .setBody(Buffer().write(full, 100, 900))
                } else {
                    audio.dispatch(request)
                }
        }
        downloader.run()
        val f1 = db.files().byTrack("t1")!!
        assertTrue(f1.state != "done")
        assertFalse(File(filesDir, "music/t1.flac").exists())
    }
}
