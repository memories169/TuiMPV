package dev.tuimpv.tuimpv.tuitube.innertube

import dev.tuimpv.tuimpv.tuitube.innertube.JsonAccess.arr
import dev.tuimpv.tuimpv.tuitube.innertube.JsonAccess.bool
import dev.tuimpv.tuimpv.tuitube.innertube.JsonAccess.bestThumbnailUrl
import dev.tuimpv.tuimpv.tuitube.innertube.JsonAccess.firstBrowseId
import dev.tuimpv.tuimpv.tuitube.innertube.JsonAccess.normalizeUrl
import dev.tuimpv.tuimpv.tuitube.innertube.JsonAccess.arrayPath
import dev.tuimpv.tuimpv.tuitube.innertube.JsonAccess.obj
import dev.tuimpv.tuimpv.tuitube.innertube.JsonAccess.path
import dev.tuimpv.tuimpv.tuitube.innertube.JsonAccess.str
import dev.tuimpv.tuimpv.tuitube.innertube.JsonAccess.textOf
import dev.tuimpv.tuimpv.tuitube.innertube.JsonAccess.videoThumbnail
import dev.tuimpv.tuimpv.tuitube.model.TuiItemKind
import dev.tuimpv.tuimpv.tuitube.model.TuiMediaItem
import dev.tuimpv.tuimpv.tuitube.model.TuiMediaList
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Port of TuiTube's InnerTube payload parsing (`src/innertube.c`), including both the legacy
 * renderers (`videoRenderer`, `playlistVideoRenderer`, …) and the newer `lockupViewModel` layout,
 * because YouTube serves either depending on the A/B bucket.
 *
 * Parsing never throws: unknown shapes simply yield fewer items, mirroring the defensive C code.
 */
@Suppress("TooManyFunctions")
object InnerTubeParser {
  private val VIEW_MARKERS = listOf("views", "watching", "waiting", "lượt xem", "đang xem", "subscribers")
  private val LIVE_VIEW_MARKERS = listOf("watching", "đang xem")
  private val PUBLISHED_MARKERS = listOf("ago", "streamed", "scheduled", "premiere", "trước", "công chiếu")
  private val DURATION_MARKER = Regex("^\\d{1,2}:\\d{2}(:\\d{2})?$")

  private val CONTAINER_TO_ITEMS: Map<String, String> =
    mapOf(
      "itemSectionRenderer" to "contents",
      "playlistVideoListRenderer" to "contents",
      "richShelfRenderer" to "contents",
      "gridRenderer" to "items",
      "verticalListRenderer" to "items",
      "expandedShelfContentsRenderer" to "items",
      "horizontalListRenderer" to "items",
      "reelshelfRenderer" to "contents",
    )

  data class ListResult(
    val items: List<TuiMediaItem>,
    val heading: String?,
    val continuationToken: String?,
    val sourceId: String?,
  )

  data class NextResult(
    val details: TuiMediaItem,
    val recommended: ListResult,
  )

  data class ResolveResult(
    val kind: TuiItemKind,
    val id: String,
    val preferLiveTab: Boolean,
  )

  // ---------------------------------------------------------------- entry points

  fun parseSearch(root: JsonElement): ListResult {
    val obj = root as? JsonObject ?: return emptyResult("Search Results")
    val primary = obj.path("contents", "twoColumnSearchResultsRenderer", "primaryContents")
    val acc = accumulate(primary)
    obj.path("contents", "twoColumnSearchResultsRenderer", "secondaryContents")?.let { acc.addAll(walk(it)) }
    acc.addAll(walkContinuationSources(obj))
    return acc.toResult(
      heading = "Search Results",
      sourceId = null,
      continuation = acc.continuation,
    )
  }

  fun parseBrowse(
    root: JsonElement,
    fallbackHeading: String?,
  ): ListResult {
    val obj = root as? JsonObject ?: return emptyResult(fallbackHeading ?: "Browse")
    val acc = accumulate(obj.obj("contents"))
    if (acc.items.isEmpty()) acc.addAll(walkContinuationSources(obj))
    val heading = browseTitle(obj) ?: fallbackHeading ?: "Browse"
    return acc.toResult(
      heading = heading,
      sourceId = channelHeadingId(obj) ?: acc.items.firstOrNull { it.kind == TuiItemKind.CHANNEL && it.id.startsWith("UC") }?.id,
      continuation = acc.continuation,
    )
  }

  fun parseNext(
    root: JsonElement,
    videoId: String,
  ): NextResult {
    val obj = root as? JsonObject ?: return NextResult(TuiMediaItem(id = videoId, detailsLoaded = true), emptyResult("Recommended"))

    var details = TuiMediaItem(kind = TuiItemKind.VIDEO, id = videoId)

    val results = obj.arrayPath("contents", "twoColumnWatchNextResults", "results", "contents")
    results?.forEach { node ->
      val nodeObj = node as? JsonObject ?: return@forEach
      nodeObj.obj("videoPrimaryInfoRenderer")?.let { details = details.mergedWith(parseVideoPrimary(it, videoId)) }
      nodeObj.obj("videoSecondaryInfoRenderer")?.let { details = details.mergedWith(parseVideoSecondary(it)) }
    }

    obj.arr("engagementPanels")?.forEach { panel ->
      val content = (panel as? JsonObject)?.obj("engagementPanelSectionListRenderer")?.obj("content") ?: return@forEach
      content.arr("items")?.forEach { item ->
        val body = (item as? JsonObject)?.obj("expandableVideoDescriptionBodyRenderer") ?: return@forEach
        val text = textOf(body.obj("attributedDescriptionBodyText")) ?: body.str("descriptionBodyText")
        if (!text.isNullOrBlank() && text.length > details.description.length) {
          details = details.copy(description = text.trim())
        }
      }
      content.obj("videoDescriptionHeaderRenderer")?.let { header -> details = details.mergedWith(parseDescriptionHeader(header)) }
      content.obj("videoDescriptionCompactedHeaderRenderer")?.arr("descriptionHead")?.forEach { head ->
        val header = (head as? JsonObject)?.obj("videoDescriptionHeaderRenderer") ?: return@forEach
        details = details.mergedWith(parseDescriptionHeader(header))
      }
    }

    val secondary = obj.path("contents", "twoColumnWatchNextResults", "secondaryResults", "secondaryResults")
    val recommended = accumulate(secondary?.arr("results")).let { acc ->
      acc.addAll(walkContinuationSources(obj))
      acc.toResult(heading = "Recommended", sourceId = null, continuation = acc.continuation)
    }

    details = details.copy(id = videoId, detailsLoaded = true)
    if (details.thumbnailUrl.isBlank()) details = details.copy(thumbnailUrl = videoThumbnail(videoId))
    return NextResult(details = details, recommended = recommended)
  }

  fun parseResolve(root: JsonElement): ResolveResult? {
    val obj = root as? JsonObject ?: return null
    val endpoints = obj.arr("endpoint") ?: obj.obj("endpoint")?.let { JsonArray(listOf(it)) }
    endpoints?.forEach { endpoint ->
      val endpointObj = endpoint as? JsonObject ?: return@forEach
      val browse = endpointObj.obj("browseEndpoint")
      val browseId = browse?.str("browseId")
      if (!browseId.isNullOrBlank()) {
        val live = InnerTubeParams.isLiveTabParams(browse.str("params"))
        return if (browseId.startsWith("VL")) {
          ResolveResult(TuiItemKind.PLAYLIST, browseId.removePrefix("VL"), live)
        } else {
          ResolveResult(TuiItemKind.CHANNEL, browseId, live)
        }
      }
      endpointObj.obj("watchEndpoint")?.str("videoId")?.let {
        return ResolveResult(TuiItemKind.VIDEO, it, false)
      }
    }

    return firstBrowseId(obj.obj("endpoint"))?.let { browseId ->
      if (browseId.startsWith("VL")) {
        ResolveResult(TuiItemKind.PLAYLIST, browseId.removePrefix("VL"), false)
      } else {
        ResolveResult(TuiItemKind.CHANNEL, browseId, false)
      }
    }
  }

  /** `videoDetails.title` + `shortDescription` from the InnerTube `player` endpoint. */
  fun parsePlayerMetadata(root: JsonElement): Pair<String, String>? {
    val obj = root as? JsonObject ?: return null
    val details = obj.obj("videoDetails") ?: return null
    val title = details.str("title") ?: return null
    return title to (details.str("shortDescription") ?: "")
  }

  fun parseOembedTitle(root: JsonElement): String? = (root as? JsonObject)?.str("title")

  // ---------------------------------------------------------------- items

  private class Acc {
    val items = ArrayList<TuiMediaItem>()
    var continuation: String? = null

    fun addAll(more: Acc) {
      items.addAll(more.items)
      if (continuation == null) continuation = more.continuation
    }

    fun toResult(
      heading: String,
      sourceId: String?,
      continuation: String?,
    ): ListResult =
      ListResult(
        items = items.toList(),
        heading = heading,
        continuationToken = continuation,
        sourceId = sourceId,
      )
  }

  private fun emptyResult(heading: String): ListResult = ListResult(emptyList(), heading, null, null)

  private fun accumulate(element: JsonElement?): Acc {
    val acc = Acc()
    walkInto(element, acc, 0)
    return acc
  }

  private fun walk(element: JsonElement?): Acc = accumulate(element)

  private fun walkInto(
    element: JsonElement?,
    acc: Acc,
    depth: Int,
  ) {
    if (element == null || depth > 14) return
    when (element) {
      is JsonArray -> element.forEach { walkInto(it, acc, depth + 1) }
      is JsonObject -> walkObject(element, acc, depth)
      else -> {}
    }
  }

  private fun walkObject(
    obj: JsonObject,
    acc: Acc,
    depth: Int,
  ) {
    obj.obj("richItemRenderer")?.let { walkInto(it.obj("content"), acc, depth + 1); return }
    obj.obj("richSectionRenderer")?.let { walkInto(it.obj("content"), acc, depth + 1); return }
    obj.obj("shelfRenderer")?.let { walkInto(it.obj("content"), acc, depth + 1); return }
    obj.obj("collapsibleCard")?.let { walkInto(it.obj("content"), acc, depth + 1); return }

    CONTAINER_TO_ITEMS.forEach { (renderer, itemsKey) ->
      obj.obj(renderer)?.let { container ->
        walkInto(container.arr(itemsKey), acc, depth + 1)
        return
      }
    }

    // Search results (and some browse pages) wrap items in sectionListRenderer.contents.
    obj.obj("sectionListRenderer")?.let { walkInto(it.arr("contents"), acc, depth + 1); return }

    obj.obj("continuationItemRenderer")?.let {
      acc.continuation = continuationToken(it) ?: acc.continuation
      return
    }

    // Search result artist/official channel card → a tappable CHANNEL row (PC parity).
    obj.obj("officialCardViewModel")?.let { acc.items.add(parseOfficialCard(it)); return }
    obj.obj("videoRenderer")?.let { acc.items.add(parseVideo(it)); return }
    obj.obj("channelRenderer")?.let { acc.items.add(parseChannel(it)); return }
    obj.obj("playlistRenderer")?.let { acc.items.add(parsePlaylist(it)); return }
    obj.obj("playlistVideoRenderer")?.let { acc.items.add(parsePlaylistVideo(it)); return }
    obj.obj("lockupViewModel")?.let { acc.items.add(parseLockup(it)); return }
    obj.obj("compactVideoRenderer")?.let { acc.items.add(parseVideo(it)); return }
    obj.obj("reelItemRenderer")?.let { acc.items.add(parseShorts(it)); return }
    obj.obj("shortsLockupViewModel")?.let { acc.items.add(parseShorts(it)); return }

    // richGridRenderer = channel Videos-tab grid; without it channel pages yield nothing.
    listOf("contents", "items", "results", "richItems", "continuationItems", "tabs", "tabRenderer", "richGridRenderer", "content")
      .forEach { key ->
        obj.arr(key)?.let { walkInto(it, acc, depth + 1) }
        obj.obj(key)?.let { walkInto(it, acc, depth + 1) }
      }
  }

  private fun parseVideo(obj: JsonObject): TuiMediaItem {
    val id = obj.str("videoId") ?: return TuiMediaItem()
    var item = TuiMediaItem(kind = TuiItemKind.VIDEO, id = id, title = textOf(obj.obj("title")) ?: "")

    val authorBrowse = firstBrowseId(obj.obj("ownerText")) ?: firstBrowseId(obj.obj("longBylineText")) ?: firstBrowseId(obj.obj("shortBylineText"))
    val authorName =
      textOf(obj.obj("ownerText"))
        ?: textOf(obj.obj("longBylineText"))
        ?: textOf(obj.obj("shortBylineText"))
        ?: ""
    item = item.copy(author = authorName, authorId = authorBrowse ?: "")

    var duration = textOf(obj.obj("lengthText")) ?: ""
    val overlays = parseThumbnailOverlays(obj)
    when {
      overlays.live -> {
        item = item.copy(isLive = true)
        duration = "LIVE"
      }

      overlays.upcoming -> duration = "UPCOMING"
      overlays.duration.isNotBlank() -> duration = overlays.duration
    }
    item = item.copy(durationText = duration)

    val views = textOf(obj.obj("shortViewCountText")) ?: textOf(obj.obj("viewCountText"))
    if (!views.isNullOrBlank()) {
      item =
        if (LIVE_VIEW_MARKERS.any { views.contains(it, ignoreCase = true) }) {
          item.copy(viewCountText = views, isLive = true, durationText = "LIVE")
        } else {
          item.copy(viewCountText = views)
        }
    }

    textOf(obj.obj("publishedTimeText"))?.let { item = item.copy(publishedText = it) }
    if (hasMembersBadge(obj.arr("badges"))) item = item.copy(isMembersOnly = true)
    if (hasLiveBadge(obj.arr("ownerBadges")) || hasLiveBadge(obj.arr("badges"))) {
      item = item.copy(isLive = true, durationText = item.durationText.ifBlank { "LIVE" })
    }

    val description =
      textOf(obj.obj("descriptionSnippet"))
        ?: obj.arr("detailedMetadataSnippets")
          ?.firstOrNull()
          ?.let { (it as? JsonObject)?.obj("snippetText") }
          ?.let { textOf(it) }
    if (!description.isNullOrBlank()) item = item.copy(description = description)

    return item.copy(thumbnailUrl = videoThumbnail(id))
  }

  private fun parsePlaylistVideo(obj: JsonObject): TuiMediaItem {
    val id = obj.str("videoId") ?: return TuiMediaItem()
    var item =
      TuiMediaItem(
        kind = TuiItemKind.VIDEO,
        id = id,
        title = textOf(obj.obj("title")) ?: "",
        durationText = textOf(obj.obj("lengthText")) ?: "",
      )
    if (parseThumbnailOverlays(obj).live) item = item.copy(isLive = true, durationText = "LIVE")
    return item.copy(thumbnailUrl = videoThumbnail(id))
  }

  private fun parseChannel(obj: JsonObject): TuiMediaItem {
    val id = obj.str("channelId") ?: firstBrowseId(obj) ?: return TuiMediaItem()
    return TuiMediaItem(
      kind = TuiItemKind.CHANNEL,
      id = id,
      title = textOf(obj.obj("title")) ?: "",
      viewCountText = textOf(obj.obj("subscriberCountText")) ?: "",
      description = textOf(obj.obj("descriptionSnippet")) ?: "",
      thumbnailUrl = bestThumbnailUrl(obj) ?: "",
    )
  }

  private fun parsePlaylist(obj: JsonObject): TuiMediaItem {
    val id = obj.str("playlistId") ?: return TuiMediaItem()
    return TuiMediaItem(
      kind = TuiItemKind.PLAYLIST,
      id = id,
      title = textOf(obj.obj("title")) ?: "",
      durationText = textOf(obj.obj("videoCountText")) ?: "",
      viewCountText = textOf(obj.obj("ownerText")) ?: "",
      thumbnailUrl = bestThumbnailUrl(obj) ?: "",
    )
  }

  private fun parseShorts(obj: JsonObject): TuiMediaItem {
    val id = obj.str("videoId") ?: return TuiMediaItem()
    return TuiMediaItem(
      kind = TuiItemKind.VIDEO,
      id = id,
      title = textOf(obj.obj("headline")) ?: textOf(obj.obj("title")) ?: "",
      author = textOf(obj.obj("byline")) ?: "",
      durationText = "SHORTS",
      thumbnailUrl = videoThumbnail(id),
    )
  }

  private fun parseVideoPrimary(
    obj: JsonObject,
    videoId: String,
  ): TuiMediaItem {
    var item = TuiMediaItem(kind = TuiItemKind.VIDEO, id = videoId, title = textOf(obj.obj("title")) ?: "")
    textOf(obj.obj("dateText"))?.let { item = item.copy(publishedText = it) }
    textOf(obj.obj("relativeDateText"))?.let { if (item.publishedText.isBlank()) item = item.copy(publishedText = it) }

    val viewRenderer = obj.obj("viewCount")?.obj("videoViewCountRenderer")
    if (viewRenderer != null) {
      val parts = listOfNotNull(textOf(viewRenderer.obj("viewCount")), textOf(viewRenderer.obj("extraShortViewCount")))
      if (parts.isNotEmpty()) item = item.copy(viewCountText = parts.joinToString("  "))
      if (viewRenderer.bool("isLive") == true) item = item.copy(isLive = true, durationText = "LIVE")
    }
    return item
  }

  private fun parseVideoSecondary(obj: JsonObject): TuiMediaItem {
    var item = TuiMediaItem(kind = TuiItemKind.VIDEO)
    val description = textOf(obj.obj("attributedDescription")) ?: obj.str("description")
    if (!description.isNullOrBlank()) item = item.copy(description = description)

    val owner = obj.obj("owner")?.obj("videoOwnerRenderer")
    val author = textOf(owner?.obj("title"))
    if (!author.isNullOrBlank()) item = item.copy(author = author)
    val browseId = firstBrowseId(owner?.obj("title")) ?: firstBrowseId(owner)
    if (!browseId.isNullOrBlank()) item = item.copy(authorId = browseId)
    return item
  }

  private fun parseDescriptionHeader(header: JsonObject): TuiMediaItem {
    var item = TuiMediaItem(kind = TuiItemKind.VIDEO)
    textOf(header.obj("title"))?.let { item = item.copy(title = it) }
    header.str("channel")?.let { item = item.copy(author = it) }
    firstBrowseId(header.obj("channelNavigationEndpoint"))?.let { item = item.copy(authorId = it) }
    header.str("publishDate")?.let { item = item.copy(publishedText = it) }
    header.str("views")?.let { item = item.copy(viewCountText = it) }
    return item
  }

  // ---------------------------------------------------------------- lockupViewModel

  /** Search official artist/channel card: header.pageHeaderViewModel.title + onTap browseId. */
  private fun parseOfficialCard(obj: JsonObject): TuiMediaItem {
    val tap =
      obj
        .path("header", "pageHeaderViewModel", "title", "dynamicTextViewModel", "rendererContext", "commandContext", "onTap")
        ?.obj("innertubeCommand")
        ?: obj.path("header", "pageHeaderViewModel", "image", "contentPreviewImageViewModel", "rendererContext", "commandContext", "onTap")
          ?.obj("innertubeCommand")
    val channelId = tap?.obj("browseEndpoint")?.str("browseId") ?: return TuiMediaItem()
    val title =
      obj
        .path("header", "pageHeaderViewModel", "title", "dynamicTextViewModel", "text")
        ?.let { textOf(it) }
        ?: ""
    return TuiMediaItem(
      kind = TuiItemKind.CHANNEL,
      id = channelId,
      title = title,
      author = title,
      authorId = channelId,
    )
  }

  private fun parseLockup(obj: JsonObject): TuiMediaItem {
    val contentType = obj.str("contentType") ?: ""
    var id = obj.str("contentId") ?: ""

    val onTap =
      obj.path("rendererContext", "commandContext", "onTap")?.obj("innertubeCommand")
        ?: obj.path("content", "rendererContext", "commandContext", "onTap")?.obj("innertubeCommand")

    val watchId = onTap?.obj("watchEndpoint")?.str("videoId")
    val browseId = onTap?.obj("browseEndpoint")?.str("browseId")

    val kind =
      when {
        contentType == "LOCKUP_CONTENT_TYPE_PLAYLIST" || contentType == "LOCKUP_CONTENT_TYPE_PODCAST" -> TuiItemKind.PLAYLIST
        contentType == "LOCKUP_CONTENT_TYPE_CHANNEL" -> TuiItemKind.CHANNEL
        watchId != null -> TuiItemKind.VIDEO
        browseId != null && browseId.startsWith("VL") -> TuiItemKind.PLAYLIST
        browseId != null -> TuiItemKind.CHANNEL
        else -> TuiItemKind.VIDEO
      }

    val resolvedId =
      when {
        id.isNotBlank() -> id
        kind == TuiItemKind.PLAYLIST -> browseId?.removePrefix("VL") ?: ""
        kind == TuiItemKind.CHANNEL -> browseId ?: ""
        else -> watchId ?: ""
      }

    var item = TuiMediaItem(kind = kind, id = resolvedId)

    val lockupMetadata = obj.obj("metadata")?.obj("lockupMetadataViewModel")
    item = item.copy(title = textOf(lockupMetadata?.obj("title")) ?: "")

    if (hasMembersBadge(lockupMetadata?.arr("badges"))) item = item.copy(isMembersOnly = true)

    val imageAuthorId =
      obj.path("contentImage", "decoratedAvatarViewModel", "rendererContext", "commandContext", "onTap")
        ?.obj("innertubeCommand")
        ?.obj("browseEndpoint")
        ?.str("browseId")
    if (imageAuthorId != null && imageAuthorId.startsWith("UC")) item = item.copy(authorId = imageAuthorId)

    item = classifyLockupMetadata(item, lockupMetadata)
    item = applyLockupThumbnails(obj, item)

    if (item.isLive) item = item.copy(durationText = "LIVE")
    if (kind == TuiItemKind.VIDEO && item.thumbnailUrl.isBlank()) item = item.copy(thumbnailUrl = videoThumbnail(resolvedId))
    return item
  }

  private enum class MetadataPart {
    VIEWS,
    PUBLISHED,
    DURATION,
    AUTHOR,
    OTHER,
  }

  private fun classifyLockupMetadata(
    start: TuiMediaItem,
    lockupMetadata: JsonObject?,
  ): TuiMediaItem {
    var item = start
    lockupMetadata
      ?.obj("metadata")
      ?.obj("contentMetadataViewModel")
      ?.arr("metadataRows")
      ?.forEach { row ->
        val rowObj = row as? JsonObject ?: return@forEach

        rowObj.arr("badges")?.let { badges ->
          if (hasMembersBadge(badges)) item = item.copy(isMembersOnly = true)
          if (hasLiveBadge(badges)) item = item.copy(isLive = true)
        }

        rowObj.arr("metadataParts")?.forEach { part ->
          val partObj = part as? JsonObject ?: return@forEach
          val text = textOf(partObj.obj("text")) ?: partObj.str("text") ?: return@forEach

          val commandBrowseId =
            partObj
              .arrayPath("text", "commandRuns")
              ?.firstOrNull()
              ?.let { (it as? JsonObject)?.obj("onTap")?.obj("innertubeCommand")?.obj("browseEndpoint")?.str("browseId") }
          if (commandBrowseId != null && commandBrowseId.startsWith("UC")) {
            item = item.copy(author = text, authorId = commandBrowseId)
            return@forEach
          }

          when (classifyPart(text)) {
            MetadataPart.VIEWS -> {
              if (item.viewCountText.isBlank()) item = item.copy(viewCountText = text)
              if (LIVE_VIEW_MARKERS.any { text.contains(it, ignoreCase = true) }) item = item.copy(isLive = true)
            }

            MetadataPart.PUBLISHED -> if (item.publishedText.isBlank()) item = item.copy(publishedText = text)
            MetadataPart.DURATION -> if (item.durationText.isBlank()) item = item.copy(durationText = text)
            MetadataPart.AUTHOR -> if (item.author.isBlank()) item = item.copy(author = text)
            MetadataPart.OTHER -> if (item.author.isBlank() && text.length < 60) item = item.copy(author = text)
          }
        }
      }
    return item
  }

  private fun classifyPart(text: String): MetadataPart {
    val lower = text.lowercase()
    if (VIEW_MARKERS.any { lower.contains(it) }) return MetadataPart.VIEWS
    if (PUBLISHED_MARKERS.any { lower.contains(it) }) return MetadataPart.PUBLISHED
    if (DURATION_MARKER.matches(lower.trim())) return MetadataPart.DURATION
    if (lower.startsWith("@")) return MetadataPart.AUTHOR
    return MetadataPart.OTHER
  }

  private fun applyLockupThumbnails(
    obj: JsonObject,
    start: TuiMediaItem,
  ): TuiMediaItem {
    var item = start
    val contentImage = obj.obj("contentImage")

    val url =
      contentImage
        ?.obj("thumbnailViewModel")
        ?.obj("image")
        ?.arr("sources")
        ?.mapNotNull { (it as? JsonObject)?.str("url") }
        ?.maxByOrNull { it.length }
        ?: contentImage
          ?.path("collectionThumbnailViewModel", "primaryThumbnail", "thumbnailViewModel", "image")
          ?.arr("sources")
          ?.mapNotNull { (it as? JsonObject)?.str("url") }
          ?.firstOrNull()
    if (!url.isNullOrBlank() && item.thumbnailUrl.isBlank()) item = item.copy(thumbnailUrl = normalizeUrl(url))

    contentImage?.arr("overlays")?.forEach { overlay ->
      val overlayObj = overlay as? JsonObject ?: return@forEach
      val badges =
        overlayObj.obj("thumbnailBottomOverlayViewModel")?.arr("badges")
          ?: overlayObj.obj("thumbnailOverlayBadgeViewModel")?.arr("thumbnailBadges")
      badges?.forEach { badge ->
        val badgeObj = badge as? JsonObject ?: return@forEach
        val style = badgeObj.str("badgeStyle") ?: ""
        val text = badgeText(badgeObj)
        when {
          style.contains("LIVE", ignoreCase = true) || text.equals("LIVE", ignoreCase = true) -> item = item.copy(isLive = true)
          style.contains("MEMBERS_ONLY", ignoreCase = true) -> item = item.copy(isMembersOnly = true)
          text.isNotBlank() && item.durationText.isBlank() -> item = item.copy(durationText = text)
        }
      }
    }
    return item
  }

  // ---------------------------------------------------------------- badges

  private data class OverlayResult(
    val live: Boolean,
    val upcoming: Boolean,
    val duration: String,
  )

  private fun parseThumbnailOverlays(obj: JsonObject): OverlayResult {
    var live = false
    var upcoming = false
    var duration = ""
    obj.arr("thumbnailOverlays")?.forEach { overlay ->
      val overlayObj = overlay as? JsonObject ?: return@forEach
      val status = overlayObj.obj("thumbnailOverlayTimeStatusRenderer") ?: return@forEach
      val style = status.str("style") ?: ""
      val text = textOf(status.obj("text")) ?: ""
      when {
        style.equals("LIVE", ignoreCase = true) -> live = true
        style.equals("UPCOMING", ignoreCase = true) -> upcoming = true
        text.isNotBlank() -> duration = text
      }
    }
    return OverlayResult(live, upcoming, duration)
  }

  private fun badgeText(badge: JsonObject): String {
    badge.str("text")?.let { return it }
    textOf(badge.obj("text"))?.let { return it }
    badge.str("label")?.let { return it }
    badge.path("accessibility", "accessibilityData")?.str("label")?.let { return it }
    badge.obj("metadataBadgeRenderer")?.let { return badgeText(it) }
    return ""
  }

  private fun hasMembersBadge(badges: JsonArray?): Boolean {
    if (badges == null) return false
    return badges.any { element ->
      val badge = element as? JsonObject ?: return@any false
      val style = (badge.str("style") ?: badge.str("badgeStyle") ?: "").uppercase()
      val label = badgeText(badge).lowercase()
      style.contains("MEMBERS_ONLY") || label.contains("members only") || label.contains("hội viên") ||
        (badge.str("tooltip")?.lowercase()?.contains("members only") == true)
    }
  }

  private fun hasLiveBadge(badges: JsonArray?): Boolean {
    if (badges == null) return false
    return badges.any { element ->
      val badge = element as? JsonObject ?: return@any false
      val style = (badge.str("style") ?: badge.str("badgeStyle") ?: "").uppercase()
      val label = badgeText(badge).uppercase()
      style.contains("LIVE") || label == "LIVE" || label == "TRỰC TIẾP"
    }
  }

  // ---------------------------------------------------------------- continuation + headings

  private fun continuationToken(cont: JsonObject): String? {
    cont.path("continuationEndpoint", "continuationCommand")?.str("token")?.let { return it }
    cont.path("button", "buttonViewModel")?.arr("inlineCommand")?.forEach { command ->
      val obj = command as? JsonObject ?: return@forEach
      obj.obj("continuationCommand")?.str("token")?.let { return it }
      obj.obj("command")?.obj("continuationCommand")?.str("token")?.let { return it }
    }
    cont.arr("continuations")?.firstOrNull()?.let { (it as? JsonObject)?.obj("nextContinuationData")?.str("continuation") }
      ?.let { return it }
    return null
  }

  private fun walkContinuationSources(root: JsonObject): Acc {
    val acc = Acc()
    root.obj("continuationContents")?.let { cont ->
      listOf(
        "sectionListContinuation" to "continuationItems",
        "itemSectionContinuation" to "continuationItems",
        "playlistVideoListContinuation" to "continuationItems",
        "richGridContinuation" to "continuationItems",
        "gridContinuation" to "items",
      ).forEach { (renderer, key) ->
        cont.obj(renderer)?.arr(key)?.let { walkInto(it, acc, 1) }
      }
    }

    listOf("onResponseReceivedCommands", "onResponseReceivedActions", "onResponseReceivedEndpoints").forEach { key ->
      root.arr(key)?.forEach { entry ->
        val entryObj = entry as? JsonObject ?: return@forEach
        val actionItems = ArrayList<JsonElement>()
        entryObj.arr("appendContinuationItemsAction")?.let { actions ->
          actions.forEach { action -> collectContinuationItems(action as? JsonObject, actionItems) }
        }
        entryObj.obj("appendContinuationItemsAction")?.let { collectContinuationItems(it, actionItems) }
        actionItems.forEach { walkInto(it, acc, 1) }
      }
    }
    return acc
  }

  private fun browseTitle(root: JsonObject): String? {
    val header = root.obj("header")
    header?.obj("c4TabbedHeaderRenderer")?.str("title")?.let { return it }
    header?.obj("pageHeaderRenderer")?.str("pageTitle")?.let { return it }
    header
      ?.path("pageHeaderRenderer", "content", "pageHeaderViewModel", "title")
      ?.let { title -> (textOf(title) ?: textOf(title.obj("content")))?.let { return it } }
    header?.obj("playlistHeaderRenderer")?.let { textOf(it.obj("title")) ?: it.str("title") }?.let { return it }
    root.path("metadata", "channelMetadataRenderer")?.str("title")?.let { return it }
    root.path("metadata", "playlistMetadataRenderer")?.str("title")?.let { return it }
    return null
  }

  private fun channelHeadingId(root: JsonObject): String? {
    root.obj("header")?.obj("c4TabbedHeaderRenderer")?.str("channelId")?.let { return it }
    root.path("metadata", "channelMetadataRenderer")?.str("externalId")?.let { return it }

    val metadata =
      root.path(
        "header",
        "pageHeaderRenderer",
        "content",
        "pageHeaderViewModel",
        "metadata",
        "contentMetadataViewModel",
      ) ?: return null

    metadata.arr("metadataRows")?.forEach { row ->
      val rowObj = row as? JsonObject ?: return@forEach
      rowObj.arr("metadataParts")?.forEach { part ->
        val partObj = part as? JsonObject ?: return@forEach
        val browseId =
          partObj
            .arrayPath("text", "commandRuns")
            ?.firstOrNull()
            ?.let { run ->
              (run as? JsonObject)
                ?.obj("onTap")
                ?.obj("innertubeCommand")
                ?.obj("browseEndpoint")
                ?.str("browseId")
            }
        if (browseId != null && browseId.startsWith("UC")) return browseId
      }
    }
    return null
  }

  /** Continuation payloads may put the items under `continuationItems` or `items`. */
  private fun collectContinuationItems(
    action: JsonObject?,
    out: MutableList<JsonElement>,
  ) {
    action ?: return
    action.arr("continuationItems")?.let { out.addAll(it) }
    action.arr("items")?.let { out.addAll(it) }
    action.obj("continuationItems")?.let { out.addAll(it.arr("continuationItems") ?: JsonArray(emptyList())) }
  }
}
