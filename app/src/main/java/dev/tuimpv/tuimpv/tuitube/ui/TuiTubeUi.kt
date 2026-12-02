package dev.tuimpv.tuimpv.tuitube.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.tuimpv.tuimpv.tuitube.TuiBrowseController
import dev.tuimpv.tuimpv.tuitube.TuiBrowseState
import dev.tuimpv.tuimpv.tuitube.model.TuiItemKind
import dev.tuimpv.tuimpv.tuitube.model.TuiMediaItem
import dev.tuimpv.tuimpv.tuitube.model.TuiViewMode

/**
 * Phone layout for the built-in TuiTube: one full-width column.
 *
 * Unlike the desktop split pane, tapping a search result *replaces* the list with the video
 * detail page ([TuiBrowseState.showDetail]); Back restores the list with its selection, scroll
 * position and filters — no screen space is wasted on a permanent side pane.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TuiTubeApp(
  state: TuiBrowseState,
  controller: TuiBrowseController,
  onPlay: (TuiMediaItem) -> Unit,
  onClose: () -> Unit,
  modifier: Modifier = Modifier,
) {
  // Android back: pop TuiTube's own nav stack first; only when at the root overlay screen
  // does the press fall through (overlay closes → app behind it, normal activity back).
  androidx.activity.compose.BackHandler(enabled = true) {
    if (!controller.navigateBack()) {
      onClose()
    }
  }
  val thumbnailCache = rememberThumbnailCache()
  val showOriginal = controller.preferences.originalTitlesEnabled()
  val hideMembers = controller.preferences.hideMembersOnlyEnabled()
  val dimWatched = state.dimWatched

  Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
    Column(
      modifier = Modifier
        .fillMaxSize()
        // Search bar must not sit under the Android status bar.
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
    ) {
      // ---- compact top bar: back/close + search field
      Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 4.dp, vertical = 2.dp),
      ) {
        IconButton(onClick = onClose) {
          Icon(Icons.Filled.Close, contentDescription = "Close TuiTube")
        }
        OutlinedTextField(
          value = state.query ?: "",
          onValueChange = controller::setQuery,
          singleLine = true,
          placeholder = { Text("Tìm trên YouTube…", style = MaterialTheme.typography.bodySmall) },
          keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
          keyboardActions = KeyboardActions(onSearch = { controller.search(state.query ?: "") }),
          trailingIcon = {
            IconButton(onClick = { controller.search(state.query ?: "") }) {
              Icon(Icons.Filled.Search, contentDescription = "Search")
            }
          },
          modifier = Modifier
            .weight(1f)
            .padding(vertical = 2.dp),
          textStyle = MaterialTheme.typography.bodySmall,
        )
      }

      // ---- filter chips (search mode only)
      if (state.mode == TuiViewMode.SEARCH && !state.showDetail) {
        Row(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
        ) {
          FilterChip(
            selected = state.filter.sort != dev.tuimpv.tuimpv.tuitube.model.TuiSort.RELEVANCE,
            onClick = controller::cycleSort,
            label = { Text(state.filter.labelSort(), style = MaterialTheme.typography.labelSmall) },
          )
          FilterChip(
            selected = state.filter.type != dev.tuimpv.tuimpv.tuitube.model.TuiType.ALL,
            onClick = controller::cycleType,
            label = { Text(state.filter.labelType(), style = MaterialTheme.typography.labelSmall) },
          )
          FilterChip(
            selected = state.filter.liveOnly,
            onClick = controller::toggleLive,
            label = { Text("LIVE", style = MaterialTheme.typography.labelSmall) },
          )
        }
      }

      // ---- channel tab switcher
      if (state.isChannelView && !state.showDetail) {
        Row(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          modifier = Modifier.padding(horizontal = 8.dp),
        ) {
          FilterChip(
            selected = !state.liveTab,
            onClick = { controller.switchChannelTab(false) },
            label = { Text("Videos", style = MaterialTheme.typography.labelSmall) },
          )
          FilterChip(
            selected = state.liveTab,
            onClick = { controller.switchChannelTab(true) },
            label = { Text("Live", style = MaterialTheme.typography.labelSmall) },
          )
        }
      }

      val heading = state.list.heading
      if (heading.isNotBlank() && !state.showDetail) {
        Text(
          text = heading,
          style = MaterialTheme.typography.titleSmall,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        )
      }

      // ---- body: detail replaces the list (no split pane)
      if (state.showDetail && state.detailItem != null) {
        TuiDetailPage(
          item = state.detailItem!!,
          recommended = state.recommended.items,
          isFavorite = controller.isFavorite(),
          thumbnailCache = thumbnailCache,
          showOriginal = showOriginal,
          onPlay = { controller.playDetail(onPlay) },
          onBack = controller::closeDetail,
          onChannel = controller::viewChannel,
          onToggleFavorite = controller::toggleFavorite,
          onOpenRecommended = { index -> controller.openDetail(index) },
        )
      } else {
        val listState = rememberLazyListState()
        // Infinite scroll: hit the bottom → auto load next page (no manual button tap).
        LaunchedEffect(listState, state.hasContinuation, state.list.items.size) {
          snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { lastVisible ->
              val total = listState.layoutInfo.totalItemsCount
              if (state.hasContinuation && !state.loadingMore && total > 0 && lastVisible >= total - 3) {
                controller.loadNextPage()
              }
            }
        }
        LazyColumn(state = listState, modifier = Modifier.weight(1f)) {
          val items =
            if (hideMembers) state.list.items.filter { !it.isMembersOnly } else state.list.items
          items(items, key = { "${it.kind.name}:${it.id}" }) { item ->
            TuiMediaRow(
              item = item,
              dimWatched = dimWatched && item.watched,
              showOriginal = showOriginal,
              thumbnailCache = thumbnailCache,
              onClick = {
                val index = state.list.items.indexOfFirst { it.id == item.id && it.kind == item.kind }
                if (item.kind == TuiItemKind.VIDEO) {
                  controller.openDetail(index)
                } else {
                  controller.activate(index, onPlay)
                }
              },
              onPlayDirect = { controller.activate(state.list.items.indexOfFirst { it.id == item.id && it.kind == item.kind }, onPlay) },
            )
          }
          if (state.hasContinuation) {
            item {
              // Auto-load footer: spinner while the next page fetches.
              if (state.loadingMore) {
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                  horizontalArrangement = Arrangement.Center,
                ) {
                  CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                }
              }
            }
          }
          if (state.isEmpty && !state.busy) {
            item {
              Text(
                text = state.status.ifBlank { "Tìm video, dán URL YouTube, hoặc mở Feed từ kênh yêu thích." },
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(16.dp),
              )
            }
          }
        }
      }

      // ---- status / error line
      if (state.busy || state.error != null) {
        Text(
          text = state.error ?: "Đang tải…",
          style = MaterialTheme.typography.labelSmall,
          color = if (state.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
        )
      }

      // ---- bottom navigation row: 3 equal-weight tabs spanning the full width
      Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
      ) {
        TuiBottomNavItem(
          label = "Yêu thích",
          icon = Icons.Filled.Favorite,
          onClick = controller::showFavorites,
          modifier = Modifier.weight(1f),
        )
        TuiBottomNavItem(
          label = "Feed",
          icon = Icons.Filled.Subscriptions,
          onClick = controller::showFeed,
          modifier = Modifier.weight(1f),
        )
        TuiBottomNavItem(
          label = "Lịch sử",
          icon = Icons.Filled.History,
          onClick = controller::showHistory,
          modifier = Modifier.weight(1f),
        )
      }
    }
  }
}

/** Bottom-nav tab: bigger touch target, icon over label, centered. */
@Composable
private fun TuiBottomNavItem(
  label: String,
  icon: ImageVector,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier = modifier.clickable(onClick = onClick).padding(vertical = 6.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.Center,
  ) {
    Icon(icon, contentDescription = label, modifier = Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
    Text(label, style = MaterialTheme.typography.labelMedium)
  }
}

/** Full-screen video detail — replaces the list entirely on a phone. */
@Composable
private fun TuiDetailPage(
  item: TuiMediaItem,
  recommended: List<TuiMediaItem>,
  isFavorite: Boolean,
  thumbnailCache: TuiThumbnailCache,
  showOriginal: Boolean,
  onPlay: () -> Unit,
  onBack: () -> Unit,
  onChannel: () -> Unit,
  onToggleFavorite: () -> Boolean,
  onOpenRecommended: (Int) -> Unit,
) {
  var expanded by remember { mutableStateOf(false) }

  LazyColumn(modifier = Modifier.fillMaxSize()) {
    item {
      Column(modifier = Modifier.fillMaxWidth()) {
        TuiThumb(
          url = item.thumbnailUrl,
          cache = thumbnailCache,
          modifier = Modifier
            .fillMaxWidth()
            .height(200.dp),
        )

        Row(
          verticalAlignment = Alignment.CenterVertically,
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp),
        ) {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to results")
          }
          Text(
            text = item.displayTitle(showOriginal),
            style = MaterialTheme.typography.titleMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
          )
        }

        Row(
          verticalAlignment = Alignment.CenterVertically,
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp),
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = item.author,
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.primary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.clickable(onClick = onChannel),
            )
            val meta = listOf(item.viewCountText, item.publishedText).filter { it.isNotBlank() }
            if (meta.isNotEmpty()) {
              Text(
                text = meta.joinToString("  ·  "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
          IconButton(onClick = { onToggleFavorite() }) {
            Icon(
              imageVector = if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
              contentDescription = "Toggle favorite",
              tint = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
          }
          IconButton(onClick = onPlay) {
            Icon(
              Icons.Filled.PlayArrow,
              contentDescription = "Play",
              tint = MaterialTheme.colorScheme.primary,
            )
          }
        }

        val description = item.displayDescription(showOriginal)
        if (description.isNotBlank()) {
          Text(
            text = if (expanded) description else description.take(220),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 12.dp, vertical = 6.dp)
              .clickable { expanded = !expanded },
          )
        }
        if (recommended.isNotEmpty()) {
          Text(
            text = "Video liên quan",
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
          )
        }
      }
    }

    items(recommended, key = { "rec:${it.id}" }) { rec ->
      val index = recommended.indexOf(rec)
      TuiMediaRow(
        item = rec,
        dimWatched = rec.watched,
        showOriginal = showOriginal,
        thumbnailCache = thumbnailCache,
        onClick = { onOpenRecommended(index) },
        onPlayDirect = { onOpenRecommended(index) },
      )
    }
  }
}

/** Compact list row: 96x54 thumbnail + two-line text — minimal vertical footprint for phones. */
@Composable
fun TuiMediaRow(
  item: TuiMediaItem,
  dimWatched: Boolean,
  showOriginal: Boolean,
  thumbnailCache: TuiThumbnailCache,
  onClick: () -> Unit,
  onPlayDirect: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Row(
    verticalAlignment = Alignment.CenterVertically,
    modifier = modifier
      .fillMaxWidth()
      .clickable(onClick = onClick)
      .padding(horizontal = 10.dp, vertical = 5.dp)
      .alpha(if (dimWatched) 0.55f else 1f),
  ) {
    Box(modifier = Modifier.size(width = 96.dp, height = 54.dp)) {
      TuiThumb(
        url = item.thumbnailUrl,
        cache = thumbnailCache,
        modifier = Modifier
          .fillMaxSize()
          .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(6.dp)),
      )
      if (item.durationText.isNotBlank()) {
        Text(
          text = item.durationText,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onPrimary,
          modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(2.dp),
        )
      }
    }
    Spacer(Modifier.width(8.dp))
    Column(modifier = Modifier.weight(1f)) {
      Text(
        text = item.displayTitle(showOriginal),
        style = MaterialTheme.typography.bodyMedium,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )
      val subtitle = listOf(item.author, item.freshnessText() ?: item.viewCountText)
        .filter { it.isNotBlank() }
        .joinToString("  ·  ")
      if (subtitle.isNotBlank()) {
        Text(
          text = subtitle,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
    IconButton(onClick = onPlayDirect, modifier = Modifier.size(32.dp)) {
      Icon(
        Icons.Filled.PlayArrow,
        contentDescription = "Play",
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(20.dp),
      )
    }
  }
}

@Composable
fun TuiThumb(
  url: String,
  cache: TuiThumbnailCache,
  modifier: Modifier = Modifier,
) {
  var bitmap by remember(url) { mutableStateOf<Bitmap?>(null) }
  LaunchedEffect(url) {
    bitmap = if (url.isBlank()) null else cache.load(url)
  }
  val current = bitmap
  if (current != null) {
    Image(
      bitmap = current.asImageBitmap(),
      contentDescription = null,
      contentScale = ContentScale.Crop,
      modifier = modifier,
    )
  } else {
    Box(modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant))
  }
}

@Composable
private fun PersonIcon() {
  Icon(Icons.Filled.Person, contentDescription = null)
}
