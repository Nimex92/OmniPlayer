package dev.nimex.omniplayer.session

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import dev.nimex.omniplayer.api.OmniApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.UUID

/** Cifrado de pega: invierte los bytes (Robolectric no tiene AndroidKeyStore). */
class FakeCipher : TokenCipher {
    override fun encrypt(plain: String) = plain.toByteArray().reversedArray()
    override fun decrypt(data: ByteArray) = String(data.reversedArray())
}

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SessionRepositoryTest {
    private lateinit var server: MockWebServer
    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var file: File
    private val job = Job()
    private var logoutCalls = 0
    private lateinit var repo: SessionRepository

    private val sessionJson =
        """{"token":"tok-123","user":{"id":"u1","email":"ana@x.org","name":"Ana","role":"user"}}"""

    @Before fun setUp() {
        server = MockWebServer().also { it.start() }
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        file = File(ctx.cacheDir, "s-${UUID.randomUUID()}.preferences_pb")
        dataStore = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file }
        repo = newRepo()
    }

    @After fun tearDown() {
        server.shutdown()
        job.cancel()
    }

    private fun newRepo(cipher: TokenCipher = FakeCipher(), onLogout: suspend () -> Unit = { logoutCalls++ }): SessionRepository = SessionRepository(
        SessionStore(dataStore, cipher),
        { url -> OmniApi(url, OkHttpClient(), { repo.token() }, Dispatchers.IO) },
        onLogout,
        CoroutineScope(UnconfinedTestDispatcher()),
        allowInsecureLocal = true,
    )

    private fun enqueue(body: String, code: Int = 200) {
        server.enqueue(MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body))
    }

    private val serverUrl get() = server.url("/").toString().trimEnd('/')

    @Test fun loginCorrectoGuardaTokenYUsuario() = runTest {
        enqueue(sessionJson)
        val r = repo.login(serverUrl, "ana@x.org", "secreta-9")
        assertTrue(r.isSuccess)
        assertEquals("tok-123", repo.token())
        assertEquals(SessionState.LoggedIn(r.getOrThrow()), repo.state.value)
        // una app nueva recupera la sesión del disco
        val again = newRepo()
        again.restore()
        assertEquals("tok-123", again.token())
        assertEquals("Ana", (again.state.value as SessionState.LoggedIn).user.name)
    }

    @Test fun updateUserCambiaNombreYVersionEnElEstadoYLoGuardadoSinTocarElToken() = runTest {
        enqueue(sessionJson)
        val user = repo.login(serverUrl, "ana@x.org", "secreta-9").getOrThrow()
        repo.updateUser(user.copy(name = "Ana María", avatarVersion = 12))
        val st = (repo.state.value as SessionState.LoggedIn).user
        assertEquals("Ana María", st.name)
        assertEquals(12L, st.avatarVersion)
        assertEquals("tok-123", repo.token())
        val again = newRepo()
        again.restore()
        val back = (again.state.value as SessionState.LoggedIn).user
        assertEquals("Ana María", back.name)
        assertEquals(12L, back.avatarVersion)
        assertEquals("tok-123", again.token())
    }

    @Test fun loLoGuardadoNoContieneLaContrasena() = runTest {
        enqueue(sessionJson)
        repo.login(serverUrl, "ana@x.org", "secreta-9")
        val prefs = dataStore.data.first().asMap()
        assertTrue(prefs.isNotEmpty())
        prefs.forEach { (k, v) ->
            assertFalse("${k.name} contiene la contraseña", v.toString().contains("secreta-9"))
        }
        // y el token no está en claro
        assertFalse(prefs.values.any { it.toString().contains("tok-123") })
        assertFalse(String(file.readBytes(), Charsets.ISO_8859_1).contains("secreta-9"))
    }

    @Test fun credencialesIncorrectasDanMensajeEnEspanol() = runTest {
        enqueue("""{"error":"Credenciales no válidas"}""", 401)
        val r = repo.login(serverUrl, "ana@x.org", "mala")
        assertEquals("Correo o contraseña incorrectos.", r.exceptionOrNull()?.message)
        assertEquals(SessionState.LoggedOut, repo.state.value)
        assertNull(repo.token())
    }

    @Test fun demasiadosIntentos() = runTest {
        enqueue("""{"error":"x"}""", 429)
        assertEquals("Demasiados intentos. Espera un poco.", repo.login(serverUrl, "a@x.org", "p").exceptionOrNull()?.message)
    }

    @Test fun sinConexion() = runTest {
        val url = serverUrl
        server.shutdown()
        assertEquals("No se puede conectar con el servidor.", repo.login(url, "a@x.org", "p").exceptionOrNull()?.message)
    }

    @Test fun unauthorizedPasaAExpiredSinBorrarNada() = runTest {
        enqueue(sessionJson)
        repo.login(serverUrl, "ana@x.org", "p")
        repo.onUnauthorized()
        assertEquals(SessionState.Expired("ana@x.org"), repo.state.value)
        assertEquals(0, logoutCalls)
        assertNull(repo.token())
        // la limpieza del token es asíncrona: se espera a que llegue al disco
        withContext(Dispatchers.IO) { withTimeout(5000) { while (dataStore.data.first().asMap().keys.any { it.name == "token" }) delay(10) } }
        // el correo sigue guardado para prellenar
        val again = newRepo()
        again.restore()
        assertEquals(SessionState.Expired("ana@x.org"), again.state.value)
    }

    @Test fun unauthorizedDuranteLoginFallidoNoCambiaElEstado() = runTest {
        repo.onUnauthorized()
        assertEquals(SessionState.LoggedOut, repo.state.value)
    }

    @Test fun logoutLlamaAlServidorYALimpieza() = runTest {
        enqueue(sessionJson)
        repo.login(serverUrl, "ana@x.org", "p")
        enqueue("{}")
        repo.logout()
        assertEquals(SessionState.LoggedOut, repo.state.value)
        assertEquals(1, logoutCalls)
        assertNull(repo.token())
        val last = generateSequence { server.takeRequest(1, java.util.concurrent.TimeUnit.SECONDS) }.toList().last()
        assertEquals("/api/v1/auth/logout", last.path)
        assertEquals("Bearer tok-123", last.getHeader("Authorization"))
        val again = newRepo()
        again.restore()
        assertEquals(SessionState.LoggedOut, again.state.value)
    }

    @Test fun logoutSinRedIgualmenteCierraEnLocal() = runTest {
        enqueue(sessionJson)
        repo.login(serverUrl, "ana@x.org", "p")
        server.shutdown()
        repo.logout()
        assertEquals(SessionState.LoggedOut, repo.state.value)
        assertEquals(1, logoutCalls)
    }

    @Test fun servidorHttpSeRechazaSinLlamarALaRed() = runTest {
        val r = repo.login("http://musica.example.com", "a@x.org", "p")
        assertEquals("El servidor tiene que empezar por https://.", r.exceptionOrNull()?.message)
        assertEquals(0, server.requestCount)
    }

    @Test fun enProduccionHttpLocalTambienSeRechaza() = runTest {
        val prod = SessionRepository(
            SessionStore(dataStore, FakeCipher()), { error("no debe llamarse") }, {},
            CoroutineScope(UnconfinedTestDispatcher()), allowInsecureLocal = false,
        )
        assertTrue(prod.login("http://127.0.0.1:8080", "a@x.org", "p").isFailure)
    }

    private fun sessionFor(id: String, email: String) =
        """{"token":"tok-$id","user":{"id":"$id","email":"$email","name":"N$id","role":"user"}}"""

    private suspend fun waitTokenGone() = withContext(Dispatchers.IO) {
        withTimeout(5000) { while (dataStore.data.first().asMap().keys.any { it.name == "token" }) delay(10) }
    }

    @Test fun cambiarDeCuentaTrasExpirarBorraLoDeLaAnterior() = runTest {
        enqueue(sessionFor("a", "a@x.org"))
        repo.login(serverUrl, "a@x.org", "p")
        repo.onUnauthorized()
        waitTokenGone()
        enqueue(sessionFor("b", "b@x.org"))
        assertTrue(repo.login(serverUrl, "b@x.org", "p").isSuccess)
        assertEquals(1, logoutCalls)
        assertEquals("b", (repo.state.value as SessionState.LoggedIn).user.id)
    }

    @Test fun volverAEntrarComoLaMismaCuentaNoBorraNada() = runTest {
        enqueue(sessionFor("a", "a@x.org"))
        repo.login(serverUrl, "a@x.org", "p")
        repo.onUnauthorized()
        waitTokenGone()
        enqueue(sessionFor("a", "a@x.org"))
        assertTrue(repo.login(serverUrl, "a@x.org", "p").isSuccess)
        assertEquals(0, logoutCalls)
    }

    @Test fun logoutDondeOnLogoutFallaDejaLaSesionCerradaYElBorradoPendiente() = runTest {
        var fail = true
        var calls = 0
        val r = newRepo(onLogout = { calls++; if (fail) throw IllegalStateException("boom") })
        enqueue(sessionJson)
        r.login(serverUrl, "ana@x.org", "p")
        enqueue("{}")
        r.logout() // no propaga la excepción: se anota en el log
        assertEquals(SessionState.LoggedOut, r.state.value)
        assertNull(r.token())
        val prefs = dataStore.data.first().asMap().keys.map { it.name }
        assertFalse("token" in prefs)
        assertTrue("wipePending" in prefs)
        // tras reiniciar, restore() reintenta el borrado y quita la marca
        fail = false
        val again = newRepo(onLogout = { calls++ })
        again.restore()
        assertEquals(2, calls)
        assertEquals(SessionState.LoggedOut, again.state.value)
        assertFalse("wipePending" in dataStore.data.first().asMap().keys.map { it.name })
    }

    @Test fun conElBorradoFallandoOtraCuentaNoPuedeEntrar() = runTest {
        val r = newRepo(onLogout = { throw IllegalStateException("boom") })
        enqueue(sessionFor("a", "a@x.org"))
        r.login(serverUrl, "a@x.org", "p")
        enqueue("{}")
        r.logout()
        enqueue(sessionFor("b", "b@x.org"))
        val res = r.login(serverUrl, "b@x.org", "p")
        assertEquals("No se ha podido guardar la sesión en el móvil.", res.exceptionOrNull()?.message)
        assertEquals(SessionState.LoggedOut, r.state.value)
        assertNull(r.token())
        val prefs = dataStore.data.first().asMap().keys.map { it.name }
        assertFalse("userEmail" in prefs)
        assertTrue("wipePending" in prefs)
    }

    @Test fun cambioDeCuentaAbortaSiFallaElBorrado() = runTest {
        val r = newRepo(onLogout = { throw IllegalStateException("boom") })
        enqueue(sessionFor("a", "a@x.org"))
        r.login(serverUrl, "a@x.org", "p")
        r.onUnauthorized()
        waitTokenGone()
        enqueue(sessionFor("b", "b@x.org"))
        assertTrue(r.login(serverUrl, "b@x.org", "p").isFailure)
        assertNull(r.token())
        assertTrue(r.state.value is SessionState.Expired)
    }

    @Test fun elFalloDeDescifradoAlRestaurarDaExpired() = runTest {
        enqueue(sessionJson)
        repo.login(serverUrl, "ana@x.org", "p")
        val broken = object : TokenCipher {
            override fun encrypt(plain: String) = ByteArray(0)
            override fun decrypt(data: ByteArray): String = throw java.security.GeneralSecurityException("clave perdida")
        }
        val again = newRepo(cipher = broken)
        again.restore()
        assertEquals(SessionState.Expired("ana@x.org"), again.state.value)
        assertNull(again.token())
    }

    @Test fun unFalloAlGuardarDaMensajeDeAlmacenamiento() = runTest {
        val failing = object : TokenCipher {
            override fun encrypt(plain: String): ByteArray = throw java.security.GeneralSecurityException("keystore")
            override fun decrypt(data: ByteArray) = ""
        }
        val r = newRepo(cipher = failing)
        enqueue(sessionJson)
        assertEquals("No se ha podido guardar la sesión en el móvil.", r.login(serverUrl, "ana@x.org", "p").exceptionOrNull()?.message)
        assertEquals(SessionState.LoggedOut, r.state.value)
        assertNull(r.token())
    }

    @Test fun un401ConUnTokenViejoNoCaducaLaSesionNueva() = runTest {
        enqueue(sessionJson)
        repo.login(serverUrl, "ana@x.org", "p")
        repo.onUnauthorized("token-viejo")
        assertTrue(repo.state.value is SessionState.LoggedIn)
        repo.onUnauthorized("tok-123")
        assertTrue(repo.state.value is SessionState.Expired)
    }

    // --- nada se escribe mientras se borra lo de una cuenta ---

    private fun queue(id: String) = dev.nimex.omniplayer.api.PlaybackState(
        trackIds = listOf(id), tracks = null, order = listOf(0), index = 0, positionMs = 0, shuffle = false, repeat = "off",
    )

    /** Repositorio cuyo borrado intenta guardar la cola a mitad (como un guardado de cada 15 s que cae justo ahí). */
    private fun repoQueGuardaDuranteElBorrado(): Pair<SessionRepository, dev.nimex.omniplayer.data.OmniDatabase> {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(ctx, dev.nimex.omniplayer.data.OmniDatabase::class.java)
            .allowMainThreadQueries().build()
        lateinit var r: SessionRepository
        val sync = dev.nimex.omniplayer.playback.PlaybackSync(
            OmniApi(server.url("/"), OkHttpClient(), { null }),
            db.playback(),
            dev.nimex.omniplayer.playback.FakeConnectivity(false),
            { 1L },
            active = { r.canWriteLocal() },
        )
        r = newRepo(onLogout = {
            logoutCalls++
            sync.reset()
            db.playback().save(dev.nimex.omniplayer.data.PlaybackSnapshotEntity(json = "{}", savedAt = 0, serverUpdatedAt = null))
            db.clearAllTables()
            sync.save(queue("vieja"))
        })
        repo = r
        return r to db
    }

    @Test fun guardarDuranteElCierreDeSesionNoEscribeNada() = runTest {
        val (r, db) = repoQueGuardaDuranteElBorrado()
        enqueue(sessionJson)
        r.login(serverUrl, "ana@x.org", "p")
        assertTrue(r.canWriteLocal())
        enqueue("", 204)
        r.logout()
        assertEquals(1, logoutCalls)
        assertNull(db.playback().load())
        assertFalse(r.canWriteLocal())
        db.close()
    }

    @Test fun guardarDuranteElCambioDeCuentaNoEscribeNadaYLuegoSi() = runTest {
        val (r, db) = repoQueGuardaDuranteElBorrado()
        enqueue(sessionFor("a", "a@x.org"))
        r.login(serverUrl, "a@x.org", "p")
        r.onUnauthorized()
        waitTokenGone()
        assertTrue(r.canWriteLocal()) // caducada: sus datos siguen siendo suyos
        enqueue(sessionFor("b", "b@x.org"))
        assertTrue(r.login(serverUrl, "b@x.org", "p").isSuccess)
        assertEquals(1, logoutCalls)
        assertNull(db.playback().load())
        assertTrue(r.canWriteLocal())
        db.close()
    }

    // --- restore() de uno en uno ---

    @Test fun dosRestoreALaVezConBorradoPendienteSoloBorranUnaVez() = runBlocking {
        // Un cierre de sesión anterior dejó el borrado a medias.
        SessionStore(dataStore, FakeCipher()).save(serverUrl, "tok", dev.nimex.omniplayer.api.User("u1", "a@x.org", "A", "user"))
        SessionStore(dataStore, FakeCipher()).markWipePending()
        val entered = kotlinx.coroutines.CompletableDeferred<Unit>()
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val calls = java.util.concurrent.atomic.AtomicInteger()
        val r = newRepo(onLogout = {
            calls.incrementAndGet()
            entered.complete(Unit)
            gate.await()
        })
        val first = launch(Dispatchers.IO) { r.restore() }
        withTimeout(5000) { entered.await() }
        val second = launch(Dispatchers.IO) { r.restore() }
        delay(300)
        assertEquals("el borrado se lanza una sola vez", 1, calls.get())
        assertTrue("sigue borrando mientras no termine", r.isWiping())
        assertFalse(r.ready.value)
        gate.complete(Unit)
        withTimeout(5000) { first.join(); second.join() }
        assertEquals(1, calls.get())
        assertFalse(r.isWiping())
        assertTrue(r.ready.value)
        assertEquals(SessionState.LoggedOut, r.state.value)
    }

    // --- almacén dañado ---

    @Test fun unAlmacenDanadoSeTrataComoSinSesionYDejaVolverAEntrar() = runBlocking {
        val broken = File(file.parentFile, "roto-${UUID.randomUUID()}.preferences_pb").apply { writeBytes(byteArrayOf(1, 2, 3, 4, 5, 6, 7)) }
        val store = PreferenceDataStoreFactory.create(
            corruptionHandler = SessionStore.corruptionHandler(),
            scope = CoroutineScope(Dispatchers.IO + job),
        ) { broken }
        val r = SessionRepository(
            SessionStore(store, FakeCipher()),
            { url -> OmniApi(url, OkHttpClient(), { null }, Dispatchers.IO) },
            { logoutCalls++ },
            CoroutineScope(UnconfinedTestDispatcher()),
            allowInsecureLocal = true,
        )
        r.restore()
        assertTrue(r.ready.value)
        assertEquals(SessionState.LoggedOut, r.state.value)
        enqueue(sessionJson)
        assertTrue("se puede volver a entrar", r.login(serverUrl, "ana@x.org", "p").isSuccess)
        assertEquals(0, logoutCalls)
    }

    @Test fun unErrorAlLeerLaSesionNoTumbaLaApp() = runBlocking {
        val failing = object : DataStore<Preferences> {
            override val data = kotlinx.coroutines.flow.flow<Preferences> { throw java.io.IOException("disco roto") }
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                throw java.io.IOException("disco roto")
        }
        val r = SessionRepository(
            SessionStore(failing, FakeCipher()),
            { url -> OmniApi(url, OkHttpClient(), { null }, Dispatchers.IO) },
            { logoutCalls++ },
            CoroutineScope(UnconfinedTestDispatcher()),
            allowInsecureLocal = true,
        )
        r.restore()
        assertTrue(r.ready.value)
        assertEquals(SessionState.LoggedOut, r.state.value)
    }
}
