package dev.tuimpv.tuimpv.tuitube.ytdlp

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * yt-dlp section inside Settings: shows installed version/channel, lets the user install,
 * update, switch channel (Stable / Nightly / Master) or uninstall — the same controls mpvRx
 * exposes, wired to [YtdlManager].
 */
@Composable
fun YtdlpSettingsSection(modifier: Modifier = Modifier) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val state by YtdlManager.state.collectAsState()
  var selectedChannel by remember { mutableStateOf(YtdlManager.Channel.fromLabel(YtdlManager.installedChannel(context))) }
  var latest by remember { mutableStateOf<String?>(null) }

  LaunchedEffect(Unit) { YtdlManager.refreshState(context) }
  LaunchedEffect(selectedChannel) { latest = YtdlManager.latestVersion(selectedChannel) }

  Column(modifier = modifier.fillMaxWidth().padding(vertical = 8.dp)) {
    Text("yt-dlp", style = MaterialTheme.typography.titleMedium)
    // Recompute AFTER install/update finishes (state change) — runtimeOk reads disk state.
    val runtimeOk = remember(state) { YtdlManager.runtimeOk(context) }
    Text(
      text = when (val s = state) {
        is YtdlManager.State.Installed ->
          "Đã cài ${s.version} (${s.channel})" + if (!runtimeOk) " · thiếu runtime Python" else ""
        is YtdlManager.State.Installing -> s.message
        is YtdlManager.State.Error -> "Lỗi: ${s.message}"
        YtdlManager.State.NotInstalled -> "Chưa cài — cần thiết để phát video YouTube"
      },
      style = MaterialTheme.typography.bodySmall,
      color = if (state is YtdlManager.State.Error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )

    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
      YtdlManager.Channel.entries.forEachIndexed { index, ch ->
        SegmentedButton(
          selected = selectedChannel == ch,
          onClick = { selectedChannel = ch },
          shape = SegmentedButtonDefaults.itemShape(index = index, count = YtdlManager.Channel.entries.size),
        ) { Text(ch.label) }
      }
    }

    latest?.let {
      Text(
        text = "Phiên bản mới nhất ($selectedChannel): $it",
        style = MaterialTheme.typography.labelSmall,
        modifier = Modifier.padding(top = 4.dp),
      )
    }

    when (val s = state) {
      is YtdlManager.State.Installing -> {
        LinearProgressIndicator(
          progress = { s.progress / 100f },
          modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
      }
      else -> {
        Row(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
          modifier = Modifier.padding(top = 8.dp),
        ) {
          Button(onClick = { scope.launch { YtdlManager.installOrUpdate(context, selectedChannel) } }) {
            Text(
              when (state) {
                is YtdlManager.State.Installed ->
                  if ((state as YtdlManager.State.Installed).version == latest) "Đã mới nhất" else "Cập nhật"
                else -> "Cài đặt"
              }
            )
          }
          if (state is YtdlManager.State.Installed) {
            OutlinedButton(onClick = { YtdlManager.uninstall(context) }) { Text("Gỡ") }
          }
        }
      }
    }
  }
}
