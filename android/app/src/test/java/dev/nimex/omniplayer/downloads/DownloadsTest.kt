package dev.nimex.omniplayer.downloads

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import dev.nimex.omniplayer.api.OmniApi
import dev.nimex.omniplayer.data.CollectionEntity
import dev.nimex.omniplayer.data.DownloadSummary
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
import org.junit.After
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

/** Servidor falso con un álbum, los «me gusta», una lista y canciones sueltas que cada prueba puede cambiar. */
class FakeLibrary : Dispatcher() {
    @Volatile var album: List<String> = listOf("t1", "t2", "t3")
    @Volatile var likes: List<String> = listOf("t1")
    @Volatile var mix: List<String> = listOf("t3", "t4")
    @Volatile var playlist: List<String> = listOf("t2", "t5")
    @Volatile var albumGone = false
    @Volatile var sharedGone = false
    @Volatile var oldServer = false

    fun trackJson(id: String) =
        """{"id":"$id","title":"Canción $id","artist":"Artista","album":"Disco","albumId":"al1","artistId":"ar1",
           "trackNo":1,"discNo":1,"durationMs":1000,"codec":"flac","bitrate":900,"hasCover":true}"""

    private fun tracks(ids: List<String>) = ids.joinToString(",", "[", "]") { trackJson(it) }

    private fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)

    override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.requestUrl!!.encodedPath
        return when {
            path == "/api/v1/me/mix" -> json("""{"tracks":${tracks(mix)},"generatedFor":"2026-12-25"}""")
            path == "/api/v1/me/likes/tracks" -> json("""{"tracks":${tracks(likes)}}""")
            path == "/api/v1/albums/al1" && albumGone -> MockResponse().setResponseCode(404)
                .setBody("""{"error":"No existe"}""")
            path == "/api/v1/albums/al1" -> json(
                """{"album":{"id":"al1","title":"Disco","artist":"Artista","artistId":"ar1","trackCount":${album.size},
                   "durationMs":3000},"tracks":${tracks(album)}}""",
            )
            path == "/api/v1/playlists/pl1" -> json(
                """{"playlist":{"id":"pl1","name":"Lista","trackCount":${playlist.size},"durationMs":1,
                   "coverTrackIds":[],"createdAt":1,"updatedAt":1,"entries":[${
                    playlist.mapIndexed { i, id -> """{"id":$i,"track":${trackJson(id)},"addedAt":1}""" }
                        .joinToString(",")
                }]}}""",
            )
            path == "/api/v1/playlists/pl2" && oldServer -> MockResponse().setResponseCode(404)
                .setBody("""{"error":"No existe."}""")
            path == "/api/v1/playlists/pl2" && sharedGone -> MockResponse().setResponseCode(404)
                .setBody("""{"error":"No existe esa lista."}""")
            path == "/api/v1/playlists/pl2" -> json(
                """{"playlist":{"id":"pl2","name":"Ruta","trackCount":1,"durationMs":1,"coverTrackIds":[],
                   "createdAt":1,"updatedAt":1,"owner":{"id":"u2","name":"Ana"},"isPublic":true,"saved":true,
                   "entries":[{"id":0,"track":${trackJson("t5")},"addedAt":1}]}}""",
            )
            path.startsWith("/api/v1/tracks/") && path.count { it == '/' } == 4 ->
                json(trackJson(path.substringAfterLast('/')))
            else -> MockResponse().setResponseCode(404)
        }
    }
}

@RunWith(RobolectricTestRunner::class)
class DownloadsTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: MockWebServer
    private lateinit var library: FakeLibrary
    private lateinit var db: OmniDatabase
    private lateinit var filesDir: File
    private lateinit var workManager: WorkManager
    private lateinit var settings: DownloadSettings
    private lateinit var downloads: Downloads
    private lateinit var scope: CoroutineScope
    private var canWrite = true

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().setExecutor(SynchronousExecutor()).build(),
        )
        workManager = WorkManager.getInstance(context)
        library = FakeLibrary()
        server = MockWebServer().apply { dispatcher = library; start() }
        db = Room.inMemoryDatabaseBuilder(context, OmniDatabase::class.java).allowMainThreadQueries().build()
        filesDir = tmp.newFolder("files")
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        settings = DownloadSettings(
            PreferenceDataStoreFactory.create(scope = scope) { File(tmp.root, "descargas.preferences_pb") },
        )
        val api = OmniApi(server.url("/"), OkHttpClient(), { "tok" })
        downloads = Downloads(db, api, workManager, settings, filesDir, canWrite = { canWrite })
    }

    @After fun tearDown() {
        db.close()
        server.shutdown()
        scope.cancel()
    }

    private fun trackCount(): Int = db.query("SELECT COUNT(*) FROM tracks", null).use { it.moveToFirst(); it.getInt(0) }

    /** Simula una canción ya descargada. */
    private suspend fun downloaded(id: String): File {
        val f = File(filesDir, "music/$id.flac").apply { parentFile!!.mkdirs(); writeText("audio $id") }
        db.files().upsert(FileEntity(id, "done", f.length(), "music/$id.flac", null, 1))
        return f
    }

    @Test fun marcarUnAlbumGuardaLaColeccionSusCancionesYEncolaLaDescarga() = runBlocking {
        downloads.mark("album:al1", "Disco", "t1")
        assertTrue(downloads.isMarked("album:al1").first())
        assertEquals(3, trackCount())
        assertEquals(listOf("t1", "t2", "t3"), db.files().neededTrackIds().sorted())
        val col = db.collections().all().first().single()
        assertEquals(CollectionEntity("album:al1", "Disco", "t1", col.addedAt), col)
        val work = workManager.getWorkInfosForUniqueWork(Downloads.DOWNLOAD_WORK).get()
        assertEquals(1, work.size)
        assertEquals(WorkInfo.State.ENQUEUED, work.single().state)
    }

    @Test fun marcarLikesListaYCancionSuelta() = runBlocking {
        downloads.mark("likes", "Me gusta", null)
        downloads.mark("playlist:pl1", "Lista", null)
        downloads.mark("track:t9", "Canción t9", "t9")
        assertEquals(listOf("t1", "t2", "t5", "t9"), db.files().neededTrackIds().sorted())
        assertEquals(4, trackCount())
    }

    @Test fun marcarElMixDelDiaBajaSusCanciones() = runBlocking {
        downloads.mark(Downloads.MIX, "Tu mix del día", null)
        assertEquals(listOf("t3", "t4"), db.files().neededTrackIds().sorted())
    }

    @Test fun unaCancionEnDosColeccionesSoloSeBorraCuandoNingunaLaPide() = runBlocking {
        downloads.mark("likes", "Me gusta", null)
        downloads.mark("album:al1", "Disco", null)
        val t1 = downloaded("t1")
        val t2 = downloaded("t2")

        downloads.unmark("album:al1")
        assertFalse(downloads.isMarked("album:al1").first())
        assertTrue("t1 sigue en «me gusta»", t1.exists())
        assertEquals("done", db.files().byTrack("t1")?.state)
        assertFalse(t2.exists())
        assertNull(db.files().byTrack("t2"))

        downloads.unmark("likes")
        assertFalse(t1.exists())
        assertNull(db.files().byTrack("t1"))
        assertEquals(0, trackCount())
    }

    @Test fun quitarBorraTambienDescargasAMediasYFallidas() = runBlocking {
        downloads.mark("album:al1", "Disco", null)
        val part = File(filesDir, "music/t2.part").apply { parentFile!!.mkdirs(); writeText("medio") }
        db.files().upsert(FileEntity("t2", "downloading", 5, "music/t2.part", null, 1))
        db.files().upsert(FileEntity("t3", "failed", 0, null, "Error del servidor (500)", 1))

        downloads.unmark("album:al1")
        assertFalse(part.exists())
        assertNull(db.files().byTrack("t2"))
        assertNull(db.files().byTrack("t3"))
    }

    @Test fun refreshAllAnadeLoNuevoYBorraLoQueYaNoEsta() = runBlocking {
        downloads.mark("album:al1", "Disco", null)
        val t3 = downloaded("t3")

        library.album = listOf("t1", "t2", "t3", "t4")
        downloads.refreshAll()
        assertEquals(listOf("t1", "t2", "t3", "t4"), db.files().neededTrackIds().sorted())
        assertEquals(4, trackCount())

        library.album = listOf("t1", "t2", "t4")
        downloads.refreshAll()
        assertEquals(listOf("t1", "t2", "t4"), db.files().neededTrackIds().sorted())
        assertFalse(t3.exists())
        assertNull(db.files().byTrack("t3"))
    }

    @Test fun refreshAllQuitaUnaColeccionQueYaNoExisteEnElServidor() = runBlocking {
        downloads.mark("album:al1", "Disco", null)
        val t1 = downloaded("t1")
        library.albumGone = true
        downloads.refreshAll()
        assertFalse(downloads.isMarked("album:al1").first())
        assertFalse(t1.exists())
    }

    @Test fun unaListaAjenaQueSuDuenoHacePrivadaSeQuitaAlSincronizar() = runBlocking {
        downloads.mark("playlist:pl2", "Ruta", null, ownerName = "Ana")
        val t5 = downloaded("t5")
        library.sharedGone = true
        downloads.refreshAll()
        assertFalse(downloads.isMarked("playlist:pl2").first())
        assertFalse(t5.exists())
    }

    @Test fun unServidorAntiguoSinLaRutaDeListasNoQuitaLasDescargas() = runBlocking {
        downloads.mark("playlist:pl2", "Ruta", null, ownerName = "Ana")
        val t5 = downloaded("t5")
        library.oldServer = true
        downloads.refreshAll()
        assertTrue(downloads.isMarked("playlist:pl2").first())
        assertTrue(t5.exists())
    }

    @Test fun unaListaAjenaQueSigueSiendoPublicaConservaAlDueno() = runBlocking {
        downloads.mark("playlist:pl2", "Ruta", null, ownerName = "Ana")
        downloads.refreshAll()
        assertTrue(downloads.isMarked("playlist:pl2").first())
        assertEquals("Ana", db.collections().list().single { it.key == "playlist:pl2" }.ownerName)
    }

    @Test fun removeAllBorraColeccionesArchivosYTrabajos() = runBlocking {
        downloads.mark("album:al1", "Disco", null)
        downloaded("t1")
        File(filesDir, "music/t2.part").writeText("medio")
        downloads.removeAll()
        assertFalse(File(filesDir, "music").exists())
        assertTrue(db.collections().all().first().isEmpty())
        assertNull(db.files().byTrack("t1"))
        val work = workManager.getWorkInfosForUniqueWork(Downloads.DOWNLOAD_WORK).get()
        assertTrue(work.all { it.state == WorkInfo.State.CANCELLED })
    }

    @Test fun sinCuentaNoSeEscribeNada() = runBlocking {
        canWrite = false
        downloads.mark("album:al1", "Disco", null)
        assertFalse(downloads.isMarked("album:al1").first())
        assertEquals(0, trackCount())
        downloads.refreshAll()
        assertEquals(0, trackCount())
    }

    @Test fun progresoCuentaLoDescargadoLoQueFaltaYLosFallos() = runBlocking {
        downloads.mark("album:al1", "Disco", null)
        val f = downloaded("t1")
        db.files().upsert(FileEntity("t2", "failed", 0, null, "Error del servidor (404)", 1))
        assertEquals(DownloadSummary(done = 1, total = 3, bytes = f.length(), failed = 1), downloads.progress.first())
    }

    // --- al abrir la app y tras un «me gusta» ---

    private fun downloadWork() = workManager.getWorkInfosForUniqueWork(Downloads.DOWNLOAD_WORK).get()

    @Test fun alAbrirSePoneAlDiaLoMarcadoYSeEncola() = runBlocking {
        downloads.mark("album:al1", "Disco", null)
        workManager.cancelAllWork().result.get()
        library.album = listOf("t1", "t2", "t3", "t4")
        downloads.refreshAndEnqueue()
        assertEquals(listOf("t1", "t2", "t3", "t4"), db.files().neededTrackIds().sorted())
        assertTrue(downloadWork().any { it.state == WorkInfo.State.ENQUEUED })
    }

    @Test fun alAbrirSinNadaMarcadoNoPideNadaAlServidor() = runBlocking {
        downloads.refreshAndEnqueue()
        assertEquals(0, server.requestCount)
    }

    @Test fun alAbrirSinRedNoFallaYEncolaIgual() = runBlocking {
        downloads.mark("album:al1", "Disco", null)
        workManager.cancelAllWork().result.get()
        server.shutdown()
        downloads.refreshAndEnqueue() // no lanza
        assertEquals(listOf("t1", "t2", "t3"), db.files().neededTrackIds().sorted())
        assertTrue(downloadWork().any { it.state == WorkInfo.State.ENQUEUED })
    }

    @Test fun alAbrirConLaSesionCaducadaNoFalla() = runBlocking {
        downloads.mark("album:al1", "Disco", null)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) =
                MockResponse().setResponseCode(401).setBody("""{"error":"Sesión no válida"}""")
        }
        downloads.refreshAndEnqueue() // no lanza
        assertEquals(listOf("t1", "t2", "t3"), db.files().neededTrackIds().sorted())
    }

    @Test fun trasUnMeGustaSePoneAlDiaLaColeccionLikesSiEstaMarcada() = runBlocking {
        downloads.mark("likes", "Me gusta", null)
        downloads.mark("album:al1", "Disco", null)
        workManager.cancelAllWork().result.get()
        library.likes = listOf("t1", "t8")
        library.album = listOf("t1", "t2", "t3", "t4")
        val before = server.requestCount
        downloads.refreshIfMarked(Downloads.LIKES)
        assertEquals("solo se pide «likes»", before + 1, server.requestCount)
        assertEquals(listOf("t1", "t2", "t3", "t8"), db.files().neededTrackIds().sorted())
        assertTrue(downloadWork().any { it.state == WorkInfo.State.ENQUEUED })
    }

    @Test fun trasUnMeGustaSinLikesMarcadaNoPideNada() = runBlocking {
        downloads.mark("album:al1", "Disco", null)
        val before = server.requestCount
        downloads.refreshIfMarked(Downloads.LIKES)
        assertEquals(before, server.requestCount)
    }
}
