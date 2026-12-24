package dev.nimex.omniplayer.devices

/** Sin ningún mensaje en 40 s, la conexión está muerta: se reconecta. */
const val DEAD_AFTER_MS = 40_000L

/** Cada cuánto manda `progress` el que suena (solo si es el activo). */
const val PROGRESS_EVERY_MS = 5_000L

/** Una reclamación de ser el activo que el servidor no contesta deja de valer a los 5 s. */
const val CLAIM_EXPIRY_MS = 5_000L

/** Tras un cierre 4008 (demasiadas conexiones) se espera más. */
const val FULL_WAIT_MS = 30_000L

private val RECONNECT_MS = longArrayOf(1000, 2000, 5000, 10_000, 30_000)

/** Para no gastar batería: abierto solo en primer plano o sonando, y con red y sesión. */
fun shouldConnect(foreground: Boolean, playing: Boolean, online: Boolean, loggedIn: Boolean): Boolean =
    (foreground || playing) && online && loggedIn

/** Espera antes del intento [attempt] (desde 0): 1, 2, 5, 10 y 30 s, y 30 s a partir de ahí. */
fun backoffMs(attempt: Int): Long = RECONNECT_MS[attempt.coerceIn(0, RECONNECT_MS.size - 1)]
