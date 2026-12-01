package app.marlboroadvance.mpvex.tuitube.innertube

import app.marlboroadvance.mpvex.tuitube.model.TuiItemKind
import app.marlboroadvance.mpvex.tuitube.model.TuiMediaItem
import app.marlboroadvance.mpvex.tuitube.model.TuiSearchFilter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * Kotlin port of TuiTube's InnerTube transport (`src/innertube.c:1856-2165`).
 *
 * Endpoints: `https://www.youtube.com/youtubei/v1/{search|browse|next|navigation/resolve_url|player}`.
 * No API key is sent — InnerTube only checks the WEB client context plus Origin/Referer, so those
 * headers must stay identical to the upstream desktop client or YouTube alters the payload.
 */
@Suppress("TooManyFunctions")
class InnerTubeClient(
  private val httpClient: OkHttpClient,
  private val json: Json,
) {
  private var hl: String = DEFAULT_HL
  private var gl: String = DEFAULT_GL

  class RequestFailed(message: String) : Exception(message)

  fun setLocale(
    hl: String,
    gl: String,
  ) {
    this.hl = hl.ifBlank { DEFAULT_HL }
    this.gl = gl.ifBlank { DEFAULT_GL }
  }

  fun localeHl(): String = hl

  fun localeGl(): String = gl

  // ---------------------------------------------------------------- endpoints

  suspend fun search(
    query: String,
    filter: TuiSearchFilter,
  ): InnerTubeParser.ListResult {
    val params = InnerTubeParams.encodeForRequest(filter)
    val body =
      buildJsonObject {
        put("context", context())
        put("query", query)
        if (params != null) put("params", params)
      }
    val parsed = InnerTubeParser.parseSearch(postJson("search", body))
    // Some pages answer with only a continuation; retry once (innertube.c:1994-2008).
    return if (parsed.items.isEmpty() && parsed.continuationToken != null) {
      InnerTubeParser.parseSearch(postJson("search", continuationBody(parsed.continuationToken)))
    } else {
      parsed
    }
  }

  suspend fun searchContinuation(token: String): InnerTubeParser.ListResult =
    InnerTubeParser.parseSearch(postJson("search", continuationBody(token)))

  suspend fun browse(
    browseId: String,
    params: String?,
    heading: String? = null,
  ): InnerTubeParser.ListResult {
    val body =
      buildJsonObject {
        put("context", context())
        put("browseId", browseId)
        if (!params.isNullOrBlank()) put("params", params)
      }
    return InnerTubeParser.parseBrowse(postJson("browse", body), heading)
  }

  suspend fun browseContinuation(
    token: String,
    heading: String? = null,
  ): InnerTubeParser.ListResult = InnerTubeParser.parseBrowse(postJson("browse", continuationBody(token)), heading)

  suspend fun next(videoId: String): InnerTubeParser.NextResult =
    InnerTubeParser.parseNext(postJson("next", buildJsonObject {
      put("context", context())
      put("videoId", videoId)
    }), videoId)

  suspend fun nextContinuation(token: String): InnerTubeParser.ListResult =
    InnerTubeParser.parseBrowse(postJson("next", continuationBody(token)), "Recommended")

  suspend fun resolveUrl(url: String): InnerTubeParser.ResolveResult? {
    val body =
      buildJsonObject {
        put("context", context())
        put("url", url)
      }
    return InnerTubeParser.parseResolve(postJson("navigation/resolve_url", body))
  }

  /** `videoDetails.title` + `shortDescription`; used by the `original_titles` feature. */
  suspend fun playerMetadata(videoId: String): Pair<String, String>? {
    val body =
      buildJsonObject {
        put(
          "context",
          buildJsonObject {
            put(
              "client",
              buildJsonObject {
                put("hl", DEFAULT_HL)
                put("gl", DEFAULT_GL)
                put("clientName", CLIENT_NAME)
                put("clientVersion", CLIENT_VERSION)
              },
            )
          },
        )
        put("videoId", videoId)
      }
    return InnerTubeParser.parsePlayerMetadata(postJson("player", body))
  }

  suspend fun oembedTitle(videoId: String): String? {
    val text =
      fetchText("https://www.youtube.com/oembed?url=https://www.youtube.com/watch?v=$videoId&format=json")
        ?: return null
    return runCatching { InnerTubeParser.parseOembedTitle(json.parseToJsonElement(text)) }.getOrNull()
  }

  /** Channel videos + live streams, mirroring `innertube_browse_channel` (innertube.c:2022-2118). */
  suspend fun browseChannel(
    channelId: String,
    liveTab: Boolean,
  ): InnerTubeParser.ListResult {
    if (liveTab) {
      return browse(channelId, InnerTubeParams.CHANNEL_STREAMS_PARAMS, "Channel Live")
    }

    val videos = runCatching { browse(channelId, InnerTubeParams.CHANNEL_VIDEOS_PARAMS, "Channel Videos") }
      .getOrNull()
    val streams = runCatching { browse(channelId, InnerTubeParams.CHANNEL_STREAMS_PARAMS, "Channel Live") }
      .getOrNull()

    val live = streams?.items?.filter { it.isLive }.orEmpty()
    val seen = live.map { it.id }.toHashSet()
    val merged = ArrayList<TuiMediaItem>()
    merged.addAll(live)
    (videos?.items ?: emptyList()).forEach { item ->
      if (seen.add(item.id)) merged.add(item)
    }

    val fallbackHeading = videos?.heading ?: streams?.heading ?: "Channel Videos"
    if (merged.isEmpty()) {
      return videos ?: streams ?: InnerTubeParser.ListResult(emptyList(), fallbackHeading, null, channelId)
    }
    return InnerTubeParser.ListResult(
      items = merged,
      heading = fallbackHeading,
      continuationToken = if (live.isEmpty()) videos?.continuationToken else videos?.continuationToken ?: streams?.continuationToken,
      sourceId = channelId,
    )
  }

  // ---------------------------------------------------------------- transport

  private suspend fun postJson(
    endpoint: String,
    body: JsonObject,
  ): JsonElement {
    val url = "https://www.youtube.com/youtubei/v1/$endpoint?prettyPrint=false"
    val request =
      Request
        .Builder()
        .url(url)
        .post(body.toString().toRequestBody(JSON_MEDIA))
        .header("Content-Type", "application/json")
        .header("Origin", ORIGIN)
        .header("Referer", REFERER)
        .header("Accept-Language", acceptLanguage(hl))
        .header("User-Agent", USER_AGENT)
        .build()

    return try {
      httpClient.newCall(request).execute().use { response ->
        if (!response.isSuccessful) throw RequestFailed("YouTube API HTTP ${response.code}")
        val text = response.body?.string() ?: throw RequestFailed("Empty response")
        if (text.length > MAX_JSON_CHARS) throw RequestFailed("Response too large")
        json.parseToJsonElement(text)
      }
    } catch (error: Exception) {
      throw RequestFailed(error.message ?: "Network error")
    }
  }

  /** Plain GET (Atom feeds, oEmbed). Returns null on any failure. */
  suspend fun fetchText(url: String): String? =
    try {
      val request =
        Request
          .Builder()
          .url(url)
          .header("Accept-Language", acceptLanguage(hl))
          .header("User-Agent", USER_AGENT)
          .build()
      httpClient.newCall(request).execute().use { response ->
        if (!response.isSuccessful) null else response.body?.string()
      }
    } catch (_: Exception) {
      null
    }

  private fun context(): JsonObject =
    buildJsonObject {
      put(
        "client",
        buildJsonObject {
          put("hl", hl)
          put("gl", gl)
          put("clientName", CLIENT_NAME)
          put("clientVersion", CLIENT_VERSION)
        },
      )
    }

  private fun continuationBody(token: String): JsonObject =
    buildJsonObject {
      put("context", context())
      put("continuation", token)
    }

  companion object {
    const val CLIENT_NAME = "WEB"

    /** TuiTube INNERTUBE_CLIENT_VER (innertube.c:11). */
    const val CLIENT_VERSION = "2.20260708.00.00"

    /** TuiTube HTTP_USER_AGENT (http.c:18). */
    const val USER_AGENT =
      "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    const val ORIGIN = "https://www.youtube.com"
    const val REFERER = "https://www.youtube.com/"
    const val DEFAULT_HL = "en"
    const val DEFAULT_GL = "US"

    private const val MAX_JSON_CHARS = 16 * 1024 * 1024
    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

    /** innertube_format_accept_language (innertube.c:96-114). */
    fun acceptLanguage(hl: String): String {
      val norm = hl.trim().ifBlank { DEFAULT_HL }
      return when {
        norm == "en" -> "en-US,en;q=0.9"
        norm.startsWith("en-") -> "$norm,en;q=0.9"
        else -> "$norm,en;q=0.8"
      }
    }

    fun defaultHttpClient(): OkHttpClient =
      OkHttpClient
        .Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .retryOnConnectionFailure(true)
        .build()
  }
}

