package dev.nimex.omniplayer

import android.app.Application

class OmniApp : Application() {
    val graph: AppGraph by lazy { AppGraph(this) }
}
