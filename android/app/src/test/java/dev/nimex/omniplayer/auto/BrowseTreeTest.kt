package dev.nimex.omniplayer.auto

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.session.SessionError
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BrowseTreeTest {
    private lateinit var server: MockWebServer
    private lateinit var library: AutoLibrary
    private lateinit var db: OmniDatabase
    private lateinit var api: OmniApi
    private val connectivity = FakeConnectivity(true)
    private var loggedIn = true
    private var now = 0L
    private lateinit var tree: BrowseTree

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        library = AutoLibrary()
        server = MockWebServer().apply { dispatcher = library; start() }
        db = Room.inMemoryDatabaseBuilder(context, OmniDatabase::class.java).allowMainThreadQueries().build()
        api = OmniApi(server.url("/"), OkHttpClient(), { "tok" })
        tree = BrowseTree(api, db, connectivity, canUseServer = { loggedIn }, clock = { now })
    }

    @After fun tearDown() {
        db.close()
        server.shutdown()
    }

    private fun List<MediaItem>.ids() = map { it.mediaId }
    private fun List<MediaItem>.titles() = map { it.mediaMetadata.title.toString() }
    private fun cover(id: String) = "content://dev.nimex.omniplayer.covers/$id"

    private suspend fun error(block: suspend () -> Unit): BrowseException {
        try {
            block()
        } catch (e: BrowseException) {
            return e
        }
        fail("Se esperaba un error")
        throw AssertionError()
    }

    @Test fun laRaizEsUnaCarpeta() = runBlocking {
        val root = tree.root()
        assertEquals("root", root.mediaId)
        assertTrue(root.mediaMetadata.isBrowsable == true)
        assertFalse(root.mediaMetadata.isPlayable == true)
    }

    @Test fun conRedLaRaizTieneLasSeisEntradasEnOrden() = runBlocking {
        val items = tree.children("root")
        assertEquals(listOf("home", "likes", "playlists", "downloaded", "artists", "albums"), items.ids())
        assertEquals(listOf("Inicio", "Tus me gusta", "Listas", "Descargado", "Artistas", "Álbumes"), items.titles())
        assertTrue(items.all { it.mediaMetadata.isBrowsable == true && it.mediaMetadata.isPlayable == false })
        assertEquals(0, server.requestCount)
    }

    @Test fun sinRedSoloDescargadoYNingunaPeticion() = runBlocking {
        connectivity.online.value = false
        db.seedDownloaded("album:al1", "Disco", listOf(localTrack("t1"), localTrack("t2")))
        db.seedDownloaded("track:t7", "Canción t7", listOf(localTrack("t7")))

        val root = tree.children("root")
        assertEquals(listOf("downloaded"), root.ids())
        assertEquals(listOf("Descargado"), root.titles())

        val downloaded = tree.children("downloaded")
        assertEquals(listOf("downloaded:all", "downloaded:album:al1"), downloaded.ids())
        assertEquals(listOf("Todas las canciones", "Disco"), downloaded.titles())

        val songs = tree.children("downloaded:album:al1")
        assertEquals(listOf("downloaded:album:al1#t1", "downloaded:album:al1#t2"), songs.ids())
        assertTrue(songs.all { it.mediaMetadata.isPlayable == true })
        assertEquals(3, tree.children("downloaded:all").size)

        // Un álbum descargado también se abre por su id normal, sin red.
        assertEquals(listOf("album:al1#t1", "album:al1#t2"), tree.children("album:al1").ids())
        val e = error { tree.children("artists") }
        assertTrue(e.message!!, e.message!!.contains("Sin conexión"))
        assertEquals(0, server.requestCount)
    }

    @Test fun sinSesionNoSeUsaElServidor() = runBlocking {
        loggedIn = false
        assertEquals(listOf("downloaded"), tree.children("root").ids())
        error { tree.children("home") }
        error { tree.queueFor("album:al1#t1") }
        assertEquals(0, server.requestCount)
    }

    @Test fun unAlbumDevuelveSusCancionesReproduciblesEnOrdenConPortada() = runBlocking {
        val songs = tree.children("album:al1")
        assertEquals(listOf("album:al1#t1", "album:al1#t2", "album:al1#t3"), songs.ids())
        assertEquals(listOf("Canción t1", "Canción t2", "Canción t3"), songs.titles())
        songs.forEach {
            assertTrue(it.mediaMetadata.isPlayable == true)
            assertFalse(it.mediaMetadata.isBrowsable == true)
        }
        assertEquals(cover("t1"), songs[0].mediaMetadata.artworkUri.toString())
        // Sin la canción entera en los extras: el coche solo manda el id.
        assertNull(songs[0].mediaMetadata.extras)
        assertEquals("/api/v1/albums/al1", server.takeRequest().path)
    }

    @Test fun inicioTieneTuMixYLosAlbumesRecientes() = runBlocking {
        val items = tree.children("home")
        assertEquals(listOf("home#m1", "home#m2", "album:al2"), items.ids())
        assertTrue(items[2].mediaMetadata.isBrowsable == true)
        assertEquals(cover("t1"), items[2].mediaMetadata.artworkUri.toString())
    }

    @Test fun listasMeGustaArtistasYAlbumes() = runBlocking {
        assertEquals(listOf("likes#t3", "likes#t1"), tree.children("likes").ids())
        assertEquals(listOf("playlist:pl1", "playlist:pl2"), tree.children("playlists").ids())
        assertEquals(listOf("playlist:pl1#t2", "playlist:pl1#t5"), tree.children("playlist:pl1").ids())
        assertEquals(listOf("album:al1"), tree.children("artist:ar1").ids())
        assertEquals(listOf("album:al1", "album:al2"), tree.children("albums").ids())
        assertEquals(5, tree.children("artists").size)
    }

    @Test fun listasIncluyenLasGuardadasConSuDueno() = runBlocking {
        val items = tree.children("playlists")
        assertEquals(listOf("Para correr", "Ruta"), items.titles())
        assertTrue(items[1].mediaMetadata.subtitle.toString().startsWith("de Ana"))
        assertEquals("de Ana · 3 canciones", items[1].mediaMetadata.subtitle.toString())
    }

    @Test fun lasListasGrandesSePaginan() = runBlocking {
        assertEquals(listOf("artist:ar3", "artist:ar4"), tree.children("artists", page = 1, pageSize = 2).ids())
        tree.children("albums", page = 2, pageSize = 50)
        val req = generateSequence { server.takeRequest(0, java.util.concurrent.TimeUnit.SECONDS) }
            .first { it.requestUrl!!.encodedPath == "/api/v1/albums" }
        assertEquals("100", req.requestUrl!!.queryParameter("offset"))
        assertEquals("50", req.requestUrl!!.queryParameter("limit"))
        // Sin paginación se piden como mucho 500.
        tree.children("albums")
        assertEquals("500", server.takeRequest().requestUrl!!.queryParameter("limit"))
    }

    @Test fun elegirUnaCancionPoneLaColeccionEnteraDesdeElla() = runBlocking {
        val q = tree.queueFor("album:al1#t2")!!
        assertEquals(listOf("t1", "t2", "t3"), q.tracks.map { it.id })
        assertEquals(1, q.startIndex)
        val p = tree.queueFor("playlist:pl1#t5")!!
        assertEquals(listOf("t2", "t5"), p.tracks.map { it.id })
        assertEquals(1, p.startIndex)
        val single = tree.queueFor("track:t9")!!
        assertEquals(listOf("t9"), single.tracks.map { it.id })
        assertEquals(0, single.startIndex)
        // Un álbum entero (p. ej. un resultado de búsqueda) suena desde el principio.
        assertEquals(0, tree.queueFor("album:al1")!!.startIndex)
        // Los ids de la app (solo el de la canción) no son del árbol.
        assertNull(tree.queueFor("t1"))
    }

    @Test fun elegirDeInicioPoneLoQueSeEnseno() = runBlocking {
        assertEquals(listOf("home#m1", "home#m2", "album:al2"), tree.children("home").ids())
        library.mix = listOf("m3", "m2")
        val q = tree.queueFor("home#m2")!!
        assertEquals(listOf("m1", "m2"), q.tracks.map { it.id })
        assertEquals(1, q.startIndex)
        // Pasados 10 minutos se vuelve a pedir.
        now += BrowseTree.SHOWN_TTL_MS + 1
        val fresh = tree.queueFor("home#m2")!!
        assertEquals(listOf("m3", "m2"), fresh.tracks.map { it.id })
        assertEquals(1, fresh.startIndex)
        // Al cambiar de cuenta se olvida.
        library.mix = listOf("m4", "m2")
        tree.forget()
        assertEquals(listOf("m4", "m2"), tree.queueFor("home#m2")!!.tracks.map { it.id })
    }

    @Test fun loQueLlegaTrasCambiarDeCuentaNoSeApunta() = runBlocking {
        // Mientras se pide el mix cambia la cuenta: lo que llega después no vale para la nueva.
        library.onMix = { tree.forget() }
        tree.children("home")
        library.onMix = null
        library.mix = listOf("m3", "m2")
        assertEquals(listOf("m3", "m2"), tree.queueFor("home#m2")!!.tracks.map { it.id })
    }

    @Test fun loCaducadoSeQuitaAlApuntar() = runBlocking {
        tree.children("likes")
        tree.children("playlist:pl1")
        assertEquals(2, tree.shownCount())
        now += BrowseTree.SHOWN_TTL_MS + 1
        tree.children("album:al1")
        assertEquals(1, tree.shownCount())
    }

    @Test fun soloLaAppElCocheYElSistemaVenLaBiblioteca() {
        val own = "dev.nimex.omniplayer"
        fun can(pkg: String, car: Boolean = false, system: Boolean = false, mcc: Boolean = false) =
            canBrowseLibrary(pkg, own, car, system, mcc)
        assertTrue(can(own))
        assertTrue(can("com.google.android.projection.gearhead"))
        assertTrue(can("com.example.coche", car = true))
        assertTrue(can("com.android.systemui"))
        assertTrue(can("android", system = true))
        assertTrue(can("com.example.sistema", mcc = true))
        assertTrue(can("com.google.android.googlequicksearchbox"))
        assertFalse(can("com.example.otra"))
        assertFalse(can("com.android.bluetooth"))
        assertFalse(can("android.media.session.MediaController"))
    }

    @Test fun unaRespuestaNoValidaEsUnErrorConMensaje() = runBlocking {
        library.body = "{\"tracks\": 3}"
        val e = error { tree.children("likes") }
        assertTrue(e.message!!, e.message!!.startsWith("No se ha podido cargar"))
    }

    @Test fun descargadoSeEncolaSinRed() = runBlocking {
        connectivity.online.value = false
        db.seedDownloaded("likes", "Tus me gusta", listOf(localTrack("t3"), localTrack("t1")))
        val q = tree.queueFor("downloaded:likes#t1")!!
        assertEquals(listOf("t3", "t1"), q.tracks.map { it.id })
        assertEquals(1, q.startIndex)
        assertEquals(listOf("likes#t3", "likes#t1"), tree.children("likes").ids())
        assertEquals(0, server.requestCount)
    }

    @Test fun unFalloDeRedEsUnErrorConMensaje() = runBlocking {
        library.status = 500
        val e = error { tree.children("albums") }
        assertEquals(SessionError.ERROR_IO, e.code)
        assertTrue(e.message!!.startsWith("No se ha podido"))
        library.status = 401
        val expired = error { tree.children("likes") }
        assertEquals(SessionError.ERROR_SESSION_AUTHENTICATION_EXPIRED, expired.code)
        assertTrue(expired.message!!.contains("Abre OmniPlayer en el móvil"))
    }

    @Test fun unIdDesconocidoEsUnError() = runBlocking {
        assertEquals(SessionError.ERROR_BAD_VALUE, error { tree.children("nada") }.code)
    }

    @Test fun elClienteDeLasEscuchasDependeDelCoche() {
        assertEquals("android-auto", playClient(fromCar = true))
        assertEquals("android", playClient(fromCar = false))
        assertTrue(isCarPackage("com.google.android.projection.gearhead"))
        assertFalse(isCarPackage("dev.nimex.omniplayer"))
    }
}
