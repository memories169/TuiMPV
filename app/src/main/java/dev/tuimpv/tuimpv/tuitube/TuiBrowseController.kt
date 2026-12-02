package dev.tuimpv.tuimpv.tuitube

import dev.tuimpv.tuimpv.tuitube.innertube.InnerTubeClient
import dev.tuimpv.tuimpv.tuitube.innertube.InnerTubeParams
import dev.tuimpv.tuimpv.tuitube.innertube.InnerTubeParser
import dev.tuimpv.tuimpv.tuitube.innertube.ParsedYouTubeUrl
import dev.tuimpv.tuimpv.tuitube.innertube.RssFeed
import dev.tuimpv.tuimpv.tuitube.innertube.YouTubeUrlParser
import dev.tuimpv.tuimpv.tuitube.model.TuiFavorite
import dev.tuimpv.tuimpv.tuitube.model.TuiHistoryEntry
import dev.tuimpv.tuimpv.tuitube.model.TuiItemKind
import dev.tuimpv.tuimpv.tuitube.model.TuiMediaItem
import dev.tuimpv.tuimpv.tuitube.model.TuiMediaList
import dev.tuimpv.tuimpv.tuitube.model.TuiNavEntry
import dev.tuimpv.tuimpv.tuitube.model.TuiSearchFilter
import dev.tuimpv.tuimpv.tuitube.model.TuiViewMode
import dev.tuimpv.tuimpv.tuitube.storage.TuiLibraryStore
import dev.tuimpv.tuimpv.tuitube.util.TuiGenerations
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.launch

/**
 * Port of TuiTube's controller (`src/app.c`).
 *
 * On the phone the desktop split pane is gone: the list is full width, and tapping a result pushes
 * a [TuiNavEntry] and shows a full-screen detail page. Back pops the entry and restores the list,
 * selection, scroll offset and filters without re-fetching (exactly what `cb_navigate_back` does).
 */
@Suppress("TooManyFunctions")
class TuiBrowseController(
  private val scope: CoroutineScope,
  private val client: InnerTubeClient,
  private val store: TuiLibraryStore,
  internal val preferences: TuiTubePreferences,
  private val generations: TuiGenerations = TuiGenerations(),
) {
  private val navStack = ArrayDeque<TuiNavEntry>()
  private var listJob: Job? = null
  private var detailJob: Job? = null

  private val _state = MutableStateFlow(TuiBrowseState())
  val state: StateFlow<TuiBrowseState> = _state

  init {
    client.setLocale(preferences.languageCode(), preferences.regionCode())
    _state.update { it.copy(favorites = store.loadFavorites().toImmutable()) }
  }

  // ---------------------------------------------------------------- search

  fun search(rawQuery: String) {
    val query = rawQuery.trim()
    if (query.isBlank()) {
      _state.update { it.copy(status = "Nhập từ khoá để tìm", busy = false) }
      return
    }

    when (val parsed = YouTubeUrlParser.parse(query)) {
      is ParsedYouTubeUrl.Video -> {
        pushNav(TuiViewMode.SEARCH)
        loadDetailAndRecommended(parsed.id)
      }

      is ParsedYouTubeUrl.Playlist -> {
        pushNav(TuiViewMode.SEARCH)
        submitBrowse(YouTubeUrlParser.playlistBrowseId(parsed.id), null, HEADING_PLAYLIST)
      }

      is ParsedYouTubeUrl.Channel -> {
        pushNav(TuiViewMode.SEARCH)
        submitBrowse(
          parsed.id,
          if (parsed.preferLiveTab) InnerTubeParams.CHANNEL_STREAMS_PARAMS else InnerTubeParams.CHANNEL_VIDEOS_PARAMS,
          HEADING_CHANNEL_VIDEOS,
        )
      }

      is ParsedYouTubeUrl.Handle -> {
        pushNav(TuiViewMode.SEARCH)
        runJob(generations.bumpList()) { gen ->
          val resolved = client.resolveUrl("https://www.youtube.com/@${parsed.handle}")
          if (resolved == null) {
            failList(gen, "Không phân giải được liên kết")
            return@runJob
          }
          when (resolved.kind) {
            TuiItemKind.VIDEO -> loadDetailAndRecommended(resolved.id)
            TuiItemKind.PLAYLIST -> submitBrowse(YouTubeUrlParser.playlistBrowseId(resolved.id), null, HEADING_PLAYLIST)
            TuiItemKind.CHANNEL -> submitBrowse(
              resolved.id,
              if (resolved.preferLiveTab) InnerTubeParams.CHANNEL_STREAMS_PARAMS else InnerTubeParams.CHANNEL_VIDEOS_PARAMS,
              HEADING_CHANNEL_VIDEOS,
            )
          }
        }
        _state.update { it.copy(busy = true, status = "Đang phân giải…") }
      }

      null -> {
        val filter = _state.value.filter
        pushNav(TuiViewMode.SEARCH)
        runJob(generations.bumpList()) { gen ->
          val result = client.search(query, filter)
          if (generations.isListStale(gen)) return@runJob
          applyList(
            list = result.toListModel(),
            mode = TuiViewMode.SEARCH,
            append = false,
            status = "Đã tải ${result.items.size} kết quả",
          )
        }
        _state.update { it.copy(query = query, busy = true, status = "Đang tìm: $query…", showDetail = false) }
      }
    }
  }

  fun loadNextPage() {
    val current = _state.value
    val token = current.list.continuationToken ?: return
    if (current.loadingMore) return

    when (current.mode) {
      TuiViewMode.SEARCH ->
        runJob(generations.bumpList()) { gen ->
          val result = client.searchContinuation(token)
          if (generations.isListStale(gen)) return@runJob
          applyList(result.toListModel(), TuiViewMode.SEARCH, append = true, status = "Đã tải thêm")
        }

      TuiViewMode.BROWSE ->
        runJob(generations.bumpList()) { gen ->
          val result = client.browseContinuation(token, current.list.heading)
          if (generations.isListStale(gen)) return@runJob
          applyList(result.toListModel(), TuiViewMode.BROWSE, append = true, status = "Đã tải thêm")
        }

      TuiViewMode.NEXT ->
        runJob(generations.bumpList()) { gen ->
          val result = client.nextContinuation(token)
          if (generations.isListStale(gen)) return@runJob
          applyList(result.toListModel(), TuiViewMode.NEXT, append = true, status = "Đã tải thêm")
        }

      // Feed pages come from the merged cache — no network needed.
      TuiViewMode.FEED -> {
        val offset = token.removePrefix("feed:").toIntOrNull()
        if (offset == null) {
          _state.update { it.copy(loadingMore = false) }
          return
        }
        val next = feedCache.drop(offset).take(FEED_PAGE)
        val hasMore = next.size == FEED_PAGE && offset + next.size < feedCache.size
        applyList(
          list = TuiMediaList(
            items = next.toImmutableList(),
            heading = HEADING_FEED,
            continuationToken = if (hasMore) "feed:${offset + next.size}" else null,
          ),
          mode = TuiViewMode.FEED,
          append = true,
          status = "Đã tải thêm",
        )
      }

      else -> {}
    }
    _state.update { it.copy(loadingMore = true) }
  }

  // ---------------------------------------------------------------- detail

  /** Single tap: full-screen detail for that video (no split pane on a phone). */
  fun openDetail(index: Int) {
    val list = _state.value.list.items
    val item = list.getOrNull(index) ?: return

    if (item.kind != TuiItemKind.VIDEO) {
      browseItem(item)
      return
    }

    val selectedList = list.mapIndexed { i, it -> if (i == index) it.copy(watched = it.watched) else it }
    _state.update {
      it.copy(
        list = it.list.copy(items = selectedList),
        selectedIndex = index,
        detailItem = item,
        showDetail = true,
      )
    }

    if (item.detailsLoaded) return
    val gen = generations.bumpDetail()
    detailJob?.cancel()
    detailJob =
      scope.launch {
        val result = withContext(Dispatchers.IO) { runCatching { client.next(item.id) }.getOrNull() }
        if (result == null || generations.isDetailStale(gen)) return@launch
        val merged = result.details
        _state.update { state ->
          val items = state.list.items.mapIndexed { i, existing -> if (i == index) existing.mergedWith(merged) else existing }
          state.copy(
            list = state.list.copy(items = items),
            detailItem = (state.detailItem?.mergedWith(merged) ?: merged).copy(
              originalTitle = merged.originalTitle.ifBlank { state.detailItem?.originalTitle ?: "" },
            ),
            recommended = result.recommended.toListModel(),
          )
        }
      }
  }

  fun closeDetail() {
    _state.update { it.copy(showDetail = false) }
  }

  /** Recommended list of the current detail item. */
  fun showRecommended() {
    val detail = _state.value.detailItem ?: return
    if (_state.value.recommended.items.isNotEmpty()) {
      pushNav(TuiViewMode.NEXT)
      _state.update {
        it.copy(
          list = it.recommended,
          mode = TuiViewMode.NEXT,
          nextVideoId = detail.id,
          showDetail = false,
          selectedIndex = 0,
        )
      }
      return
    }
    loadDetailAndRecommended(detail.id)
  }

  private fun loadDetailAndRecommended(videoId: String) {
    val gen = generations.bumpList()
    listJob?.cancel()
    listJob =
      scope.launch {
        val result = withContext(Dispatchers.IO) { runCatching { client.next(videoId) }.getOrNull() }
        if (result == null) {
          failList(gen, "Không tải được video")
          return@launch
        }
        if (generations.isListStale(gen)) return@launch
        _state.update { state ->
          state.copy(
            list = result.recommended.toListModel(),
            mode = TuiViewMode.NEXT,
            detailItem = result.details,
            showDetail = true,
            nextVideoId = videoId,
            selectedIndex = 0,
            busy = false,
            error = null,
            loadingMore = false,
            status = "Đã tải ${result.recommended.items.size} video liên quan",
          )
        }
      }
    _state.update { it.copy(busy = true, error = null, status = "Đang tải video liên quan…") }
  }

  fun viewChannel() {
    val state = _state.value
    val item = state.detailItem ?: state.list.items.getOrNull(state.selectedIndex) ?: return
    val channelId = item.authorId.ifBlank { if (item.kind == TuiItemKind.CHANNEL) item.id else "" }
    if (channelId.isBlank()) {
      _state.update { it.copy(status = "Không xác định được kênh") }
      return
    }
    pushNav(state.mode.toNavMode())
    submitBrowse(channelId, InnerTubeParams.CHANNEL_VIDEOS_PARAMS, item.author.ifBlank { HEADING_CHANNEL_VIDEOS })
  }

  fun switchChannelTab(liveTab: Boolean) {
    val state = _state.value
    val channelId = state.list.sourceId ?: return
    submitBrowse(
      channelId,
      if (liveTab) InnerTubeParams.CHANNEL_STREAMS_PARAMS else InnerTubeParams.CHANNEL_VIDEOS_PARAMS,
      if (liveTab) "Channel Live" else HEADING_CHANNEL_VIDEOS,
    )
    _state.update { it.copy(liveTab = liveTab) }
  }

  // ---------------------------------------------------------------- activate / play

  /** Second tap / Play button: channels and playlists are browsed, videos are handed to mpv. */
  fun activate(
    index: Int,
    play: (TuiMediaItem) -> Unit,
  ) {
    val item = _state.value.list.items.getOrNull(index) ?: return
    if (item.kind == TuiItemKind.VIDEO) {
      play(item)
      if (preferences.saveHistoryEnabled()) recordWatch(item)
      return
    }
    browseItem(item)
  }

  /** Channels and playlists are navigated into instead of played (app.c `cb_activate_focused`). */
  private fun browseItem(item: TuiMediaItem) {
    when (item.kind) {
      TuiItemKind.CHANNEL -> submitBrowse(item.id, InnerTubeParams.CHANNEL_VIDEOS_PARAMS, item.title)
      TuiItemKind.PLAYLIST -> submitBrowse(YouTubeUrlParser.playlistBrowseId(item.id), null, item.title)
      TuiItemKind.VIDEO -> Unit
    }
  }

  fun playDetail(play: (TuiMediaItem) -> Unit) {
    val item = _state.value.detailItem ?: return
    play(item)
    if (preferences.saveHistoryEnabled()) recordWatch(item)
  }

  private fun recordWatch(item: TuiMediaItem) {
    val history = runBlocking { withContext(Dispatchers.IO) { store.loadHistory() } }.toMutableList()
    val already = history.any { it.videoId == item.id }
    _state.update { state ->
      val items = state.list.items.map { if (it.id == item.id) it.copy(watched = true) else it }
      state.copy(list = state.list.copy(items = items))
    }
    if (already && item.originalTitle.isBlank()) return
    store.recordHistory(
      TuiHistoryEntry(
        videoId = item.id,
        title = item.title,
        originalTitle = item.originalTitle,
        author = item.author,
        authorId = item.authorId,
        durationText = item.durationText,
        thumbnailUrl = item.thumbnailUrl,
        watchedAt = System.currentTimeMillis() / 1000L,
      ),
    )
  }

  // ---------------------------------------------------------------- favorites / history / feed

  fun toggleFavorite(): Boolean {
    val item = _state.value.detailItem ?: _state.value.list.items.getOrNull(_state.value.selectedIndex) ?: return false
    val key = if (item.kind == TuiItemKind.VIDEO) item.authorId else item.id
    if (key.isBlank()) return false
    val favorite =
      TuiFavorite(
        kind = TuiLibraryStore.favoriteKindOf(key),
        id = key,
        title = if (item.kind == TuiItemKind.VIDEO) item.author else item.title,
        thumbnailUrl = if (item.kind == TuiItemKind.CHANNEL) item.thumbnailUrl else "",
        extraInfo = item.viewCountText,
      )
    val added = store.toggleFavorite(favorite)
    _state.update { it.copy(favorites = store.loadFavorites().toImmutable(), status = if (added) "Đã thêm yêu thích" else "Đã bỏ yêu thích") }
    return added
  }

  fun isFavorite(): Boolean {
    val item = _state.value.detailItem ?: _state.value.list.items.getOrNull(_state.value.selectedIndex) ?: return false
    val key = if (item.kind == TuiItemKind.VIDEO) item.authorId else item.id
    return key.isNotBlank() && store.containsFavorite(key)
  }

  fun showFavorites() {
    pushNav(_state.value.mode.toNavMode())
    val favorites = runBlocking { withContext(Dispatchers.IO) { store.loadFavorites() } }
    val items =
      favorites.map { favorite ->
        TuiMediaItem(
          kind = if (favorite.kind == dev.tuimpv.tuimpv.tuitube.model.TuiFavoriteKind.CHANNEL) TuiItemKind.CHANNEL else TuiItemKind.PLAYLIST,
          id = favorite.id,
          title = favorite.title,
          author = if (favorite.kind == dev.tuimpv.tuimpv.tuitube.model.TuiFavoriteKind.CHANNEL) "Kênh" else "Playlist",
          thumbnailUrl = favorite.thumbnailUrl,
          viewCountText = favorite.extraInfo,
        )
      }
    _state.update {
      it.copy(
        list = TuiMediaList(items = items.toImmutable(), heading = "Favorites", continuationToken = null),
        mode = TuiViewMode.FAVORITES,
        showDetail = false,
        selectedIndex = 0,
        error = null,
        busy = false,
        status = if (items.isEmpty()) "Chưa có kênh/playlist yêu thích" else "${items.size} mục yêu thích",
      )
    }
  }

  fun showHistory() {
    pushNav(_state.value.mode.toNavMode())
    val items =
      runBlocking { withContext(Dispatchers.IO) { store.loadHistory() } }.map { entry ->
        TuiMediaItem(
          kind = TuiItemKind.VIDEO,
          id = entry.videoId,
          title = entry.title,
          originalTitle = entry.originalTitle,
          author = entry.author,
          authorId = entry.authorId,
          durationText = entry.durationText,
          thumbnailUrl = entry.thumbnailUrl,
          watched = true,
        )
      }
    _state.update {
      it.copy(
        list = TuiMediaList(items = items.toImmutable(), heading = HEADING_HISTORY, continuationToken = null),
        mode = TuiViewMode.HISTORY,
        showDetail = false,
        selectedIndex = 0,
        error = null,
        busy = false,
        status = "${items.size} video đã xem",
      )
    }
  }

  // Merged feed cache backing infinite scroll (continuationToken = "feed:<offset>").
  private var feedCache: List<TuiMediaItem> = emptyList()
  private val FEED_PAGE = 20

  fun showFeed() {
    val favorites = runBlocking { withContext(Dispatchers.IO) { store.loadFavorites() } }
    if (favorites.isEmpty()) {
      _state.update { it.copy(status = "Hãy thêm kênh yêu thích trước khi xem Feed") }
      return
    }
    pushNav(_state.value.mode.toNavMode())
    val limit = preferences.maxFeedPerChannel()
    val useRss = preferences.feedUseRss()
    runJob(generations.bumpList()) { gen ->
      val items = ArrayList<TuiMediaItem>()
      favorites.forEach { favorite ->
        val channelId = favorite.id
        if (!channelId.startsWith("UC")) return@forEach
        val fetched =
          runCatching {
            if (useRss) fetchRssFeed(channelId, limit) else fetchBrowseFeed(channelId, limit)
          }.getOrDefault(emptyList())
        val seen = items.map { it.id }.toHashSet()
        fetched.forEach { if (seen.add(it.id)) items.add(it) }
      }
      if (generations.isListStale(gen)) return@runJob
      items.sortByDescending { it.publishedEpoch }
      feedCache = items
      val page = items.take(FEED_PAGE)
      _state.update { state ->
        state.copy(
          list = TuiMediaList(
            items = page.toImmutable(),
            heading = HEADING_FEED,
            // Token marks more pages available; loadNextPage(OTHER/FEED) appends from cache.
            continuationToken = if (items.size > page.size) "feed:${page.size}" else null,
          ),
          mode = TuiViewMode.FEED,
          showDetail = false,
          selectedIndex = 0,
          busy = false,
          loadingMore = false,
          error = null,
          status = "${items.size} video mới",
        )
      }
    }
    _state.update { it.copy(busy = true, status = "Đang tải feed…") }
  }

  private suspend fun fetchRssFeed(
    channelId: String,
    limit: Int,
  ): List<TuiMediaItem> = RssFeed.fetch(client, channelId, limit, RssFeed.parseAgeSeconds(preferences.maxFeedAgeText()))

  private suspend fun fetchBrowseFeed(
    channelId: String,
    limit: Int,
  ): List<TuiMediaItem> =
    client.browseChannel(channelId, liveTab = false).items.filter { it.kind == TuiItemKind.VIDEO }.take(limit)

  // ---------------------------------------------------------------- filters + back

  fun cycleSort() = applyFilter(_state.value.filter.cycleSort())

  fun cycleType() = applyFilter(_state.value.filter.cycleType())

  fun toggleLive() = applyFilter(_state.value.filter.toggleLive())

  private fun applyFilter(filter: TuiSearchFilter) {
    _state.update { it.copy(filter = filter) }
    val query = _state.value.query
    if (!query.isNullOrBlank() && YouTubeUrlParser.parse(query) == null) search(query)
  }

  /** Android Back: pop the snapshot (list + selection + scroll + filters), nothing is re-fetched. */
  fun navigateBack(): Boolean {
    if (_state.value.showDetail) {
      closeDetail()
      return true
    }
    if (navStack.isEmpty()) {
      _state.update { it.copy(status = "Không còn gì để quay lại") }
      return false
    }
    generations.bumpList()
    val entry = navStack.removeLast()
    _state.update {
      it.copy(
        list = entry.list,
        selectedIndex = entry.selectedIndex,
        listScrollIndex = entry.scrollY,
        mode = entry.viewMode,
        filter = entry.filter,
        query = entry.query,
        browseId = entry.browseId,
        browseParams = entry.browseParams,
        nextVideoId = entry.nextVideoId,
        detailItem = entry.list.items.getOrNull(entry.selectedIndex) ?: it.detailItem,
        showDetail = false,
        busy = false,
        loadingMore = false,
        status = "Đã quay lại",
      )
    }
    return true
  }

  fun canGoBack(): Boolean = navStack.isNotEmpty() || _state.value.showDetail

  fun retry() {
    val state = _state.value
    when (state.mode) {
      TuiViewMode.SEARCH -> state.query?.let(::search)
      TuiViewMode.BROWSE -> submitBrowse(state.browseId ?: return, state.browseParams, state.list.heading)
      TuiViewMode.NEXT -> state.nextVideoId?.let(::loadDetailAndRecommended)
      TuiViewMode.FEED -> showFeed()
      TuiViewMode.FAVORITES -> showFavorites()
      TuiViewMode.HISTORY -> showHistory()
      TuiViewMode.NONE -> Unit
    }
  }

  fun selectIndex(index: Int) {
    _state.update { it.copy(selectedIndex = index) }
  }

  fun setScrollIndex(index: Int) {
    _state.update { it.copy(listScrollIndex = index) }
  }

  fun setQuery(text: String) {
    _state.update { it.copy(query = text) }
  }

  fun clearQuery() {
    _state.update { it.copy(query = "") }
  }

  // ---------------------------------------------------------------- internals

  private fun submitBrowse(
    browseId: String,
    params: String?,
    heading: String?,
  ) {
    runJob(generations.bumpList()) { gen ->
      val result = client.browse(browseId, params, heading)
      if (generations.isListStale(gen)) return@runJob
      applyList(result.toListModel(), TuiViewMode.BROWSE, append = false, status = "Đã tải ${result.items.size} mục")
      _state.update { it.copy(browseId = browseId, browseParams = params) }
    }
    _state.update { it.copy(busy = true, error = null, showDetail = false, status = "Đang tải…") }
  }

  private fun runJob(
    gen: Long,
    block: suspend (Long) -> Unit,
  ) {
    listJob?.cancel()
    listJob =
      scope.launch {
        try {
          // Network on main thread throws NetworkOnMainThreadException — always IO here.
          withContext(Dispatchers.IO) { block(gen) }
        } catch (error: Exception) {
          if (!generations.isListStale(gen)) failList(gen, error.message ?: "Lỗi mạng")
        }
      }
  }

  private fun failList(
    gen: Long,
    message: String,
  ) {
    if (generations.isListStale(gen)) return
    _state.update { it.copy(busy = false, loadingMore = false, error = message, status = message) }
  }

  private fun applyList(
    list: TuiMediaList,
    mode: TuiViewMode,
    append: Boolean,
    status: String,
  ) {
    val watchedIds = store.loadHistory().map { it.videoId }.toHashSet()
    val dimWatched = preferences.dimWatchedEnabled()

    _state.update { state ->
      val merged =
        if (append) {
          val seen = state.list.items.map { it.id }.toHashSet()
          (state.list.items + list.items.filter { seen.add(it.id) })
        } else {
          list.items
      }
      val marked = merged.map { item -> if (item.id in watchedIds) item.copy(watched = true) else item }
      state.copy(
        list =
          TuiMediaList(
            items = marked.toImmutable(),
            heading = list.heading.ifBlank { state.list.heading },
            continuationToken = list.continuationToken,
            sourceId = list.sourceId ?: state.list.sourceId,
          ),
        mode = mode,
        selectedIndex = if (append) state.selectedIndex else 0,
        listScrollIndex = if (append) state.listScrollIndex else 0,
        showDetail = false,
        busy = false,
        loadingMore = false,
        error = null,
        status = status,
        dimWatched = dimWatched,
      )
    }
  }

  private fun pushNav(mode: TuiViewMode) {
    val state = _state.value
    if (state.list.items.isEmpty() && state.mode == TuiViewMode.NONE) return
    navStack.addLast(
      TuiNavEntry(
        list = state.list,
        selectedIndex = state.selectedIndex,
        scrollY = state.listScrollIndex,
        viewMode = mode,
        filter = state.filter,
        query = state.query,
        browseId = state.browseId,
        browseParams = state.browseParams,
        nextVideoId = state.nextVideoId,
        heading = state.list.heading,
      ),
    )
    // NAV_STACK_MAX in model.h: the oldest snapshot is dropped.
    while (navStack.size > NAV_STACK_MAX) navStack.removeFirst()
  }

  private fun TuiViewMode.toNavMode(): TuiViewMode = this

  private fun InnerTubeParser.ListResult.toListModel(): TuiMediaList =
    TuiMediaList(
      items = items.toImmutable(),
      heading = heading ?: "",
      continuationToken = continuationToken,
      sourceId = sourceId,
    )

  private fun <T> List<T>.toImmutable(): List<T> = this.toList()

  companion object {
    /** model.h:10 */
    const val NAV_STACK_MAX = 16

    const val HEADING_PLAYLIST = "Playlist"
    const val HEADING_CHANNEL_VIDEOS = "Channel Videos"
    const val HEADING_FEED = "Subscription Feed"
    const val HEADING_HISTORY = "History"
  }
}
