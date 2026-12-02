package dev.tuimpv.tuimpv.tuitube

import android.content.Context
import dev.tuimpv.tuimpv.tuitube.innertube.InnerTubeClient
import dev.tuimpv.tuimpv.tuitube.storage.TuiLibraryStore
import dev.tuimpv.tuimpv.tuitube.util.TuiGenerations
import kotlinx.coroutines.CoroutineScope
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Factory for [TuiBrowseController]: resolves the Koin singletons the overlay needs and caches
 * one controller instance per process (the overlay is recreated on every open).
 */
object TuiTubeModule {
  @Volatile private var cached: TuiBrowseController? = null

  fun controller(
    context: Context,
    scope: CoroutineScope,
    preferences: TuiTubePreferences,
  ): TuiBrowseController {
    cached?.let { return it }
    synchronized(this) {
      cached?.let { return it }
      val appContext = context.applicationContext
      val client = InnerTubeClient(InnerTubeClient.defaultHttpClient(), Json { ignoreUnknownKeys = true })
      val store = TuiLibraryStore(File(appContext.filesDir, "tuitube"), Json { ignoreUnknownKeys = true })
      val controller =
        TuiBrowseController(
          scope = scope,
          client = client,
          store = store,
          preferences = preferences,
          generations = TuiGenerations(),
        )
      cached = controller
      return controller
    }
  }

  fun reset() {
    synchronized(this) { cached = null }
  }
}
