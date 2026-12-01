package app.marlboroadvance.mpvex.tuitube.innertube

import app.marlboroadvance.mpvex.tuitube.model.TuiItemKind

/**
 * Port of `innertube_parse_input_url` (TuiTube innertube.c:156-288): recognises watch/shorts/live/
 * embed/playlist/channel/handle inputs so a pasted URL is treated as a link, not a search query.
 */
sealed class ParsedYouTubeUrl {
  data class Video(val id: String) : ParsedYouTubeUrl()

  data class Playlist(val id: String) : ParsedYouTubeUrl()

  data class Channel(val id: String, val preferLiveTab: Boolean) : ParsedYouTubeUrl()

  data class Handle(val handle: String, val preferLiveTab: Boolean) : ParsedYouTubeUrl()
}

object YouTubeUrlParser {
  private val VIDEO_ID = Regex("^[A-Za-z0-9_-]{6,63}$")

  fun parse(input: String): ParsedYouTubeUrl? {
    var text = input.trim()
    if (text.isBlank()) return null

    text = text.removePrefix("https://").removePrefix("http://").removePrefix("www.").removePrefix("m.").removePrefix("music.")
    if (text.isBlank()) return null

    if (!text.contains('.')) return null

    val (hostAndPath, _) = text.split('#', limit = 2).let { it[0] to (it.getOrNull(1) ?: "") }
    val pathPart = hostAndPath.substringAfter('/', "")
    val host = hostAndPath.substringBefore('/')
    val query = pathPart.substringAfter('?', "")
    val cleanPath = pathPart.substringBefore('?')

    // youtu.be/<id>
    if (host == "youtu.be") {
      val id = cleanPath.trimStart('/').substringBefore('/')
      if (isVideoId(id)) return ParsedYouTubeUrl.Video(id)
    }

    // @handle (optionally /streams or /live)
    val handleMatch = Regex("^@([A-Za-z0-9_.@-]{2,60})").find(cleanPath.trimStart('/'))
    if (handleMatch != null) {
      val tail = cleanPath.trimStart('/').substring(handleMatch.range.last + 1)
      return ParsedYouTubeUrl.Handle(handleMatch.groupValues[1], isLiveTabTail(tail))
    }

    if (host != "youtube.com") return null

    val segments = cleanPath.trim('/').split('/').filter { it.isNotBlank() }
    if (segments.isEmpty()) return null

    when (segments[0]) {
      "watch" -> {
        val id = queryValue(query, "v")
        if (id != null && isVideoId(id)) return ParsedYouTubeUrl.Video(id)
      }

      "shorts", "live", "embed", "v" -> {
        val id = segments.getOrNull(1)
        if (id != null && isVideoId(id)) return ParsedYouTubeUrl.Video(id)
      }

      "playlist" -> {
        val id = queryValue(query, "list")
        if (id != null && !id.equals("WL") && !id.equals("LL")) return ParsedYouTubeUrl.Playlist(id)
      }

      "channel", "c", "user" -> {
        val id = segments.getOrNull(1)
        if (!id.isNullOrBlank()) {
          val tail = segments.drop(2).joinToString("/")
          return ParsedYouTubeUrl.Channel(id, preferLiveTab = isLiveTabTail(tail) || tail.equals("live", true))
        }
      }
    }

    return null
  }

  private fun isLiveTabTail(tail: String): Boolean =
    tail.equals("streams", ignoreCase = true) || tail.equals("live", ignoreCase = true) ||
      tail.startsWith("streams", ignoreCase = true)

  private fun queryValue(
    query: String,
    key: String,
  ): String? {
    if (query.isBlank()) return null
    return query
      .split('&')
      .mapNotNull { pair ->
        val parts = pair.split('=', limit = 2)
        if (parts.size == 2 && parts[0] == key) parts[1] else null
      }.firstOrNull()
  }

  fun isVideoId(id: String): Boolean = VIDEO_ID.matches(id)

  /** browseId convention: playlists are browsed as "VL" + id (app.c:522). */
  fun playlistBrowseId(id: String): String = if (id.startsWith("VL")) id else "VL$id"

  fun kindOf(parsed: ParsedYouTubeUrl): TuiItemKind =
    when (parsed) {
      is ParsedYouTubeUrl.Video -> TuiItemKind.VIDEO
      is ParsedYouTubeUrl.Playlist -> TuiItemKind.PLAYLIST
      is ParsedYouTubeUrl.Channel -> TuiItemKind.CHANNEL
      is ParsedYouTubeUrl.Handle -> TuiItemKind.CHANNEL
    }
}
