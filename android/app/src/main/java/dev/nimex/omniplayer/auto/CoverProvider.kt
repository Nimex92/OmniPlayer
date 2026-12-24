package dev.nimex.omniplayer.auto

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.annotation.VisibleForTesting
import dev.nimex.omniplayer.OmniApp
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Portadas para las listas de Android Auto, que las carga en su propio proceso (solo admite `content://`). Se piden
 * al servidor de la sesión con el Bearer ([client] es el `bearerClient`) y se guardan en [dir] (como mucho
 * [maxBytes]): así las canciones descargadas siguen con portada sin red una vez vista. Sin cuenta ([canRead]
 * falso) no se da ninguna; al cerrar sesión se borran ([clear]).
 */
class CoverCache(
    private val dir: File,
    private val client: OkHttpClient,
    private val coverUrl: (String) -> HttpUrl,
    val canRead: () -> Boolean,
    private val maxBytes: Long = 30L * 1024 * 1024,
) {
    private val lock = Any()

    /** Una portada no puede tener al coche esperando más de [FETCH_TIMEOUT_S] segundos. */
    private val fetchClient = client.newBuilder().callTimeout(FETCH_TIMEOUT_S, TimeUnit.SECONDS).build()

    /** La portada ya guardada de [trackId], o null. */
    fun cached(trackId: String): File? = synchronized(lock) {
        if (!canRead()) return null
        File(dir, trackId).takeIf { it.isFile && it.length() > 0 }
    }

    /** Pide la portada al servidor y la guarda (bloquea: nunca en el hilo principal). */
    fun fetch(trackId: String): File {
        cached(trackId)?.let { return it }
        if (!canRead()) throw FileNotFoundException("Sin sesión")
        val url = try {
            coverUrl(trackId)
        } catch (e: IOException) {
            throw FileNotFoundException("Sin servidor")
        }
        // La descarga va fuera del candado (a un temporal propio): varias portadas a la vez no se esperan entre sí y
        // cerrar sesión ([clear]) no espera a ninguna.
        dir.mkdirs()
        val tmp = File.createTempFile("descarga-", PART, dir)
        try {
            fetchClient.newCall(Request.Builder().url(url).get().build()).execute().use { response ->
                if (!response.isSuccessful) throw FileNotFoundException("Portada no disponible (${response.code})")
                val body = response.body ?: throw FileNotFoundException("Portada vacía")
                tmp.outputStream().use { out -> body.byteStream().use { it.copyTo(out) } }
            }
            synchronized(lock) {
                // Mientras se descargaba se ha podido cerrar sesión: no se guarda nada.
                if (!canRead()) throw FileNotFoundException("Sin sesión")
                val file = File(dir, trackId)
                if (!tmp.renameTo(file)) throw IOException("No se puede guardar la portada")
                trim(keep = file)
                return file
            }
        } finally {
            tmp.delete()
        }
    }

    private companion object {
        const val PART = ".part"
        const val FETCH_TIMEOUT_S = 20L
    }

    /** Borra todas las portadas guardadas (al cerrar sesión). */
    fun clear() = synchronized(lock) {
        dir.listFiles()?.forEach { it.delete() }
        Unit
    }

    /** Si se pasa de [maxBytes], borra las más antiguas. */
    private fun trim(keep: File) {
        // Las descargas a medias no cuentan (ni se borran aquí).
        val files = dir.listFiles()?.filter { it.isFile && !it.name.endsWith(PART) } ?: return
        var total = files.sumOf { it.length() }
        for (f in files.sortedBy { it.lastModified() }) {
            if (total <= maxBytes) break
            if (f == keep) continue
            total -= f.length()
            f.delete()
        }
    }
}

/**
 * `content://dev.nimex.omniplayer.covers/<trackId>`: solo lectura y no exportado; el servicio da permiso de lectura
 * al coche ([PlaybackService][dev.nimex.omniplayer.playback.PlaybackService] con `grantUriPermission`).
 */
class CoverProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    private fun covers(): CoverCache? =
        testCovers ?: (context?.applicationContext as? OmniApp)?.graph?.carCovers

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException("Solo lectura")
        val id = trackIdOf(uri) ?: throw FileNotFoundException("Portada no válida")
        val covers = covers() ?: throw FileNotFoundException("Sin portadas")
        if (!covers.canRead()) throw FileNotFoundException("Sin sesión")
        // openFile llega por un hilo del binder (nunca el principal): se puede esperar al servidor (con los tiempos
        // máximos de OkHttp). Se devuelve el archivo guardado, no una tubería: el coche recibe un fd que se puede
        // recorrer y la portada queda para la próxima vez (también sin red).
        val file = try {
            covers.fetch(id)
        } catch (e: FileNotFoundException) {
            throw e
        } catch (e: IOException) {
            Log.w(TAG, "Portada $id no disponible: ${e.message}")
            throw FileNotFoundException("Portada no disponible")
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String? = if (trackIdOf(uri) != null) "image/*" else null

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) =
        throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) =
        throw UnsupportedOperationException()

    companion object {
        const val AUTHORITY = "dev.nimex.omniplayer.covers"
        private const val TAG = "CoverProvider"
        private val SAFE_ID = Regex("[A-Za-z0-9_-]{1,128}")

        /** Raíz de todas las portadas (para dar permiso de lectura de una vez). */
        val ROOT_URI: Uri = Uri.parse("content://$AUTHORITY/")

        /** Uri de la portada de [trackId] (null si el id no es seguro para ponerlo en la ruta). */
        fun uriFor(trackId: String): Uri? =
            if (SAFE_ID.matches(trackId)) Uri.parse("content://$AUTHORITY/$trackId") else null

        /** El id de la canción de `content://<AUTHORITY>/<id>`, o null si no es exactamente eso. */
        fun trackIdOf(uri: Uri): String? {
            if (uri.scheme != "content" || uri.authority != AUTHORITY) return null
            if (uri.query != null || uri.fragment != null) return null
            val segments = uri.pathSegments
            if (segments.size != 1) return null
            return segments[0].takeIf { SAFE_ID.matches(it) }
        }

        @VisibleForTesting
        @Volatile
        var testCovers: CoverCache? = null
    }
}
