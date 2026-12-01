package app.marlboroadvance.mpvex.tuitube.model

import kotlinx.serialization.Serializable

/** Mirrors TuiTube's `ItemKind`. */
enum class TuiItemKind {
  VIDEO,
  CHANNEL,
  PLAYLIST,
}

/**
 * Mirrors TuiTube's `MediaItem` (src/model.h).
 *
 * [originalTitle] / [originalDescription] are resolved lazily through the InnerTube `player`
 * endpoint (or oEmbed) and win over [title] when [originalTitles] is enabled.
 */
data class TuiMediaItem(
  val kind: TuiItemKind = TuiItemKind.VIDEO,
  val id: String = "",
  val title: String = "",
  val originalTitle: String = "",
  val originalDescription: String = "",
  val author: String = "",
  val authorId: String = "",
  val durationText: String = "",
  val viewCountText: String = "",
  val publishedText: String = "",
  val description: String = "",
  val thumbnailUrl: String = "",
  val publishedEpoch: Long = 0L,
  val isLive: Boolean = false,
  val isMembersOnly: Boolean = false,
  val watched: Boolean = false,
  val detailsLoaded: Boolean = false,
) {
  fun displayTitle(useOriginal: Boolean): String =
    if (useOriginal && originalTitle.isNotBlank()) originalTitle else title

  fun displayDescription(useOriginal: Boolean): String =
    if (useOriginal && originalDescription.isNotBlank()) originalDescription else description

  fun hasDescription(useOriginal: Boolean): Boolean = displayDescription(useOriginal).isNotBlank()

  /**
   * Row freshness text. Absolute dates (leading 4 digits) are hidden in rows, matching
   * `media_item_row_freshness_text` in TuiTube's model.c.
   */
  fun freshnessText(): String? {
    if (kind != TuiItemKind.VIDEO) return null
    if (publishedText.isBlank()) return null
    val first = publishedText.firstOrNull() ?: return null
    if (publishedText.length >= 4 && publishedText.take(4).all { it.isDigit() }) return null
    if (first.isDigit() && publishedText.length < 4) return null
    return publishedText
  }

  /** Copy of [TuiMediaItem] with non-empty fields of [other] merged in. */
  fun mergedWith(other: TuiMediaItem): TuiMediaItem {
    if (other.id != id) return this
    var out = this
    if (out.title.isBlank()) out = out.copy(title = other.title)
    if (other.originalTitle.isNotBlank() && out.originalTitle.isBlank()) {
      out = out.copy(originalTitle = other.originalTitle)
    }
    if (other.originalDescription.isNotBlank() && out.originalDescription.isBlank()) {
      out = out.copy(originalDescription = other.originalDescription)
    }
    if (out.author.isBlank()) out = out.copy(author = other.author)
    if (out.authorId.isBlank()) out = out.copy(authorId = other.authorId)
    if (out.durationText.isBlank()) out = out.copy(durationText = other.durationText)
    if (out.viewCountText.isBlank()) out = out.copy(viewCountText = other.viewCountText)
    if (out.publishedText.isBlank()) out = out.copy(publishedText = other.publishedText)
    if (out.description.isBlank()) out = out.copy(description = other.description)
    if (out.thumbnailUrl.isBlank()) out = out.copy(thumbnailUrl = other.thumbnailUrl)
    if (out.publishedEpoch == 0L) out = out.copy(publishedEpoch = other.publishedEpoch)
    if (other.isLive) out = out.copy(isLive = true)
    if (other.isMembersOnly) out = out.copy(isMembersOnly = true)
    out = out.copy(watched = out.watched || other.watched, detailsLoaded = out.detailsLoaded || other.detailsLoaded)
    return out
  }

  val watchUrl: String get() = "https://www.youtube.com/watch?v=$id"
}

data class TuiMediaList(
  val items: List<TuiMediaItem> = emptyList(),
  val heading: String = "",
  val continuationToken: String? = null,
  val sourceId: String? = null,
) {
  companion object {
    val EMPTY = TuiMediaList()
  }
}

enum class TuiFavoriteKind {
  CHANNEL,
  PLAYLIST,
}

/** Mirrors TuiTube's `FavoriteItem`; favorites are channels and playlists only. */
@Serializable
data class TuiFavorite(
  val kind: TuiFavoriteKind = TuiFavoriteKind.CHANNEL,
  val id: String = "",
  val title: String = "",
  val thumbnailUrl: String = "",
  val extraInfo: String = "",
)

/** Mirrors TuiTube's `HistoryEntry`. */
@Serializable
data class TuiHistoryEntry(
  val videoId: String = "",
  val title: String = "",
  val originalTitle: String = "",
  val author: String = "",
  val authorId: String = "",
  val durationText: String = "",
  val thumbnailUrl: String = "",
  val watchedAt: Long = 0L,
)

enum class TuiSort {
  RELEVANCE,
  DATE,
  VIEWS,
  RATING,
}

enum class TuiType {
  ALL,
  VIDEO,
  CHANNEL,
  PLAYLIST,
}

data class TuiSearchFilter(
  val sort: TuiSort = TuiSort.RELEVANCE,
  val type: TuiType = TuiType.ALL,
  val liveOnly: Boolean = false,
) {
  val isDefault: Boolean get() = sort == TuiSort.RELEVANCE && type == TuiType.ALL && !liveOnly

  fun cycleSort(): TuiSearchFilter {
    val next = TuiSort.entries[(sort.ordinal + 1) % TuiSort.entries.size]
    return copy(sort = next)
  }

  fun cycleType(): TuiSearchFilter {
    val next = TuiType.entries[(type.ordinal + 1) % TuiType.entries.size]
    return copy(type = next)
  }

  fun toggleLive(): TuiSearchFilter = copy(liveOnly = !liveOnly)

  fun labelSort(): String =
    when (sort) {
      TuiSort.RELEVANCE -> "Relevance"
      TuiSort.DATE -> "Date"
      TuiSort.VIEWS -> "Views"
      TuiSort.RATING -> "Rating"
    }

  fun labelType(): String =
    when (type) {
      TuiType.ALL -> "All"
      TuiType.VIDEO -> "Video"
      TuiType.CHANNEL -> "Channel"
      TuiType.PLAYLIST -> "Playlist"
    }
}

enum class TuiViewMode {
  NONE,
  SEARCH,
  BROWSE,
  NEXT,
  FEED,
  FAVORITES,
  HISTORY,
}

/**
 * Snapshot of one screen, mirroring TuiTube's `NavEntry` (src/model.h). Popping it restores the
 * list, the selection, the scroll offset and the filters without re-fetching anything.
 */
data class TuiNavEntry(
  val list: TuiMediaList = TuiMediaList.EMPTY,
  val selectedIndex: Int = -1,
  val scrollY: Int = 0,
  val viewMode: TuiViewMode = TuiViewMode.NONE,
  val filter: TuiSearchFilter = TuiSearchFilter(),
  val query: String? = null,
  val browseId: String? = null,
  val browseParams: String? = null,
  val nextVideoId: String? = null,
  val heading: String? = null,
)
