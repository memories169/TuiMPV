package app.marlboroadvance.mpvex.tuitube.player

/**
 * Port of `player_map_video_format` (TuiTube src/player.c:111-161): a friendly label such as
 * `1080p60av1` becomes a yt-dlp format selector. Selectors that already contain `[` or `/` are
 * passed through untouched.
 */
object TuiFormatMapper {
  data class Request(
    val height: Long,
    val fps: Int,
    val codec: String,
  )

  fun parse(spec: String?): Request {
    val fmt = if (spec.isNullOrBlank()) DEFAULT_FORMAT else spec.trim()
    if (fmt.contains('[') || fmt.contains('/')) return Request(1080, 60, "avc1")

    var height = fmt.takeWhile { it.isDigit() }.toLongOrNull() ?: 0L
    var rest = fmt.substring(height.toString().length)
    if (height <= 0 || height > 8640) {
      height = 1080
      rest = ""
    }

    if (rest.startsWith("p", true)) rest = rest.substring(1)
    var fps = 30
    when {
      rest.startsWith("60") -> {
        fps = 60
        rest = rest.substring(2)
      }

      rest.startsWith("_60") -> {
        fps = 60
        rest = rest.substring(3)
      }
    }

    val lower = rest.lowercase()
    val codec =
      when {
        lower.contains("av1") -> "av01"
        lower.contains("vp9") -> "vp9"
        else -> "avc1"
      }
    return Request(height, fps, codec)
  }

  /**
   * @param allCodecs when true the codec preference is dropped (TuiTube `all_codecs`).
   * @param allowHdr when false `[dynamic_range!=HDR]` is appended (TuiTube `allow_hdr`).
   */
  fun selectorFor(
    spec: String?,
    allCodecs: Boolean = false,
    allowHdr: Boolean = false,
  ): String {
    val fmt = if (spec.isNullOrBlank()) DEFAULT_FORMAT else spec.trim()
    if (fmt.contains('[') || fmt.contains('/')) return fmt

    val req = parse(spec)
    val hdrFilter = if (allowHdr) "" else "[dynamic_range!=HDR]"

    return if (allCodecs) {
      "bestvideo[height<=${req.height}][fps<=${req.fps}]$hdrFilter+bestaudio/best[height<=${req.height}]/best"
    } else {
      "bestvideo[height<=${req.height}][fps<=${req.fps}]$hdrFilter[vcodec^=${req.codec}]" +
        "+bestvideo[height<=${req.height}][fps<=${req.fps}]$hdrFilter" +
        "+best[height<=${req.height}]/best"
    }
  }

  /** Without an ffmpeg binary, yt-dlp cannot merge: prefer a single muxed file (player.c:1256-1274). */
  fun downloadSelectorFor(spec: String?): String {
    val fmt = if (spec.isNullOrBlank()) DEFAULT_FORMAT else spec.trim()
    if (fmt.contains('[') || fmt.contains('/')) return fmt
    val req = parse(spec)
    return "best[height<=${req.height}][ext=mp4]/best[height<=${req.height}]/best"
  }

  const val DEFAULT_FORMAT = "1080p60"

  /** Human readable summary for the settings screen. */
  fun describe(spec: String?): String {
    val req = parse(spec)
    val codec =
      when (req.codec) {
        "av01" -> "AV1"
        "vp9" -> "VP9"
        else -> "H.264"
      }
    return "${req.height}p${req.fps} · $codec"
  }
}
