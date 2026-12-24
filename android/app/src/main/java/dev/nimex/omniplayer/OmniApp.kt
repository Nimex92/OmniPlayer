package dev.nimex.omniplayer

import android.app.Application
import androidx.work.Configuration

/** WorkManager se inicia bajo demanda con la fábrica de trabajos de `AppGraph` (el inicializador automático está quitado en el manifiesto). */
class OmniApp : Application(), Configuration.Provider {
    val graph: AppGraph by lazy { AppGraph(this) }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(graph.workerFactory).build()
}
