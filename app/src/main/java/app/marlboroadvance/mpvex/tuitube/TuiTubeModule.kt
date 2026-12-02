package app.marlboroadvance.mpvex.tuitube

import android.content.Context
import app.marlboroadvance.mpvex.tuitube.innertube.InnerTubeClient
import app.marlboroadvance.mpvex.tuitube.storage.TuiLibraryStore
import app.marlboroadvance.mpvex.tuitube.util.TuiGenerations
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
