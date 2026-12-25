package dev.nimex.omniplayer.discover

import dev.nimex.omniplayer.api.Track
import dev.nimex.omniplayer.ui.PlayerControls

/**
 * Lo de la actividad abierta que usan las piezas de toda la app (descargas de fuera, el ▶ de fuera): sus mandos,
 * cómo poner algo a sonar (ya en el hilo principal) y su reproductor de fragmentos.
 */
class AttachedPlayer(
    val controls: PlayerControls,
    val play: (List<Track>) -> Unit,
    val preview: PreviewPlayer,
)

/** La actividad abierta ahora (null si no hay ninguna). La pone `OmniRoot` al abrirse y la quita al cerrarse. */
class AttachedPlayerHolder {
    @Volatile var current: AttachedPlayer? = null
        private set

    fun attach(a: AttachedPlayer) {
        current = a
    }

    /** Solo la quita si sigue siendo [a] (la actividad nueva puede haberse puesto ya). */
    @Synchronized fun detach(a: AttachedPlayer) {
        if (current === a) current = null
    }
}
