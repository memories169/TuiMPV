package app.marlboroadvance.mpvex.tuitube

import app.marlboroadvance.mpvex.tuitube.model.TuiFavorite
import app.marlboroadvance.mpvex.tuitube.model.TuiMediaItem
import app.marlboroadvance.mpvex.tuitube.model.TuiMediaList
import app.marlboroadvance.mpvex.tuitube.model.TuiSearchFilter
import app.marlboroadvance.mpvex.tuitube.model.TuiViewMode

/**
 * UI state for the TuiTube overlay, mirroring what TuiTube's desktop `AppState` + `ui_state`
 * expose — except that the detail is a full-screen page ([showDetail]) instead of a side pane.
 */
data class TuiBrowseState(
  val mode: TuiViewMode = TuiViewMode.NONE,
  val list: TuiMediaList = TuiMediaList.EMPTY,
  val selectedIndex: Int = -1,
  val listScrollIndex: Int = 0,
  val query: String? = null,
  val filter: TuiSearchFilter = TuiSearchFilter(),
  val browseId: String? = null,
  val browseParams: String? = null,
  val nextVideoId: String? = null,
  val liveTab: Boolean = false,

  /** true = the detail page replaces the list (phone layout), false = list is visible. */
  val showDetail: Boolean = false,
  val detailItem: TuiMediaItem? = null,
  val recommended: TuiMediaList = TuiMediaList.EMPTY,

  val busy: Boolean = false,
  val loadingMore: Boolean = false,
  val error: String? = null,
  val status: String = "",
  val favorites: List<TuiFavorite> = emptyList(),
  val dimWatched: Boolean = true,
) {
  val hasContinuation: Boolean get() = !list.continuationToken.isNullOrBlank()

  val isChannelView: Boolean get() = list.sourceId?.startsWith("UC") == true && mode == TuiViewMode.BROWSE

  val itemAtSelected: TuiMediaItem? get() = list.items.getOrNull(selectedIndex)

  val isEmpty: Boolean get() = list.items.isEmpty()
}
