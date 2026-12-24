package dev.nimex.omniplayer.playback

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.nimex.omniplayer.api.OmniApi
import dev.nimex.omniplayer.data.FileEntity
import dev.nimex.omniplayer.data.OmniDatabase
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class TrackSourceTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var db: OmniDatabase
    private lateinit var filesDir: File
    private lateinit var source: TrackSource

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, OmniDatabase::class.java).allowMainThreadQueries().build()
        filesDir = tmp.newFolder("files")
        val api = OmniApi("https://musica.example/".toHttpUrl(), OkHttpClient(), { null })
        source = TrackSource(db.files(), api, filesDir)
    }

    @After fun tearDown() = db.close()

    private val streamT1 = "https://musica.example/api/v1/tracks/t1/stream?quality=auto"

    @Test fun conArchivoDescargadoDevuelveFile() = runBlocking {
        val f = File(filesDir, "music/t1.flac").apply { parentFile!!.mkdirs(); writeText("x") }
        db.files().upsert(FileEntity("t1", "done", 1, f.absolutePath, null, 1))
        val uri = source.resolve("t1")
        assertEquals("file", uri.scheme)
        assertEquals(f.absolutePath, uri.path)
    }

    @Test fun rutaRelativaAFilesDirTambienVale() = runBlocking {
        val f = File(filesDir, "music/t1.flac").apply { parentFile!!.mkdirs(); writeText("x") }
        db.files().upsert(FileEntity("t1", "done", 1, "music/t1.flac", null, 1))
        assertEquals(f.absolutePath, source.resolve("t1").path)
    }

    @Test fun doneSinArchivoVaAlServidorConQualityAuto() = runBlocking {
        db.files().upsert(FileEntity("t1", "done", 1, File(filesDir, "music/t1.flac").absolutePath, null, 1))
        assertEquals(streamT1, source.resolve("t1").toString())
    }

    @Test fun sinFileEntityOAMediasVaAlServidor() = runBlocking {
        assertEquals(streamT1, source.resolve("t1").toString())
        val part = File(filesDir, "music/t1.part").apply { parentFile!!.mkdirs(); writeText("x") }
        db.files().upsert(FileEntity("t1", "downloading", 1, part.absolutePath, null, 1))
        assertEquals(streamT1, source.resolve("t1").toString())
    }

    @Test fun rutaFueraDeFilesDirNoSeUsa() = runBlocking {
        val outside = tmp.newFile("fuera.flac").apply { writeText("x") }
        db.files().upsert(FileEntity("t1", "done", 1, outside.absolutePath, null, 1))
        assertEquals(streamT1, source.resolve("t1").toString())
    }

    // --- el origen se decide al abrir la canción, no al ponerla en la cola ---

    private val resolver by lazy { TrackResolver(source) }

    private fun open(uri: android.net.Uri) =
        resolver.resolveDataSpec(androidx.media3.datasource.DataSpec(uri)).uri

    @Test fun enLaColaVaUnaUriPropiaConElId() = runBlocking {
        val uri = source.uriFor("t1")
        assertEquals("omni", uri.scheme)
        assertEquals("t1", TrackSource.trackIdOf(uri))
    }

    @Test fun descargadaDespuesDePonerlaEnLaColaSuenaDelArchivo() = runBlocking {
        val queued = source.uriFor("t1")
        assertEquals(streamT1, open(queued).toString())
        val f = File(filesDir, "music/t1.flac").apply { parentFile!!.mkdirs(); writeText("x") }
        db.files().upsert(FileEntity("t1", "done", 1, "music/t1.flac", null, 1))
        assertEquals(android.net.Uri.fromFile(f), open(queued))
    }

    @Test fun archivoBorradoConLaCancionEnLaColaVuelveAlServidor() = runBlocking {
        val f = File(filesDir, "music/t1.flac").apply { parentFile!!.mkdirs(); writeText("x") }
        db.files().upsert(FileEntity("t1", "done", 1, "music/t1.flac", null, 1))
        val queued = source.uriFor("t1")
        assertEquals("file", open(queued).scheme)
        f.delete()
        assertEquals(streamT1, open(queued).toString())
    }

    @Test fun otrasUrisNoSeTocan() {
        val cover = android.net.Uri.parse("https://musica.example/api/v1/tracks/t1/cover")
        assertEquals(cover, open(cover))
    }
}
