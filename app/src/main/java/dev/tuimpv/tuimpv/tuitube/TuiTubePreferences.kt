package dev.tuimpv.tuimpv.tuitube

import dev.tuimpv.tuimpv.preferences.preference.PreferenceStore

/**
 * Settings for the built-in TuiTube plugin.
 *
 * Key names mirror TuiTube's `tuitube.json` where it makes sense. All of these are automatically
 * exportable/importable through `SettingsManager`, which dumps every [PreferenceStore] key.
 */
class TuiTubePreferences(
  preferenceStore: PreferenceStore,
) {
  /** Master switch: shows the TuiTube button in the player controls. */
  val enabled = preferenceStore.getBoolean("tuitube_enabled", true)

  /**
   * Open TuiTube automatically when mpv is started from the app drawer (launcher icon).
   * Never applied when mpv is started from a video file / share intent.
   */
  // Default OFF — user opts in via Settings → TuiTube & yt-dlp.
  val autoOpenOnLaunch = preferenceStore.getBoolean("tuitube_auto_open", false)

  /** Friendly target like `1080p60`, `1440p`, `2160p60av1`, or a raw yt-dlp selector. */
  val videoFormat = preferenceStore.getString("tuitube_video_format", "1080p60")

  val subLanguage = preferenceStore.getString("tuitube_sub_language", "vi")

  val saveHistory = preferenceStore.getBoolean("tuitube_save_history", true)

  val dimWatchedVideos = preferenceStore.getBoolean("tuitube_dim_watched", true)

  val hideMembersOnly = preferenceStore.getBoolean("tuitube_hide_members_only", false)

  val originalTitles = preferenceStore.getBoolean("tuitube_original_titles", true)

  val feedUseRss = preferenceStore.getBoolean("tuitube_feed_use_rss", true)

  val maxFeedVideosPerChannel = preferenceStore.getInt("tuitube_max_feed_per_channel", 15)

  /** `1 hour` / `1 day` / `1 week` / `1 month` / `1 year` — same grammar as TuiTube's parser. */
  val maxFeedAge = preferenceStore.getString("tuitube_max_feed_age", "1 month")

  /** Prefer yt-dlp (bundled) for playback; when off, mpv plays URLs directly. */
  val preferYtdlp = preferenceStore.getBoolean("tuitube_prefer_ytdlp", true)

  val thumbnailSizeDp = preferenceStore.getInt("tuitube_thumbnail_size", 112)

  fun languageCode(): String = androidLocale().first

  fun regionCode(): String = androidLocale().second

  fun saveHistoryEnabled(): Boolean = saveHistory.get()

  fun dimWatchedEnabled(): Boolean = dimWatchedVideos.get()

  fun hideMembersOnlyEnabled(): Boolean = hideMembersOnly.get()

  fun originalTitlesEnabled(): Boolean = originalTitles.get()

  fun feedUseRss(): Boolean = feedUseRss.get()

  /** TuiTube clamps the RSS path to 15 per channel (innertube.c:2182-2279). */
  fun maxFeedPerChannel(): Int = maxFeedVideosPerChannel.get().coerceIn(1, 60)

  fun maxFeedAgeText(): String = maxFeedAge.get().ifBlank { "1 month" }

  fun videoFormatText(): String = videoFormat.get().ifBlank { "1080p60" }

  fun subLanguageText(): String = subLanguage.get().ifBlank { "vi" }

  private fun androidLocale(): Pair<String, String> {
    val locale = java.util.Locale.getDefault()
    val gl =
      when (locale.language) {
        "vi" -> "VN"
        "en" -> "US"
        "es" -> "ES"
        "pt" -> if (locale.country == "PT") "PT" else "BR"
        "ru" -> "RU"
        "id" -> "ID"
        "th" -> "TH"
        "ja" -> "JP"
        "ko" -> "KR"
        "zh" -> "TW"
        else -> locale.country.ifBlank { "US" }
      }
    return locale.language.ifBlank { "en" } to gl
  }
}
