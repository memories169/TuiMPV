package app.marlboroadvance.mpvex.tuitube.innertube

import app.marlboroadvance.mpvex.tuitube.model.TuiItemKind
import app.marlboroadvance.mpvex.tuitube.model.TuiMediaItem
import java.time.Instant
import java.time.format.DateTimeParseException
import java.util.regex.Pattern

/**
 * Port of TuiTube's Atom feed parser (`innertube_parse_feed`, innertube.c:1693-1820) and age filter
 * (`innertube_filter_and_sort_feed`, innertube.c:1821-1854).
 *
 * The RSS/Atom feed (`https://www.youtube.com/feeds/videos.xml?channel_id=…`) is the cheapest way to
 * build a subscription feed: no InnerTube POST, no pagination, and it carries exact publish times.
 */
object RssFeed {
  private val ENTRY = Pattern.compile("<entry>(.*?)</entry>", Pattern.DOTALL)
  private val VIDEO_ID = Pattern.compile("<yt:videoId>(.*?)</yt:videoId>")
  private val CHANNEL_ID = Pattern.compile("<yt:channelId>(.*?)</yt:channelId>")
  private val TITLE = Pattern.compile("<title>(.*?)</title>", Pattern.DOTALL)
  private val NAME = Pattern.compile("<name>(.*?)</name>")
  private val DESCRIPTION = Pattern.compile("<media:description>(.*?)</media:description>", Pattern.DOTALL)
  private val PUBLISHED = Pattern.compile("<published>(.*?)</published>")
  private val THUMBNAIL = Pattern.compile("<media:thumbnail url=\"([^\"]+)\"")
  private val VIEWS = Pattern.compile("views=\"([0-9]+)\"")

  private val AGE = Pattern.compile("^\\s*(\\d+)\\s*(hour|day|week|month|year)s?\\s*$", Pattern.CASE_INSENSITIVE)

  /** `tt_parse_age_seconds` (util.c:337-375): month = 30 days, year = 365 days. */
  fun parseAgeSeconds(spec: String): Long {
    val matcher = AGE.matcher(spec.trim())
    if (!matcher.matches()) return 30L * 24 * 3600
    val amount = matcher.group(1).toLongOrNull() ?: return 30L * 24 * 3600
    val unit =
      when (matcher.group(2).lowercase()) {
        "hour" -> 3600L
        "day" -> 86_400L
        "week" -> 7 * 86_400L
        "month" -> 30 * 86_400L
        "year" -> 365 * 86_400L
        else -> 30 * 86_400L
      }
    return amount * unit
  }

  suspend fun fetch(
    client: InnerTubeClient,
    channelId: String,
    limitPerChannel: Int,
    maxAgeSeconds: Long,
  ): List<TuiMediaItem> {
    val xml = client.fetchText("https://www.youtube.com/feeds/videos.xml?channel_id=$channelId") ?: return emptyList()
    val now = System.currentTimeMillis() / 1000L
    val items = ArrayList<TuiMediaItem>()
    val seen = HashSet<String>()

    val matcher = ENTRY.matcher(xml)
    while (matcher.find()) {
      val block = matcher.group(1)
      val videoId = group(VIDEO_ID, block) ?: continue
      if (!seen.add(videoId)) continue

      val publishedEpoch = group(PUBLISHED, block)?.let { parseIso(it) } ?: 0L
      if (publishedEpoch > 0 && publishedEpoch < now - maxAgeSeconds) continue

      val views = group(VIEWS, block)?.toLongOrNull()
      val thumbnail = group(THUMBNAIL, block)

      items.add(
        TuiMediaItem(
          kind = TuiItemKind.VIDEO,
          id = videoId,
          title = unescape(group(TITLE, block) ?: ""),
          author = unescape(group(NAME, block) ?: ""),
          authorId = group(CHANNEL_ID, block) ?: channelId,
          description = unescape(group(DESCRIPTION, block) ?: ""),
          thumbnailUrl = thumbnail ?: JsonAccess.videoThumbnail(videoId),
          publishedEpoch = publishedEpoch,
          publishedText = displayDate(publishedEpoch),
          viewCountText = views?.let { "$it views" } ?: "",
        ),
      )
      if (items.size >= limitPerChannel) break
    }

    return items.sortedByDescending { it.publishedEpoch }
  }

  private fun group(
    pattern: Pattern,
    text: String,
  ): String? {
    val matcher = pattern.matcher(text)
    return if (matcher.find()) matcher.group(1) else null
  }

  private fun parseIso(value: String): Long? =
    try {
      Instant.parse(value.trim()).epochSecond
    } catch (_: DateTimeParseException) {
      null
    } catch (_: IllegalArgumentException) {
      null
    }

  /** Trimmed to `YYYY-MM-DD HH:MM`, as TuiTube renders feed dates. */
  private fun displayDate(epoch: Long): String {
    if (epoch <= 0) return ""
    val instant = Instant.ofEpochSecond(epoch)
    return instant.toString().replace('T', ' ').substring(0, 16)
  }

  private fun unescape(text: String): String =
    text
      .replace("&lt;", "<")
      .replace("&gt;", ">")
      .replace("&quot;", "\"")
      .replace("&apos;", "'")
      .replace("&#39;", "'")
      .replace("&amp;", "&")
      .trim()
}
