package dev.nimex.omniplayer

import android.app.Application
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader

/** WorkManager se inicia bajo demanda con la fábrica de trabajos de `AppGraph` (el inicializador automático está quitado en el manifiesto). */
class OmniApp : Application(), Configuration.Provider, SingletonImageLoader.Factory {
    val graph: AppGraph by lazy { AppGraph(this) }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(graph.workerFactory).build()

    /** Coil usa el cargador de `AppGraph` (con el Bearer para las portadas). */
    override fun newImageLoader(context: PlatformContext): ImageLoader = graph.imageLoader
}
