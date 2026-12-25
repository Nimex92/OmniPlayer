package dev.nimex.omniplayer.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.decode.BitmapFactoryDecoder
import coil3.request.allowHardware
import dev.nimex.omniplayer.api.Album
import dev.nimex.omniplayer.api.Artist
import dev.nimex.omniplayer.api.BecauseYouListen
import dev.nimex.omniplayer.api.DiscoverArtist
import dev.nimex.omniplayer.api.DownloadJob
import dev.nimex.omniplayer.api.ExternalArtist
import dev.nimex.omniplayer.api.ExternalTrack
import dev.nimex.omniplayer.api.Mix
import dev.nimex.omniplayer.api.LibraryApi
import dev.nimex.omniplayer.api.MyProfile
import dev.nimex.omniplayer.api.Person
import dev.nimex.omniplayer.api.Playlist
import dev.nimex.omniplayer.api.PlaylistDetail
import dev.nimex.omniplayer.api.PlaylistEntry
import dev.nimex.omniplayer.api.PlaylistOwner
import dev.nimex.omniplayer.api.Recommendations
import dev.nimex.omniplayer.api.SearchResult
import dev.nimex.omniplayer.api.TopArtist
import dev.nimex.omniplayer.api.UserProfile
import dev.nimex.omniplayer.api.Track
import dev.nimex.omniplayer.data.DownloadSummary
import dev.nimex.omniplayer.data.DownloadedCollection
import dev.nimex.omniplayer.devices.Command
import dev.nimex.omniplayer.devices.DeviceInfo
import dev.nimex.omniplayer.devices.DevicesState
import dev.nimex.omniplayer.devices.LinkStatus
import dev.nimex.omniplayer.devices.RemoteState
import dev.nimex.omniplayer.devices.RemoteView
import dev.nimex.omniplayer.likes.Likes
import dev.nimex.omniplayer.playback.FakeConnectivity
import dev.nimex.omniplayer.ui.theme.OmniTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.IOException

/** Biblioteca inventada (en español) para pintar las pantallas. */
private class SampleLibrary : LibraryApi {
    private val names = mapOf("ar1" to "Marea Alta", "ar2" to "Los Faros", "ar3" to "Clara Bruma", "ar4" to "Noche de Cometas")
    private val albums = listOf(
        Album("al1", "Luz de invierno", "Marea Alta", "ar1", 2021, 4, 841_000, "t1"),
        Album("al2", "Ciudades de papel", "Los Faros", "ar2", 2019, 2, 379_000, "t5"),
        Album("al3", "Agua y sal", "Clara Bruma", "ar3", 2023, 2, 423_000, "t7"),
        Album("al4", "Órbitas", "Noche de Cometas", "ar4", 2017, 2, 495_000, "t9"),
    )
    private fun t(id: String, title: String, ar: String, al: String, no: Int, sec: Int) = Track(
        id, title, names.getValue(ar), albums.first { it.id == al }.title, al, ar, no, 1, sec * 1000L, "flac", 920, true,
    )
    val tracks = listOf(
        t("t1", "Primera luz", "ar1", "al1", 1, 214), t("t2", "Escarcha", "ar1", "al1", 2, 187),
        t("t3", "Faro del norte", "ar1", "al1", 3, 241), t("t4", "Ventanas abiertas", "ar1", "al1", 4, 199),
        t("t5", "Calle mayor", "ar2", "al2", 1, 176), t("t6", "Papel mojado", "ar2", "al2", 2, 203),
        t("t7", "Mareas", "ar3", "al3", 1, 228), t("t8", "Sal en la piel", "ar3", "al3", 2, 195),
        t("t9", "Cometa azul", "ar4", "al4", 1, 262), t("t10", "Gravedad cero", "ar4", "al4", 2, 233),
    )
    private fun byId(vararg ids: String) = ids.map { id -> tracks.first { it.id == id } }
    private fun artistOf(id: String) = Artist(id, names.getValue(id), 1, 2, tracks.first { it.artistId == id }.id)

    override suspend fun mix() = Mix(byId("t7", "t1", "t9", "t5", "t3", "t8"), "2026-12-25")
    override suspend fun recentAlbums() = albums.take(2)
    override suspend fun recommendations() =
        Recommendations(listOf(BecauseYouListen(artistOf("ar1"), listOf(artistOf("ar3"), artistOf("ar4")))), albums.drop(2).reversed())
    override suspend fun likedTracks() = byId("t1", "t7")
    override suspend fun likedIds() = setOf("t1", "t7")
    override suspend fun like(trackId: String) = Unit
    override suspend fun unlike(trackId: String) = Unit
    override suspend fun playlists() = listOf(
        Playlist("pl1", "Para correr", 3, 600_000, listOf("t9"), 1, 1, isPublic = true),
        Playlist("pl2", "Solo para mí", 2, 400_000, listOf("t1"), 1, 1),
    )
    private val ajena = Playlist(
        "pl9", "Ruta del Cantábrico", 2, 400_000, listOf("t5"), 1, 1,
        owner = PlaylistOwner("u2", "Ana"), isPublic = true, saved = false,
    )
    override suspend fun playlist(id: String): PlaylistDetail = PlaylistDetail(
        ajena.id, ajena.name, 2, ajena.durationMs, ajena.coverTrackIds, 1, 1,
        entries = byId("t5", "t6").mapIndexed { i, t -> PlaylistEntry(i.toLong(), t, 1) },
        owner = ajena.owner, isPublic = true, saved = false,
    )
    override suspend fun albums(offset: Int, limit: Int, sort: String) = albums
    override suspend fun album(id: String) = albums.first { it.id == id } to tracks.filter { it.albumId == id }
    override suspend fun artists() = names.keys.map(::artistOf)
    override suspend fun artist(id: String) = artistOf(id) to albums.filter { it.artistId == id }
    override suspend fun artistTop(id: String) = tracks.filter { it.artistId == id }
    override suspend fun search(q: String) = SearchResult(
        tracks = tracks.filter { it.title.contains(q, true) },
        people = listOf(Person("u2", "Ana", null)),
        playlists = listOf(ajena),
    )
    override suspend fun savedPlaylists(): List<Playlist> = listOf(ajena)
    override suspend fun setPlaylistPublic(id: String, isPublic: Boolean): Playlist = throw IOException("no usada")
    override suspend fun createPlaylist(name: String): Playlist = throw IOException("no usada")
    override suspend fun renamePlaylist(id: String, name: String): Playlist = throw IOException("no usada")
    override suspend fun deletePlaylist(id: String) = throw IOException("no usada")
    override suspend fun addToPlaylist(id: String, trackIds: List<String>): PlaylistDetail = throw IOException("no usada")
    override suspend fun removeFromPlaylist(id: String, entryId: Long): PlaylistDetail = throw IOException("no usada")
    override suspend fun reorderPlaylist(id: String, entryIds: List<Long>): PlaylistDetail = throw IOException("no usada")
    override suspend fun radio(trackId: String): List<Track> = throw IOException("no usada")
    override suspend fun savePlaylist(id: String) = Unit
    override suspend fun unsavePlaylist(id: String) = Unit
    override suspend fun myProfile(): MyProfile = MyProfile("u1", "Lucía Prieto", "lucia@example.com", null, 1, 42)
    override suspend fun userProfile(id: String): UserProfile = UserProfile(id, "Ana", null, 0)
    override suspend fun updateName(name: String): MyProfile = MyProfile("u1", name, "ana@x.org", null, 0, 0)
    override suspend fun uploadAvatar(bytes: ByteArray, mimeType: String): MyProfile = myProfile()
    override suspend fun removeAvatar(): MyProfile = myProfile()
    override suspend fun topArtists(range: String, limit: Int?): List<TopArtist> =
        listOf(TopArtist("ar1", "Marea Alta", "t1", 12), TopArtist("ar3", "Clara Bruma", "t7", 7))
    override suspend fun topTracks(range: String, limit: Int?): List<Track> = byId("t1", "t7", "t9")
    override suspend fun track(id: String): Track = tracks.first { it.id == id }
    override suspend fun discover(): List<DiscoverArtist> = listOf(DiscoverArtist(42, "Artista externo", listOf("Marea Alta")))
    override suspend fun externalArtist(deezerId: Long): Pair<ExternalArtist, List<ExternalTrack>> = throw IOException("no usada")
    override suspend fun externalSearch(q: String): List<ExternalTrack> = emptyList()
    override suspend fun startDownload(deezerTrackId: Long): DownloadJob = throw IOException("no usada")
    override suspend fun downloadJob(id: String): DownloadJob = throw IOException("no usada")
}

/**
 * Pinta la app entera (pestañas, Inicio, Álbum, Reproductor, Descargas) con dependencias falsas: el mismo recorrido
 * que `SmokeTest` sin el servicio. Guarda una captura de cada pantalla en `build/capturas/` (Robolectric con gráficos
 * nativos).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w393dp-h851dp-xxhdpi")
class ScreensTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val covers = File(context.cacheDir, "portadas")
    private val library = SampleLibrary()
    private val net = FakeConnectivity(true)
    private val player = FakePlayer()
    private val downloads = FakeDownloads()
    private val offline = FakeOffline()
    private val messages = Messages()
    private val likes = Likes(library, FakePendingLikeDao(), net, active = { true })

    @Before
    fun setUp() {
        covers.mkdirs()
        // Sin mapas de bits de hardware (la captura se dibuja por software) y con BitmapFactory (Robolectric no
        // tiene ImageDecoder).
        SingletonImageLoader.setUnsafe(
            ImageLoader.Builder(context)
                .allowHardware(false)
                .components { add(BitmapFactoryDecoder.Factory()) }
                .build(),
        )
    }

    @After
    fun tearDown() = SingletonImageLoader.reset()

    private val palette = listOf(
        0xFF8B5CF6.toInt() to 0xFFD946EF.toInt(), 0xFF0EA5E9.toInt() to 0xFF6366F1.toInt(),
        0xFFF97316.toInt() to 0xFFDB2777.toInt(), 0xFF14B8A6.toInt() to 0xFF0F766E.toInt(),
        0xFFFACC15.toInt() to 0xFFEA580C.toInt(),
    )

    /** Portada de prueba (degradado según la canción) en un archivo local. */
    private fun coverFile(id: String): String {
        val f = File(covers, "$id.png")
        if (!f.exists()) {
            val (a, b) = palette[(id.filter { it.isDigit() }.toIntOrNull() ?: 0) % palette.size]
            val bmp = Bitmap.createBitmap(600, 600, Bitmap.Config.ARGB_8888)
            Canvas(bmp).drawRect(0f, 0f, 600f, 600f, Paint().apply {
                shader = LinearGradient(0f, 0f, 600f, 600f, a, b, Shader.TileMode.CLAMP)
            })
            f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        return Uri.fromFile(f).toString()
    }

    private val loggedOut = mutableListOf<Unit>()

    private fun deps(
        api: LibraryApi = library,
        connectivity: dev.nimex.omniplayer.playback.Connectivity = net,
        devices: FakeRemoteLink = FakeRemoteLink(),
        controls: PlayerControls = player,
        admin: Boolean = false,
    ): UiDeps {
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)
        val preview = dev.nimex.omniplayer.discover.PreviewPlayer(FakeClipAudio(), controls, { null }, messages, scope)
        val attached = dev.nimex.omniplayer.discover.AttachedPlayer(controls, { controls.playQueue(it, 0, false) }, preview)
        val externalDownloads =
            dev.nimex.omniplayer.discover.ExternalDownloads(api, { attached }, messages, scope, {})
        return UiDeps(
            api = api, connectivity = connectivity, offline = offline, downloads = downloads, likes = likes,
            playlists = dev.nimex.omniplayer.playlists.Playlists(api, downloads, messages),
            messages = messages, player = controls, coverUrl = ::coverFile, externalPictureUrl = { null }, externalCoverUrl = { null },
            play = { tracks, start, shuffle, _ -> controls.playQueue(tracks, start, shuffle) },
            likeToggle = { _, _ -> }, radio = {}, appScope = scope,
            logout = { loggedOut += Unit },
            account = MutableStateFlow(Account("u1", "Lucía Prieto", "lucia@example.com", "musica.example", role = if (admin) "admin" else "user")),
            avatarUrl = { _, _ -> null },
            onProfileChanged = {},
            devices = devices,
            preview = preview,
            externalDownloads = externalDownloads,
            externalPlay = dev.nimex.omniplayer.discover.ExternalPlay(
                externalDownloads, api, { attached }, { admin }, messages, scope,
            ),
            libraryChanged = kotlinx.coroutines.flow.MutableSharedFlow(),
            searchSettings = dev.nimex.omniplayer.ui.search.SearchSettings(
                androidx.datastore.preferences.core.PreferenceDataStoreFactory.create(scope = scope) {
                    File(context.cacheDir, "busqueda-${System.nanoTime()}.preferences_pb")
                },
            ),
        )
    }

    private fun waitFor(text: String) = compose.waitUntil(5_000) {
        compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun shot(name: String) {
        // Coil carga las portadas en otros hilos: se deja tiempo y se vacía la cola del hilo principal.
        repeat(10) {
            Thread.sleep(100)
            compose.waitForIdle()
        }
        val dir = File("build/capturas").apply { mkdirs() }
        // Se dibuja la ventana entera en un lienzo por software.
        val view = compose.activity.window.decorView
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bmp)) }
        File(dir, "android-$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun inicioAlbumReproductorYDescargas() {
        library.tracks.forEach { coverFile(it.id) }
        offline.collectionsFlow.value = listOf(DownloadedCollection("likes", "Tus me gusta", "t7"))
        compose.setContent { OmniTheme { OmniShell(deps(), userName = "Lucía Prieto") } }

        waitFor("Tu mix del día")
        compose.onNodeWithText(", Lucía Prieto", substring = true).assertExists()
        waitFor("Hecho para ti")
        shot("inicio")

        compose.onAllNodesWithText("Luz de invierno")[0].performClick()
        waitFor("Primera luz")
        compose.onNodeWithText("Descargar").performClick()
        assertEquals("album:al1", downloads.marks.single().first)
        downloads.progressFlow("album:al1").value = DownloadSummary(4, 4, 38_000_000, 0)
        waitFor("Descargado")
        shot("album")

        compose.onNodeWithContentDescription("Reproducir Luz de invierno").performClick()
        assertEquals(listOf("t1", "t2", "t3", "t4"), player.played!!.first.map { it.id })
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasTestTag("minirreproductor") and hasText("Primera luz")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("minirreproductor").performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasContentDescription("Cerrar el reproductor")).fetchSemanticsNodes().isNotEmpty()
        }
        shot("reproductor")

        compose.onNodeWithContentDescription("Cerrar el reproductor").performClick()
        compose.onNodeWithContentDescription("Atrás").performClick()
        waitFor("Tu mix del día")
        downloads.summary.value = DownloadSummary(done = 5, total = 6, bytes = 47_500_000, failed = 0)
        offline.collectionsFlow.value = listOf(
            DownloadedCollection("album:al1", "Luz de invierno", "t1"),
            DownloadedCollection("likes", "Tus me gusta", "t7"),
        )
        compose.onNodeWithContentDescription("Descargas y ajustes").performClick()
        waitFor("Descargar también con datos")
        compose.onAllNodes(hasText("Tu cuenta")).assertCountEquals(0)
        compose.onAllNodes(hasText("Cerrar sesión")).assertCountEquals(0)
        shot("descargas")
    }

    @Test
    fun anadirALaPrimeraListaCreaUna() {
        val fake = FakeLibraryApi()
        compose.setContent { OmniTheme { OmniShell(deps(fake), userName = "Lucía Prieto") } }
        waitFor("Álbum al1")
        compose.onNodeWithText("Álbum al1").performClick()
        waitFor("Canción t1")
        compose.onAllNodes(hasContentDescription("Más opciones de Canción t1"))[0].performClick()
        compose.onNodeWithText("Añadir a lista").performClick()
        waitFor("Nueva lista")
        compose.onNodeWithText("Nueva lista").performClick()
        compose.waitUntil(5_000) { fake.calls.any { it.startsWith("addToPlaylist:") } }
        assertEquals(
            listOf("createPlaylist:Mi lista n.º 1", "addToPlaylist:new1:t1"),
            fake.calls.filter { it.startsWith("createPlaylist") || it.startsWith("addToPlaylist") },
        )
    }

    @Test
    fun inicioMuestraLasSeccionesEnOrden() {
        compose.setContent { OmniTheme { OmniShell(deps(), userName = "Lucía Prieto") } }
        waitFor("Descubre fuera de tu biblioteca")
        val esperado = listOf(
            "Hecho para ti", "Porque escuchas Marea Alta", "Descubre fuera de tu biblioteca", "Redescubre",
            "Añadidos hace poco", "Tus artistas", "Álbumes", "Descargado",
        )
        offline.collectionsFlow.value = listOf(DownloadedCollection("likes", "Tus me gusta", "t7"))
        compose.onNodeWithText("Tu mix del día").assertExists()
        compose.onNodeWithText("Tus más escuchadas").assertExists()
        compose.onNodeWithText("Lo que más has escuchado este mes").assertExists()
        val lista = compose.onNodeWithTag("inicio")
        var antes = -1f
        for (t in esperado) {
            lista.performScrollToNode(hasText(t))
            compose.onNodeWithText(t).assertExists()
            val v = lista.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
            assertTrue("«$t» no puede ir antes que el anterior ($v < $antes)", v >= antes)
            antes = v
        }
    }

    @Test
    fun sinConexionElInicioSoloEnseñaLoDescargado() {
        offline.collectionsFlow.value = listOf(DownloadedCollection("likes", "Tus me gusta", "t7"))
        compose.setContent { OmniTheme { OmniShell(deps(connectivity = FakeConnectivity(false)), userName = "Lucía Prieto") } }
        waitFor("Descargado")
        for (t in listOf("Hecho para ti", "Descubre fuera de tu biblioteca", "Añadidos hace poco", "Tus artistas", "Álbumes")) {
            compose.onAllNodes(hasText(t)).assertCountEquals(0)
        }
    }

    @Test
    fun inicioTieneElAtajoAlPerfil() {
        compose.setContent { OmniTheme { OmniShell(deps(), userName = "Lucía Prieto") } }
        waitFor("Tu mix del día")
        compose.onNodeWithContentDescription("Tu perfil").assertExists()
    }

    @Test
    fun perfil() {
        compose.setContent { OmniTheme { OmniShell(deps(), userName = "Lucía Prieto") } }
        waitFor("Tu mix del día")
        compose.onNodeWithContentDescription("Tu perfil").performClick()
        waitFor("Solo lo ves tú")
        compose.onNodeWithText("Perfil").assertExists()
        compose.onNodeWithTag("perfil").performScrollToNode(hasText("Cerrar sesión"))
        compose.onNodeWithText("Cuenta").assertExists()
        compose.onNodeWithText("Cerrar sesión").assertExists()
        compose.onNodeWithText("lucia@example.com · musica.example").assertExists()
        compose.onNodeWithTag("perfil").performScrollToNode(hasText("Tus artistas más escuchados este mes"))
        shot("perfil")
    }

    @Test
    fun perfilSinRedPermiteCerrarSesion() {
        val off = FakeConnectivity(false)
        compose.setContent {
            OmniTheme { OmniShell(deps(FakeLibraryApi().apply { failing = true }, off), userName = "Lucía Prieto") }
        }
        compose.onNodeWithContentDescription("Tu perfil").performClick()
        waitFor("Cuenta")
        compose.onAllNodes(hasText("Lucía Prieto"))[0].assertExists()
        compose.onAllNodes(hasText("Solo lo ves tú")).assertCountEquals(0)
        compose.onNodeWithTag("perfil").performScrollToNode(hasText("Cerrar sesión"))
        compose.onNodeWithText("Cerrar sesión").performClick()
        compose.onAllNodes(hasText("¿Cerrar sesión?")).assertCountEquals(1)
        val buttons = compose.onAllNodes(hasText("Cerrar sesión") and hasClickAction())
        buttons[buttons.fetchSemanticsNodes().size - 1].performClick()
        compose.waitForIdle()
        assertEquals(1, loggedOut.size)
    }

    @Test
    fun bibliotecaTieneCrearListaSoloConRed() {
        val red = FakeConnectivity(true)
        compose.setContent { OmniTheme { OmniShell(deps(connectivity = red), userName = "Lucía Prieto") } }
        waitFor("Tu mix del día")
        compose.onNodeWithText("Biblioteca").performClick()
        waitFor("Tus me gusta")
        compose.onNodeWithContentDescription("Crear lista").assertExists()
        red.online.value = false
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasContentDescription("Crear lista")).fetchSemanticsNodes().isEmpty()
        }
    }

    @Test
    fun listaAjena() {
        library.tracks.forEach { coverFile(it.id) }
        compose.setContent { OmniTheme { OmniShell(deps(), userName = "Lucía Prieto") } }
        waitFor("Tu mix del día")
        compose.onNodeWithText("Biblioteca").performClick()
        waitFor("Lista · de Ana")
        compose.onNodeWithText("Ruta del Cantábrico").performClick()
        waitFor("Guardar en tu biblioteca")
        compose.onNodeWithText("de Ana").assertExists()
        compose.onAllNodes(hasText("Pública")).assertCountEquals(0)
        shot("lista-ajena")
    }

    @Test
    fun buscarPersonasYListas() {
        library.tracks.forEach { coverFile(it.id) }
        compose.setContent { OmniTheme { OmniShell(deps(), userName = "Lucía Prieto") } }
        waitFor("Tu mix del día")
        compose.onNodeWithText("Buscar").performClick()
        compose.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextInput("ana")
        // La búsqueda espera 300 ms de pausa al escribir: se adelanta el reloj del hilo principal.
        org.robolectric.shadows.ShadowLooper.idleMainLooper(500, java.util.concurrent.TimeUnit.MILLISECONDS)
        waitFor("Personas")
        waitFor("Listas")
        compose.onNodeWithText("Ana").assertExists()
        compose.onNodeWithText("Perfil").assertExists()
        compose.onNodeWithText("Ruta del Cantábrico").assertExists()
        compose.onNodeWithText("de Ana").assertExists()
        shot("buscar-personas")
    }

    @Test
    fun buscarEnsenaLasPastillasSoloConRed() {
        library.tracks.forEach { coverFile(it.id) }
        compose.setContent { OmniTheme { OmniShell(deps(), userName = "Lucía Prieto") } }
        waitFor("Tu mix del día")
        compose.onNodeWithText("Buscar").performClick()
        waitFor("Fuera de tu biblioteca")
        compose.onNodeWithText("Todo").assertExists()
        compose.onNodeWithText("Tu biblioteca").assertExists()
        compose.runOnUiThread { net.online.value = false }
        org.robolectric.shadows.ShadowLooper.idleMainLooper(500, java.util.concurrent.TimeUnit.MILLISECONDS)
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Fuera de tu biblioteca")).fetchSemanticsNodes().isEmpty() }
        compose.onAllNodes(hasText("Todo")).assertCountEquals(0)
    }

    /** Suena en el PC («Chrome en Linux») y este móvil («Xiaomi 14T») hace de mando. */
    @Test
    fun mandoADistancia() {
        library.tracks.forEach { coverFile(it.id) }
        val pc = DeviceInfo("pc-12345678", "Chrome en Linux", "computer")
        val me = DeviceInfo("movil-12345678", "Xiaomi 14T", "phone")
        val sound = RemoteState(library.tracks[6], 0, 2, 64_000, true, false, "off", 0.6f)
        val link = FakeRemoteLink(
            DevicesState(
                LinkStatus.OPEN, me.id, listOf(pc, me), pc.id, here = false,
                remote = RemoteView(pc.id, pc.name, sound, System.currentTimeMillis()),
            ),
        )
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)
        val controls = RemoteAwareControls(player, link, scope)
        compose.setContent { OmniTheme { OmniShell(deps(devices = link, controls = controls), userName = "Lucía Prieto") } }

        waitFor("Escuchando en Chrome en Linux")
        compose.onNode(hasTestTag("minirreproductor") and hasText("Mareas", substring = true, ignoreCase = false))
            .assertExists()

        // Poner un disco siendo mando lo manda al PC, no suena aquí.
        waitFor("Hecho para ti")
        compose.onAllNodesWithText("Luz de invierno")[0].performClick()
        waitFor("Primera luz")
        compose.onNodeWithContentDescription("Reproducir Luz de invierno").performClick()
        assertEquals(Command.PlayQueue(listOf("t1", "t2", "t3", "t4"), 0, false), link.sent.last())
        assertNull(player.played)
        compose.onNodeWithContentDescription("Atrás").performClick()
        waitFor("Tu mix del día")

        compose.onNodeWithContentDescription("Dispositivos").performClick()
        waitFor("Este dispositivo")
        compose.onNodeWithText("Dispositivos").assertExists()
        compose.onNode(hasText("Chrome en Linux") and hasClickAction()).assertIsSelected()
        sheetShot()
        compose.onNodeWithText("Xiaomi 14T").performClick()
        assertEquals(listOf(me.id), link.transfers)
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Este dispositivo")).fetchSemanticsNodes().isEmpty() }

        compose.onNodeWithContentDescription("Dispositivos").performClick()
        waitFor("Cambiar nombre")
        compose.onNodeWithText("Cambiar nombre").performClick()
        waitFor("Nombre del dispositivo")
        compose.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextClearance()
        compose.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextInput("Coche")
        compose.onNodeWithText("Guardar").performClick()
        compose.waitUntil(5_000) { link.renames.isNotEmpty() }
        assertEquals(listOf("Coche"), link.renames)
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Nombre del dispositivo")).fetchSemanticsNodes().isEmpty() }

        // La hoja sigue abierta. Un nombre vacío no vale.
        compose.onNodeWithText("Cambiar nombre").performClick()
        waitFor("Nombre del dispositivo")
        compose.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextClearance()
        compose.onNodeWithText("Guardar").performClick()
        waitFor("Escribe un nombre de 1 a 60 caracteres.")
        compose.onNodeWithText("Cancelar").performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Nombre del dispositivo")).fetchSemanticsNodes().isEmpty() }
        // Pulsar el que ya suena solo cierra la hoja.
        compose.onNode(hasText("Chrome en Linux") and hasClickAction()).performClick()
        assertEquals(listOf(me.id), link.transfers)
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Este dispositivo")).fetchSemanticsNodes().isEmpty() }

        // En grande: la franja, el botón y el volumen del PC.
        compose.onNodeWithTag("minirreproductor").performClick()
        waitFor("Reproduciendo")
        compose.onAllNodes(hasText("Escuchando en Chrome en Linux")).assertCountEquals(1)
        compose.onNodeWithContentDescription("Dispositivos").assertExists()
        compose.onNodeWithContentDescription("Volumen")
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(0.25f) }
        compose.waitForIdle()
        assertEquals(Command.Volume(0.25f), link.sent.last())
        shot("dispositivos")
    }

    @Test
    fun sinConexionNoHayDispositivos() {
        player.playQueue(library.tracks.take(2), 0, false)
        val link = FakeRemoteLink(DevicesState(status = LinkStatus.OFF))
        val controls = RemoteAwareControls(player, link, kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined))
        compose.setContent { OmniTheme { OmniShell(deps(devices = link, controls = controls), userName = "Lucía Prieto") } }
        waitFor("Tu mix del día")
        compose.onNodeWithTag("minirreproductor").assertExists()
        compose.onAllNodes(hasContentDescription("Dispositivos")).assertCountEquals(0)
        compose.onAllNodes(hasText("Escuchando en", substring = true)).assertCountEquals(0)
        compose.onNodeWithTag("minirreproductor").performClick()
        waitFor("Reproduciendo")
        compose.onAllNodes(hasContentDescription("Dispositivos")).assertCountEquals(0)
        compose.onAllNodes(hasContentDescription("Volumen")).assertCountEquals(0)
        compose.onAllNodes(hasText("Escuchando en", substring = true)).assertCountEquals(0)
    }

    /**
     * Captura de la hoja «Dispositivos». Va en su propia ventana, fuera de la de la actividad: se dibujan todas las
     * ventanas de la app, una encima de otra (Robolectric las guarda en `WindowManagerGlobal`).
     */
    private fun sheetShot() {
        repeat(10) {
            Thread.sleep(100)
            compose.waitForIdle()
        }
        val global = Class.forName("android.view.WindowManagerGlobal")
        val instance = global.getMethod("getInstance").invoke(null)
        val field = global.getDeclaredField("mViews").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val views = (field.get(instance) as List<android.view.View>).toList()
        val decor = compose.activity.window.decorView
        val bmp = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread {
            val canvas = Canvas(bmp)
            for (v in views) {
                val at = IntArray(2).also { v.getLocationOnScreen(it) }
                canvas.save()
                canvas.translate(at[0].toFloat(), at[1].toFloat())
                v.draw(canvas)
                canvas.restore()
            }
        }
        val dir = File("build/capturas").apply { mkdirs() }
        File(dir, "android-dispositivos-hoja.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun inicioDeSesion() {
        compose.setContent {
            OmniTheme {
                dev.nimex.omniplayer.ui.login.LoginScreen(
                    initialServer = null, initialEmail = "lucia@example.com", sessionExpired = false,
                    onSwitchAccount = {}, onLogin = { _, _, _ -> Result.failure(IOException()) },
                )
            }
        }
        waitFor("Entrar")
        shot("login")
    }

    private fun listaDe(owner: PlaylistOwner?): FakeLibraryApi = FakeLibraryApi().apply {
        playlistDetail = PlaylistDetail(
            "pl1", "Para correr", 3, 540_000, listOf("t1"), 1, 1,
            entries = listOf("t1", "t2", "t3").mapIndexed { i, id -> PlaylistEntry(i + 1L, dev.nimex.omniplayer.ui.trackOf(id), 1) },
            owner = owner,
        )
    }

    private fun abrirLista(api: FakeLibraryApi, connectivity: dev.nimex.omniplayer.playback.Connectivity = net, onBack: () -> Unit = {}) {
        compose.setContent {
            OmniTheme {
                androidx.compose.runtime.CompositionLocalProvider(LocalDeps provides deps(api, connectivity)) {
                    dev.nimex.omniplayer.ui.playlist.PlaylistScreen("pl1", onBack, {}, {}, {})
                }
            }
        }
    }

    private fun artistaDeFuera(api: FakeLibraryApi, admin: Boolean = false) {
        compose.setContent {
            OmniTheme {
                androidx.compose.runtime.CompositionLocalProvider(LocalDeps provides deps(api, admin = admin)) {
                    dev.nimex.omniplayer.ui.discover.ExternalArtistScreen(42, {})
                }
            }
        }
    }

    @Test
    fun artistaDeFueraParaUnUsuario() {
        val api = FakeLibraryApi().apply {
            externalArtist = dev.nimex.omniplayer.api.ExternalArtist(42, "Artista externo", 12_345)
            externalTracks = listOf(
                ExternalTrack(7, "Canción externa", "Artista externo", "Disco externo", 180_000),
                ExternalTrack(8, "Canción mía", "Artista externo", "Otro disco", 200_000, "t9"),
            )
        }
        artistaDeFuera(api)
        waitFor("Artista externo")
        compose.onNodeWithText("No está en tu biblioteca").assertExists()
        compose.onNodeWithText("12.345 fans en Deezer").assertExists()
        compose.onNodeWithText("Escucha 30 segundos de cada canción.").assertExists()
        compose.onNodeWithText("Datos y fragmentos de Deezer.").assertExists()
        compose.onAllNodesWithText("En tu biblioteca").assertCountEquals(1)
        compose.onNodeWithContentDescription("Escuchar fragmento de Canción externa").assertExists()
        compose.onNodeWithContentDescription("Reproducir Canción mía").assertExists()
    }

    @Test
    fun artistaDeFueraParaUnAdministradorYElPlayDescarga() {
        val api = FakeLibraryApi()
        artistaDeFuera(api, admin = true)
        waitFor("Artista externo")
        compose.onNodeWithText("Dale al play y la canción se descarga a tu biblioteca y empieza a sonar.").assertExists()
        compose.onNodeWithContentDescription("Reproducir Canción externa").performClick()
        compose.waitUntil(5_000) { "startDownload:7" in api.calls }
    }

    @Test
    fun elPlayDeUnaQueYaTienesPoneLaTuya() {
        val api = FakeLibraryApi().apply {
            externalTracks = listOf(ExternalTrack(8, "Canción mía", "Artista externo", "Otro disco", 200_000, "t9"))
        }
        artistaDeFuera(api)
        waitFor("Canción mía")
        compose.onNodeWithContentDescription("Reproducir Canción mía").performClick()
        compose.waitUntil(5_000) { "track:t9" in api.calls }
    }

    @Test
    fun artistaDeFueraSinCanciones() {
        artistaDeFuera(FakeLibraryApi().apply { externalTracks = emptyList() })
        waitFor("Deezer no tiene canciones de este artista.")
        compose.onNodeWithText("Datos y fragmentos de Deezer.").assertExists()
    }

    @Test
    fun masEscuchadoEnseñaLasEscuchasBajoCadaArtista() {
        compose.setContent {
            OmniTheme {
                androidx.compose.runtime.CompositionLocalProvider(LocalDeps provides deps(FakeLibraryApi().apply {
                    topArtistList = listOf(
                        dev.nimex.omniplayer.api.TopArtist("ar1", "Marea Alta", "t1", 1),
                        dev.nimex.omniplayer.api.TopArtist("ar2", "Los Faros", "t5", 3),
                    )
                    topTrackList = listOf(dev.nimex.omniplayer.ui.trackOf("t1"))
                })) {
                    dev.nimex.omniplayer.ui.top.TopScreen({}, {}, {})
                }
            }
        }
        waitFor("Tus artistas más escuchados")
        compose.onNodeWithText("Últimos 30 días").assertExists()
        compose.onNodeWithText("Siempre").assertExists()
        compose.onNodeWithText("1 escucha").assertExists()
        compose.onNodeWithText("3 escuchas").assertExists()
        waitFor("Canción t1")
    }

    @Test
    fun listaMiaTieneAsasYMenuDeCabecera() {
        abrirLista(listaDe(null))
        waitFor("Canción t1")
        compose.onNodeWithTag("asa-1", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("asa-3", useUnmergedTree = true).assertExists()
        compose.onNodeWithContentDescription("Más opciones de la lista").performClick()
        compose.onNodeWithText("Cambiar nombre").assertExists()
        compose.onNodeWithText("Borrar lista").assertExists()
    }

    @Test
    fun listaMiaOfreceSubirBajarYQuitarEnCadaFila() {
        val api = listaDe(null)
        abrirLista(api)
        waitFor("Canción t1")
        compose.onNodeWithContentDescription("Más opciones de Canción t1").performClick()
        compose.onNodeWithText("Subir").assertIsNotEnabled()
        compose.onNodeWithText("Bajar").performClick()
        compose.waitUntil(5_000) { api.calls.any { it.startsWith("reorderPlaylist:") } }
        assertEquals("reorderPlaylist:pl1:2,1,3", api.calls.last { it.startsWith("reorderPlaylist:") })
        compose.onNodeWithContentDescription("Más opciones de Canción t3").performClick()
        compose.onNodeWithText("Bajar").assertIsNotEnabled()
        compose.onNodeWithText("Quitar de esta lista").performClick()
        compose.waitUntil(5_000) { api.calls.any { it.startsWith("removeFromPlaylist:") } }
        assertEquals("removeFromPlaylist:pl1:3", api.calls.last { it.startsWith("removeFromPlaylist:") })
    }

    @Test
    fun listaAjenaNoTieneAsas() {
        abrirLista(listaDe(PlaylistOwner("u2", "Ana")))
        waitFor("Canción t1")
        compose.onAllNodes(hasTestTag("asa-1"), useUnmergedTree = true).assertCountEquals(0)
        compose.onAllNodes(hasContentDescription("Más opciones de la lista")).assertCountEquals(0)
    }

    @Test
    fun sinRedNoTieneAsas() {
        val api = listaDe(null)
        abrirLista(api, FakeConnectivity(false))
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Sin conexión", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(hasTestTag("asa-1"), useUnmergedTree = true).assertCountEquals(0)
        compose.onAllNodes(hasContentDescription("Más opciones de la lista")).assertCountEquals(0)
    }

    @Test
    fun siCaeLaRedDespuesDeCargarSeQuitanAsasYOpcionesDeEdicion() {
        val conexion = FakeConnectivity(true)
        abrirLista(listaDe(null), conexion)
        waitFor("Canción t1")
        compose.onNodeWithTag("asa-1", useUnmergedTree = true).assertExists()
        compose.onNodeWithContentDescription("Más opciones de la lista").assertExists()
        conexion.online.value = false
        compose.waitForIdle()
        compose.onAllNodes(hasTestTag("asa-1"), useUnmergedTree = true).assertCountEquals(0)
        compose.onAllNodes(hasContentDescription("Más opciones de la lista")).assertCountEquals(0)
        compose.onAllNodes(hasText("Cambiar nombre")).assertCountEquals(0)
        compose.onAllNodes(hasText("Quitar de esta lista")).assertCountEquals(0)
    }

    @Test
    fun siCaeLaRedDespuesDeCargarUnAlbumNoOfreceAnadirAUnaLista() {
        val conexion = FakeConnectivity(true)
        compose.setContent {
            OmniTheme {
                androidx.compose.runtime.CompositionLocalProvider(LocalDeps provides deps(FakeLibraryApi(), conexion)) {
                    dev.nimex.omniplayer.ui.album.AlbumScreen("al1", {}, {})
                }
            }
        }
        waitFor("Canción t1")
        compose.onNodeWithContentDescription("Más opciones del álbum").assertExists()
        conexion.online.value = false
        compose.waitForIdle()
        compose.onAllNodes(hasContentDescription("Más opciones del álbum")).assertCountEquals(0)
    }

    @Test
    fun borrarListaPideConfirmacionYVuelveAtras() {
        val api = listaDe(null)
        var atras = 0
        abrirLista(api, onBack = { atras++ })
        waitFor("Canción t1")
        compose.onNodeWithContentDescription("Más opciones de la lista").performClick()
        compose.onNodeWithText("Borrar lista").performClick()
        compose.onNodeWithText("Se borrará «Para correr». Las canciones siguen en tu biblioteca.").assertExists()
        assertEquals(emptyList<String>(), api.calls.filter { it.startsWith("deletePlaylist") })
        compose.onNodeWithText("Borrar").performClick()
        compose.waitUntil(5_000) { atras == 1 }
        assertEquals(listOf("deletePlaylist:pl1"), api.calls.filter { it.startsWith("deletePlaylist") })
    }

    @Test
    fun albumTieneAnadirAUnaListaEIrAlArtista() {
        val api = FakeLibraryApi()
        compose.setContent {
            OmniTheme {
                androidx.compose.runtime.CompositionLocalProvider(LocalDeps provides deps(api)) {
                    dev.nimex.omniplayer.ui.album.AlbumScreen("al1", {}, {})
                }
            }
        }
        waitFor("Canción t1")
        compose.onNodeWithContentDescription("Más opciones del álbum").performClick()
        compose.onNodeWithText("Ir al artista").assertExists()
        compose.onNodeWithText("Añadir a una lista").performClick()
        waitFor("Nueva lista")
    }
}
