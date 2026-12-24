package dev.nimex.omniplayer.auto

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.nimex.omniplayer.api.OmniApi
import dev.nimex.omniplayer.data.OmniDatabase
import dev.nimex.omniplayer.playback.FakeConnectivity
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AutoSearchTest {
    private lateinit var server: MockWebServer
    private lateinit var library: AutoLibrary
    private lateinit var db: OmniDatabase
    private val connectivity = FakeConnectivity(true)
    private lateinit var search: AutoSearch

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        library = AutoLibrary()
        server = MockWebServer().apply { dispatcher = library; start() }
        db = Room.inMemoryDatabaseBuilder(context, OmniDatabase::class.java).allowMainThreadQueries().build()
        val api = OmniApi(server.url("/"), OkHttpClient(), { "tok" })
        search = AutoSearch(api, db, connectivity)
    }

    @After fun tearDown() {
        db.close()
        server.shutdown()
    }

    @Test fun conRedLlamaASearchYPoneCancionesAlbumesYArtistas() = runBlocking {
        val items = search.search("linkin")
        val req = server.takeRequest()
        assertEquals("/api/v1/search", req.requestUrl!!.encodedPath)
        assertEquals("linkin", req.requestUrl!!.queryParameter("q"))
        assertEquals(listOf("track:t1", "album:al1", "artist:ar1"), items.map { it.mediaId })
        val (song, album, artist) = items
        assertTrue(song.mediaMetadata.isPlayable == true)
        // Elegir un álbum de los resultados lo pone a sonar.
        assertTrue(album.mediaMetadata.isPlayable == true)
        assertFalse(album.mediaMetadata.isBrowsable == true)
        assertTrue(artist.mediaMetadata.isBrowsable == true)
        assertFalse(artist.mediaMetadata.isPlayable == true)
        assertEquals(server.url("/api/v1/tracks/t1/cover").toString(), song.mediaMetadata.artworkUri.toString())
    }

    @Test fun sinRedBuscaEnLoDescargado() = runBlocking {
        connectivity.online.value = false
        db.seedDownloaded("album:al1", "Disco", listOf(localTrack("t1", "Numb"), localTrack("t2", "In the End")))
        val items = search.search("numb")
        assertEquals(listOf("track:t1"), items.map { it.mediaId })
        assertEquals(2, search.search("linkin").size)
        assertEquals(0, server.requestCount)
    }

    @Test fun conElTextoEnBlancoNoBusca() = runBlocking {
        assertEquals(emptyList<Any>(), search.search("  "))
        connectivity.online.value = false
        assertEquals(emptyList<Any>(), search.search(""))
        assertEquals(0, server.requestCount)
    }

    @Test fun unErrorDelServidorEsUnErrorConMensaje() = runBlocking {
        library.status = 500
        try {
            search.search("linkin")
            throw AssertionError("Se esperaba un error")
        } catch (e: BrowseException) {
            assertTrue(e.message!!.startsWith("No se ha podido"))
        }
    }

    @Test fun porVozSuenanLasCancionesEncontradas() = runBlocking {
        val q = search.queueForVoice("linkin")!!
        assertEquals(listOf("t1"), q.tracks.map { it.id })
        assertEquals(0, q.startIndex)
    }

    @Test fun porVozSinRedSuenaLoDescargado() = runBlocking {
        connectivity.online.value = false
        db.seedDownloaded("album:al1", "Disco", listOf(localTrack("t1", "Numb"), localTrack("t2", "In the End")))
        assertEquals(listOf("t2"), search.queueForVoice("in the end")!!.tracks.map { it.id })
        // «Pon música» sin más: todo lo descargado.
        assertEquals(2, search.queueForVoice("")!!.tracks.size)
        assertEquals(0, server.requestCount)
    }
}
