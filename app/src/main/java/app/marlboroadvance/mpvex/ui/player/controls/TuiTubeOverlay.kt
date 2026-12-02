package app.marlboroadvance.mpvex.ui.player.controls

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.lifecycleScope
import app.marlboroadvance.mpvex.tuitube.TuiTubeModule
import app.marlboroadvance.mpvex.tuitube.TuiTubePreferences
import app.marlboroadvance.mpvex.tuitube.ui.TuiTubeApp
import app.marlboroadvance.mpvex.tuitube.model.TuiMediaItem
import org.koin.compose.koinInject

/**
 * Full-screen TuiTube overlay shown inside the player when [PlayerButton.TUITUBE] is pressed or
 * when mpv auto-opens it from the app drawer. It pauses playback while visible; picking a video
 * hides the overlay and hands the watch URL to mpv's ytdl hook.
 */
@Composable
fun TuiTubeOverlay(
  onPlay: (TuiMediaItem) -> Unit,
  onClose: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val activity = androidx.activity.compose.LocalActivity.current as? app.marlboroadvance.mpvex.ui.player.PlayerActivity
  val preferences = koinInject<TuiTubePreferences>()
  val scope = activity?.lifecycleScope ?: return

  val controller = remember { TuiTubeModule.controller(activity, scope, preferences) }
  val state by controller.state.collectAsState()

  // Reuse the player's own scope; cancel nothing here — the controller is process-cached.
  TuiTubeApp(
    state = state,
    controller = controller,
    onPlay = onPlay,
    onClose = onClose,
    modifier = modifier.fillMaxSize(),
  )
}
