package dev.tuimpv.tuimpv.ui.browser.recentlyplayed

import dev.tuimpv.tuimpv.database.entities.PlaylistEntity
import dev.tuimpv.tuimpv.domain.media.model.Video

sealed class RecentlyPlayedItem {
  abstract val timestamp: Long

  data class VideoItem(
    val video: Video,
    override val timestamp: Long,
  ) : RecentlyPlayedItem()

  data class PlaylistItem(
    val playlist: PlaylistEntity,
    val videoCount: Int,
    val mostRecentVideoPath: String,
    override val timestamp: Long,
  ) : RecentlyPlayedItem()
}
