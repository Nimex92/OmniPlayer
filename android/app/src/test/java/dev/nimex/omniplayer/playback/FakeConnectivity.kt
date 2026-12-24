package dev.nimex.omniplayer.playback

import kotlinx.coroutines.flow.MutableStateFlow

/** Conectividad que se cambia a mano desde las pruebas. */
class FakeConnectivity(initial: Boolean) : Connectivity {
    override val online = MutableStateFlow(initial)
}
