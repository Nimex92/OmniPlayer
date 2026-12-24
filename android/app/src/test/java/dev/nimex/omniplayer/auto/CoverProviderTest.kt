package dev.nimex.omniplayer.auto

import android.content.pm.ProviderInfo
import android.net.Uri
import android.os.ParcelFileDescriptor
import dev.nimex.omniplayer.api.OmniApi
import dev.nimex.omniplayer.playback.bearerClient
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.assertTrue
import java.util.concurrent.TimeUnit
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.FileNotFoundException

@RunWith(RobolectricTestRunner::class)
class CoverProviderTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: MockWebServer
    private lateinit var provider: CoverProvider
    private lateinit var dir: File
    private lateinit var cache: CoverCache
    private var loggedIn = true
    private val image = byteArrayOf(1, 2, 3, 4, 5)

    @Before fun setUp() {
        server = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    if (request.requestUrl!!.encodedPath == "/api/v1/tracks/t1/cover") {
                        MockResponse().setHeader("Content-Type", "image/jpeg").setBody(Buffer().write(image))
                    } else {
                        MockResponse().setResponseCode(404)
                    }
            }
            start()
        }
        val api = OmniApi(server.url("/"), OkHttpClient(), { "tok" })
        dir = tmp.newFolder("car-covers")
        cache = CoverCache(
            dir = dir,
            client = bearerClient(OkHttpClient(), { server.url("/") }, { "tok" }),
            coverUrl = { api.coverUrl(it) },
            canRead = { loggedIn },
        )
        CoverProvider.testCovers = cache
        provider = Robolectric.buildContentProvider(CoverProvider::class.java)
            .create(ProviderInfo().apply { authority = CoverProvider.AUTHORITY })
            .get()
    }

    @After fun tearDown() {
        CoverProvider.testCovers = null
        server.shutdown()
    }

    private fun read(uri: Uri): ByteArray =
        ParcelFileDescriptor.AutoCloseInputStream(provider.openFile(uri, "r")).use { it.readBytes() }

    private fun notFound(uri: Uri, mode: String = "r") {
        try {
            provider.openFile(uri, mode)?.close()
            fail("Se esperaba FileNotFoundException para $uri")
        } catch (_: FileNotFoundException) {
        }
    }

    @Test fun sirveLaPortadaDelServidorConElBearerYLuegoDesdeLaCache() {
        val uri = CoverProvider.uriFor("t1")!!
        assertEquals("content://dev.nimex.omniplayer.covers/t1", uri.toString())
        assertArrayEquals(image, read(uri))
        val req = server.takeRequest()
        assertEquals("/api/v1/tracks/t1/cover", req.requestUrl!!.encodedPath)
        assertEquals("Bearer tok", req.getHeader("Authorization"))
        // La segunda vez, sin red.
        server.shutdown()
        assertArrayEquals(image, read(uri))
        assertEquals(1, server.requestCount)
    }

    @Test fun losIdsRarosSeRechazan() {
        val base = "content://${CoverProvider.AUTHORITY}"
        listOf(
            "$base/",
            "$base/a/b",
            "$base/..",
            "$base/t1%2F..%2Fx",
            "$base/t1?x=1",
            "content://otra.autoridad/t1",
            "file:///etc/passwd",
        ).forEach { notFound(Uri.parse(it)) }
        notFound(CoverProvider.uriFor("t1")!!, mode = "w")
        notFound(CoverProvider.uriFor("t1")!!, mode = "rw")
        assertNull(CoverProvider.uriFor("../t1"))
        assertEquals(0, server.requestCount)
    }

    @Test fun sinSesionNoHayPortadas() {
        assertArrayEquals(image, read(CoverProvider.uriFor("t1")!!))
        loggedIn = false
        notFound(CoverProvider.uriFor("t1")!!)
        notFound(CoverProvider.uriFor("t2")!!)
        assertEquals(1, server.requestCount)
    }

    @Test fun alCerrarSesionSeBorranLasPortadas() {
        read(CoverProvider.uriFor("t1")!!)
        assertEquals(listOf("t1"), dir.list()!!.toList())
        cache.clear()
        assertEquals(emptyList<String>(), dir.list()!!.toList())
    }

    @Test fun unaPortadaQueNoExisteNoSeGuarda() {
        notFound(CoverProvider.uriFor("t2")!!)
        assertFalse(File(dir, "t2").exists())
    }

    @Test fun dosPortadasALaVezNoSeEsperan() {
        val firstAsked = java.util.concurrent.CountDownLatch(1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.requestUrl!!.encodedPath) {
                // La primera llega muy despacio (5 bytes, uno cada 400 ms).
                "/api/v1/tracks/lenta/cover" -> {
                    firstAsked.countDown()
                    MockResponse().setBody(Buffer().write(image)).throttleBody(1, 400, TimeUnit.MILLISECONDS)
                }
                "/api/v1/tracks/rapida/cover" -> MockResponse().setBody(Buffer().write(image))
                else -> MockResponse().setResponseCode(404)
            }
        }
        var slowDone = 0L
        val slow = Thread {
            cache.fetch("lenta")
            slowDone = System.nanoTime()
        }.apply { start() }
        assertTrue(firstAsked.await(5, TimeUnit.SECONDS))
        Thread.sleep(300) // la lenta ya está copiando el cuerpo
        cache.fetch("rapida")
        val fastDone = System.nanoTime()
        slow.join(10_000)
        assertTrue("La rápida ha esperado a la lenta", fastDone < slowDone)
        assertEquals(setOf("lenta", "rapida"), dir.list()!!.toSet())
    }

    @Test fun unaDescargaFallidaNoDejaTemporales() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = MockResponse()
                .setBody(Buffer().write(ByteArray(64 * 1024)))
                .setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY)
        }
        try {
            cache.fetch("t1")
            fail("Se esperaba un error")
        } catch (_: java.io.IOException) {
        }
        notFound(CoverProvider.uriFor("t2")!!)
        assertEquals(emptyList<String>(), dir.list()!!.toList())
    }

    @Test fun laCacheTieneUnTope() {
        val small = CoverCache(dir, bearerClient(OkHttpClient(), { server.url("/") }, { "tok" }), {
            server.url("/api/v1/tracks/$it/cover")
        }, { true }, maxBytes = 8)
        File(dir, "vieja").apply { writeBytes(ByteArray(6)); setLastModified(1000) }
        small.fetch("t1")
        assertEquals(listOf("t1"), dir.list()!!.toList())
    }
}
