package dev.nimex.omniplayer.playback

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import dev.nimex.omniplayer.api.OmniApi
import dev.nimex.omniplayer.data.FileDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import java.io.File

/** De dónde suena cada canción: siempre el archivo descargado si lo hay; si no, el servidor. */
class TrackSource(
    private val fileDao: FileDao,
    private val api: OmniApi,
    private val filesDir: File,
) {
    suspend fun uriFor(trackId: String): Uri {
        localFile(trackId)?.let { return Uri.fromFile(it) }
        return Uri.parse(api.streamUrl(trackId, "auto").toString())
    }

    /** Archivo `done` que existe de verdad y está dentro de `filesDir` (la ruta puede ser absoluta o relativa). */
    private suspend fun localFile(trackId: String): File? {
        val entity = fileDao.byTrack(trackId) ?: return null
        val path = entity.path
        if (entity.state != "done" || path == null) return null
        return withContext(Dispatchers.IO) {
            val raw = File(path)
            val file = (if (raw.isAbsolute) raw else File(filesDir, path)).canonicalFile
            val root = filesDir.canonicalFile
            file.takeIf { it.isFile && it.path.startsWith(root.path + File.separator) }
        }
    }
}

/**
 * Fuente de datos de ExoPlayer: `file://` para lo descargado y OkHttp para el servidor. El Bearer solo se
 * añade a las peticiones a nuestro servidor (portadas y audio), nunca a otros dominios.
 */
@OptIn(UnstableApi::class)
fun omniDataSourceFactory(
    context: Context,
    http: OkHttpClient,
    server: () -> HttpUrl?,
    token: () -> String?,
): DataSource.Factory {
    val client = bearerClient(http, server, token)
    return DefaultDataSource.Factory(context, OkHttpDataSource.Factory(client))
}

/**
 * Cliente que añade el Bearer solo a las peticiones a nuestro servidor (audio y portadas), nunca a otros dominios.
 * Delante de los demás interceptores, para que el aviso de 401 de `AppGraph` vea el token con el que se pidió.
 */
fun bearerClient(http: OkHttpClient, server: () -> HttpUrl?, token: () -> String?): OkHttpClient {
    val builder = http.newBuilder()
    builder.interceptors().add(0) { chain ->
        val req = chain.request()
        val base = server()
        val t = token()
        if (base != null && t != null && req.url.host == base.host && req.url.port == base.port &&
            req.url.scheme == base.scheme
        ) {
            chain.proceed(req.newBuilder().header("Authorization", "Bearer $t").build())
        } else {
            chain.proceed(req)
        }
    }
    return builder.build()
}
