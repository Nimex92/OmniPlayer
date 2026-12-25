package dev.nimex.omniplayer.ui.components

import java.util.Locale

/** «3:07» o «1 h 12 min». */
fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    return if (h > 0) "$h h $m min" else if (m > 0) "$m min" else "${totalSec} s"
}

/** Posición en la canción: «3:07». */
fun formatClock(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    return String.format(Locale.ROOT, "%d:%02d", totalSec / 60, totalSec % 60)
}

/** «1,2 GB», «340 MB». */
fun formatBytes(bytes: Long): String {
    val es = Locale.forLanguageTag("es-ES")
    return when {
        bytes >= 1L shl 30 -> String.format(es, "%.1f GB", bytes / (1L shl 30).toDouble())
        bytes >= 1L shl 20 -> String.format(es, "%.0f MB", bytes / (1L shl 20).toDouble())
        bytes >= 1L shl 10 -> String.format(es, "%.0f KB", bytes / (1L shl 10).toDouble())
        else -> "$bytes B"
    }
}

/** Rótulo de una colección descargada: «Lista · de Ana» si es de otra persona. */
fun downloadedLabel(key: String, ownerName: String? = null) = when {
    key == "likes" || key == "mix" -> "Lista"
    key.startsWith("album:") -> "Álbum"
    key.startsWith("playlist:") -> if (ownerName != null) "Lista · de $ownerName" else "Lista"
    else -> "Canción"
}
