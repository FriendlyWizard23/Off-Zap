package io.github.friendlywizard23.offzap

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import io.github.friendlywizard23.offzap.data.sql.SqlCipher
import io.github.friendlywizard23.offzap.ui.images.ArchiveImages

class OffZapApp : Application(), SingletonImageLoader.Factory {

    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        SqlCipher.ensureLoaded()
        graph = AppGraph(this)
        graph.onStartup()
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ArchiveImages.newImageLoader(context, graph.sessions)
}

/** The app-wide objects, see [AppGraph]. */
val Context.appGraph: AppGraph
    get() = (applicationContext as OffZapApp).graph
