package app.marlboroadvance.mpvex.tuitube.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import java.io.File

/** Provides a process-wide [TuiThumbnailCache] (memory LRU + disk JPEG cache) inside composables. */
@Composable
fun rememberThumbnailCache(): TuiThumbnailCache {
  val context = LocalContext.current
  return remember {
    TuiThumbnailCache(
      cacheDir = File(context.filesDir, "tuitube"),
      httpClient = app.marlboroadvance.mpvex.tuitube.innertube.InnerTubeClient.defaultHttpClient(),
      scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO),
    )
  }
}
