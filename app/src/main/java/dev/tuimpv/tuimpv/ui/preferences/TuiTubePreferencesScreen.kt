package dev.tuimpv.tuimpv.ui.preferences

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import org.koin.core.context.GlobalContext
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.tuimpv.tuimpv.presentation.Screen
import dev.tuimpv.tuimpv.tuitube.ytdlp.YtdlpSettingsSection
import dev.tuimpv.tuimpv.ui.utils.LocalBackStack
import kotlinx.serialization.Serializable

/** TuiTube & yt-dlp settings: install / update / switch to nightly / uninstall yt-dlp. */
@Serializable
object TuiTubePreferencesScreen : Screen {
  @OptIn(ExperimentalMaterial3Api::class)
  @Composable
  override fun Content() {
    val backstack = LocalBackStack.current
    Scaffold(
      topBar = {
        TopAppBar(
          title = {
            Text(
              text = "TuiTube & yt-dlp",
              style = MaterialTheme.typography.headlineSmall,
              fontWeight = FontWeight.ExtraBold,
              color = MaterialTheme.colorScheme.primary,
            )
          },
          navigationIcon = {
            IconButton(onClick = backstack::removeLastOrNull) {
              Icon(
                Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
              )
            }
          },
        )
      },
    ) { padding ->
      LazyColumn(modifier = Modifier.fillMaxSize().padding(padding)) {
        item {
          PreferenceSectionHeader(title = "yt-dlp (cần cho phát video YouTube)")
        }
        item {
          PreferenceCard {
            YtdlpSettingsSection()
          }
        }
        item {
          PreferenceSectionHeader(title = "TuiTube")
        }
        item {
          PreferenceCard {
            val prefs = GlobalContext.get().koin.get<dev.tuimpv.tuimpv.tuitube.TuiTubePreferences>()
            var autoOpen by remember { mutableStateOf(prefs.autoOpenOnLaunch.get()) }
            androidx.compose.material3.ListItem(
              headlineContent = { Text("Mở TuiTube khi khởi động app") },
              supportingContent = { Text("Tự mở giao diện TuiTube khi mở TuiMPV từ app drawer (mặc định tắt)") },
              trailingContent = {
                androidx.compose.material3.Switch(
                  checked = autoOpen,
                  onCheckedChange = {
                    autoOpen = it
                    prefs.autoOpenOnLaunch.set(it)
                  },
                )
              },
            )
          }
        }
      }
    }
  }
}
