package app.marlboroadvance.mpvex.tuitube.innertube

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/**
 * Small helpers over [JsonElement] so the InnerTube parser stays readable and never throws on the
 * ever-changing YouTube payload shape.
 */
internal object JsonAccess {
  fun JsonObject.str(vararg keys: String): String? {
    for (key in keys) {
      val element = this[key] ?: continue
      if (element is JsonPrimitive) {
        val value = element.contentOrNull
        if (!value.isNullOrBlank()) return value
      }
    }
    return null
  }

  fun JsonObject.obj(key: String): JsonObject? = (this[key] as? JsonObject)

  fun JsonObject.arr(key: String): JsonArray? = (this[key] as? JsonArray)

  fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull

  fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull

  /** Walks `a.b.c` and returns the terminal JsonObject, or null. */
  fun JsonObject.path(vararg keys: String): JsonObject? {
    var current: JsonObject = this
    for (key in keys) {
      current = current.obj(key) ?: return null
    }
    return current
  }

  /** Walks `a.b.c` and returns the terminal JsonArray, or null. */
  fun JsonObject.arrayPath(vararg keys: String): JsonArray? {
    var current: JsonObject = this
    for (index in keys.indices) {
      if (index == keys.lastIndex) return current.arr(keys[index])
      current = current.obj(keys[index]) ?: return null
    }
    return null
  }

  /**
   * `simpleText` / `text.runs[].text` / `content` — every way YouTube encodes a visible string.
   */
  fun textOf(element: JsonElement?): String? {
    when (element) {
      null, is JsonNull -> return null
      is JsonPrimitive -> return element.contentOrNull?.takeIf { it.isNotBlank() }
      is JsonObject -> {
        (element.str("simpleText", "content") ?: textFromRuns(element))?.let { return it }
        element.obj("text")?.let { return textOf(it) }
        element.obj("video")?.let { return textOf(it) }
      }

      is JsonArray -> {
        val joined = element.mapNotNull { textOf(it) }.joinToString("")
        return joined.takeIf { it.isNotBlank() }
      }
    }
    return null
  }

  private fun textFromRuns(obj: JsonObject): String? {
    val runs = obj.arr("runs") ?: return null
    val joined = runs.joinToString("") { run ->
      (run as? JsonObject)?.str("text") ?: ""
    }
    return joined.takeIf { it.isNotBlank() }
  }

  /** First `browseId` reachable from a renderer's navigation endpoints. */
  fun firstBrowseId(element: JsonElement?): String? {
    when (element) {
      null, is JsonNull -> return null
      is JsonObject -> {
        element.obj("browseEndpoint")?.str("browseId")?.let { return it }
        element.str("browseId")?.let { return it }
        element.arr("runs")?.forEach { run ->
          firstBrowseId(run)?.let { return it }
        }
        element.obj("navigationEndpoint")?.let { return firstBrowseId(it) }
        element.arr("navigationEndpoint")?.forEach { nav ->
          firstBrowseId(nav)?.let { return it }
        }
        element.obj("channel")?.let { return firstBrowseId(it) }
      }

      is JsonArray -> element.forEach { item -> firstBrowseId(item)?.let { return it } }
      else -> {}
    }
    return null
  }

  /** Best (largest) thumbnail URL in a `thumbnails[]` / `thumbnail.sources[]` block. */
  fun bestThumbnailUrl(element: JsonElement?): String? {
    val urls = ArrayList<String>()
    collectThumbnailUrls(element, urls, 0)
    return urls.maxByOrNull { it.length }?.let { normalizeUrl(it) }
  }

  private fun collectThumbnailUrls(
    element: JsonElement?,
    out: MutableList<String>,
    depth: Int,
  ) {
    if (element == null || depth > 6) return
    when (element) {
      is JsonObject -> {
        element.str("url")?.let { out.add(it) }
        element.arr("sources")?.forEach { source ->
          (source as? JsonObject)?.str("url")?.let { out.add(it) }
        }
        collectThumbnailUrls(element.obj("thumbnails"), out, depth + 1)
        collectThumbnailUrls(element.obj("thumbnail"), out, depth + 1)
      }

      is JsonArray -> element.forEach { collectThumbnailUrls(it, out, depth + 1) }
      else -> {}
    }
  }

  fun normalizeUrl(url: String): String = if (url.startsWith("//")) "https:$url" else url

  /** `https://i.ytimg.com/vi/<id>/mqdefault.jpg` — what TuiTube always uses for videos. */
  fun videoThumbnail(videoId: String): String =
    if (videoId.isBlank()) "" else "https://i.ytimg.com/vi/$videoId/mqdefault.jpg"
}
