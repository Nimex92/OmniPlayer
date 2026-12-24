package dev.nimex.omniplayer.playback

/**
 * Evita que «cargar lo que sonaba al abrir» pise una cola que el usuario acaba de poner mientras se esperaba al
 * servidor. Cada cambio de cola sube una generación; la carga solo sigue si no ha cambiado desde que empezó y el
 * reproductor no va a sonar (`playWhenReady`, que ya es true mientras la cola nueva se prepara).
 */
class RestoreGuard {
    @Volatile private var generation = 0L

    /** Se ha pedido o puesto otra cola. */
    fun queueChanged() {
        generation++
    }

    /** Antes de pedir la cola guardada: la generación de ahora. */
    fun begin(): Long = generation

    fun canRestore(token: Long, playWhenReady: Boolean): Boolean = token == generation && !playWhenReady
}
