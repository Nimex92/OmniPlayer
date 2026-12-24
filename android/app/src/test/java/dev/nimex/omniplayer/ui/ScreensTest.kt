package dev.nimex.omniplayer.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performScrollToNode
import androidx.media3.common.Player
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.decode.BitmapFactoryDecoder
import coil3.request.allowHardware
import dev.nimex.omniplayer.api.Album
import dev.nimex.omniplayer.api.Artist
import dev.nimex.omniplayer.api.BecauseYouListen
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
import dev.nimex.omniplayer.likes.Likes
import dev.nimex.omniplayer.playback.FakeConnectivity
import dev.nimex.omniplayer.ui.theme.OmniTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.After
import org.junit.Assert.assertEquals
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

    override suspend fun mix() = byId("t7", "t1", "t9", "t5", "t3", "t8")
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
    override suspend fun savePlaylist(id: String) = Unit
    override suspend fun unsavePlaylist(id: String) = Unit
    override suspend fun myProfile(): MyProfile = MyProfile("u1", "Lucía Prieto", "lucia@example.com", null, 1, 42)
    override suspend fun userProfile(id: String): UserProfile = UserProfile(id, "Ana", null, 0)
    override suspend fun updateName(name: String): MyProfile = MyProfile("u1", name, "ana@x.org", null, 0, 0)
    override suspend fun uploadAvatar(bytes: ByteArray, mimeType: String): MyProfile = myProfile()
    override suspend fun removeAvatar(): MyProfile = myProfile()
    override suspend fun topArtists(): List<TopArtist> =
        listOf(TopArtist("ar1", "Marea Alta", "t1", 12), TopArtist("ar3", "Clara Bruma", "t7", 7))
    override suspend fun topTracks(): List<Track> = byId("t1", "t7", "t9")
}

/** Reproductor falso: apunta la cola y la «pone a sonar». */
private class FakePlayer : PlayerControls {
    val state = MutableStateFlow(NowPlaying())
    var played: Pair<List<Track>, Int>? = null
    override val nowPlaying: StateFlow<NowPlaying> = state
    override fun positionMs() = 71_000L
    override fun playQueue(tracks: List<Track>, start: Int, shuffle: Boolean) {
        played = tracks to start
        val t = tracks[start]
        state.value = NowPlaying(t, isPlaying = true, durationMs = t.durationMs ?: 0, shuffle = shuffle,
            repeatMode = Player.REPEAT_MODE_ALL, hasNext = true, hasPrevious = false)
    }
    override fun togglePlay() { state.value = state.value.copy(isPlaying = !state.value.isPlaying) }
    override fun next() = Unit
    override fun previous() = Unit
    override fun seekTo(ms: Long) = Unit
    override fun toggleShuffle() = Unit
    override fun cycleRepeat() = Unit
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

    private fun deps(api: LibraryApi = library, connectivity: dev.nimex.omniplayer.playback.Connectivity = net) = UiDeps(
        api = api, connectivity = connectivity, offline = offline, downloads = downloads, likes = likes,
        messages = messages, player = player, coverUrl = ::coverFile,
        play = { tracks, start, shuffle, _ -> player.playQueue(tracks, start, shuffle) },
        likeToggle = { _, _ -> }, appScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
        logout = { loggedOut += Unit },
        account = MutableStateFlow(Account("u1", "Lucía Prieto", "lucia@example.com", "musica.example")),
        avatarUrl = { _, _ -> null },
        onProfileChanged = {},
    )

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

        waitFor("Tu mix")
        compose.onNodeWithText(", Lucía Prieto", substring = true).assertExists()
        waitFor("Escuchado hace poco")
        shot("inicio")

        compose.onNodeWithText("Luz de invierno").performClick()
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
        waitFor("Tu mix")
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
    fun inicioTieneElAtajoAlPerfil() {
        compose.setContent { OmniTheme { OmniShell(deps(), userName = "Lucía Prieto") } }
        waitFor("Tu mix")
        compose.onNodeWithContentDescription("Tu perfil").assertExists()
    }

    @Test
    fun perfil() {
        compose.setContent { OmniTheme { OmniShell(deps(), userName = "Lucía Prieto") } }
        waitFor("Tu mix")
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
    fun listaAjena() {
        library.tracks.forEach { coverFile(it.id) }
        compose.setContent { OmniTheme { OmniShell(deps(), userName = "Lucía Prieto") } }
        waitFor("Tu mix")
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
        waitFor("Tu mix")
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
}
