package dev.nimex.omniplayer.ui.player

import dev.nimex.omniplayer.api.Track

sealed interface PlayDecision {
    data class Play(val tracks: List<Track>, val start: Int) : PlayDecision
    data class Blocked(val message: String) : PlayDecision
}

/**
 * Qué cola poner al pulsar play. Con red, la que se pide. Sin red solo suena lo descargado: si se ha tocado una
 * canción concreta ([tapped]) que no lo está, se avisa en vez de fallar en silencio; con el ▶ de una colección se
 * empieza por la primera descargada.
 */
fun decidePlay(
    tracks: List<Track>,
    start: Int,
    tapped: Boolean,
    online: Boolean,
    downloaded: Set<String>,
): PlayDecision {
    if (tracks.isEmpty()) return PlayDecision.Blocked("No hay nada que reproducir.")
    val from = start.coerceIn(0, tracks.lastIndex)
    if (online) return PlayDecision.Play(tracks, from)
    val chosen = tracks[from]
    if (tapped && chosen.id !in downloaded) return PlayDecision.Blocked("Sin conexión: esta canción no está descargada.")
    val kept = tracks.filter { it.id in downloaded }
    if (kept.isEmpty()) return PlayDecision.Blocked("Sin conexión: aquí no hay nada descargado.")
    val index = if (tapped) kept.indexOf(chosen) else kept.indexOfFirst { tracks.indexOf(it) >= from }
    return PlayDecision.Play(kept, index.coerceAtLeast(0))
}
