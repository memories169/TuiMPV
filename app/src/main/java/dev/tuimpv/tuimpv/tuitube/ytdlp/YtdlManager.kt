package dev.tuimpv.tuimpv.tuitube.ytdlp

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Manages the bundled yt-dlp runtime: the yt-dlp script lives in filesDir/ytdl and is loaded
 * by mpv's ytdl_hook through libytdl.so + libpython.so (never exec'd — targetSdk 36).
 * Install / update / channel switch (stable, nightly, master) like mpvRx.
 */
object YtdlManager {
  const val PYTHON_LIB = "libpython.so"
  const val PYTHON_STDLIB_ZIP = "python313.zip"
  const val YTDL_SCRIPT = "yt-dlp"
  const val YTDL_WRAPPER = "libytdl.so"
  const val VERSION_FILE = "ytdl_version.txt"

  enum class Channel(val api: String, val label: String) {
    STABLE("https://api.github.com/repos/yt-dlp/yt-dlp/releases/latest", "Stable"),
    NIGHTLY("https://api.github.com/repos/yt-dlp/yt-dlp-nightly-builds/releases/latest", "Nightly"),
    MASTER("https://api.github.com/repos/yt-dlp/yt-dlp-master-builds/releases/latest", "Master");

    companion object {
      fun fromLabel(v: String?): Channel = entries.firstOrNull { it.label == v } ?: STABLE
    }
  }

  sealed class State {
    data object NotInstalled : State()
    data class Installing(val progress: Int, val message: String) : State()
    data class Installed(val version: String, val channel: String, val pythonOk: Boolean) : State()
    data class Error(val message: String) : State()
  }

  private val _state = MutableStateFlow<State>(State.NotInstalled)
  val state: StateFlow<State> = _state

  private val busy = AtomicBoolean(false)

  fun ytdlDir(context: Context): File = File(context.filesDir, "ytdl").apply { mkdirs() }

  fun installedVersion(context: Context): String? =
    File(ytdlDir(context), VERSION_FILE).takeIf { it.exists() }?.readText()?.trim()?.takeIf { it.isNotBlank() }

  fun installedChannel(context: Context): String? =
    File(ytdlDir(context), "$VERSION_FILE.channel").takeIf { it.exists() }?.readText()?.trim()

  fun isInstalled(context: Context): Boolean = installedVersion(context) != null

  fun refreshState(context: Context) {
    val v = installedVersion(context)
    _state.value =
      if (v == null) State.NotInstalled
      else State.Installed(v, installedChannel(context) ?: Channel.STABLE.label, pythonLibPresent(context))
  }

  private fun pythonLibPresent(context: Context): Boolean =
    File(context.applicationInfo.nativeLibraryDir, PYTHON_LIB).exists() ||
      File(ytdlDir(context), PYTHON_LIB).exists()

  suspend fun latestVersion(channel: Channel): String? = withContext(Dispatchers.IO) {
    runCatching {
      val obj = Json.parseToJsonElement(httpGet(channel.api)).jsonObject
      (obj["tag_name"] as? JsonPrimitive)?.contentOrNull
    }.getOrNull()
  }

  suspend fun installOrUpdate(context: Context, channel: Channel): Boolean = withContext(Dispatchers.IO) {
    if (!busy.compareAndSet(false, true)) return@withContext false
    try {
      _state.value = State.Installing(5, "Đang tra phiên bản ${channel.label}…")
      val obj = Json.parseToJsonElement(httpGet(channel.api)).jsonObject
      val tag = (obj["tag_name"] as? JsonPrimitive)?.contentOrNull
      if (tag == null) {
        _state.value = State.Error("Không đọc được phiên bản mới nhất")
        return@withContext false
      }
      if (tag == installedVersion(context) && File(ytdlDir(context), YTDL_SCRIPT).exists()) {
        _state.value = State.Installed(tag, channel.label, pythonLibPresent(context))
        return@withContext true
      }

      val assets = obj["assets"] as? JsonArray
      val browserUrl = assets?.firstNotNullOfOrNull { a ->
        (a as? JsonObject)?.let { o ->
          val name = (o["name"] as? JsonPrimitive)?.contentOrNull
          val url = (o["browser_download_url"] as? JsonPrimitive)?.contentOrNull
          if (name == "yt-dlp") url else null
        }
      } ?: "https://github.com/yt-dlp/yt-dlp/releases/download/$tag/yt-dlp"

      _state.value = State.Installing(20, "Đang tải yt-dlp $tag…")
      val scriptBytes = httpGetBytes(browserUrl)

      _state.value = State.Installing(70, "Đang cài đặt…")
      val dir = ytdlDir(context)
      val script = File(dir, YTDL_SCRIPT)
      script.writeBytes(scriptBytes)
      // chmod 0600 — the wrapper loads it as data via libpython, never exec()s it.
      script.setReadable(true, true)
      script.setWritable(true, true)
      script.setExecutable(false, false)

      copyAssetIfNeeded(context, PYTHON_STDLIB_ZIP, File(dir, PYTHON_STDLIB_ZIP))
      copyAssetIfNeeded(context, "cacert.pem", File(dir, "cacert.pem"))
      // lib-dynload extension modules sit at assets/lib-dynload/*.
      runCatching {
        val dynload = File(dir, "lib-dynload").apply { mkdirs() }
        context.assets.list("lib-dynload")?.forEach { name ->
          copyAssetIfNeeded(context, "lib-dynload/$name", File(dynload, name))
        }
      }

      File(dir, VERSION_FILE).writeText(tag)
      File(dir, "$VERSION_FILE.channel").writeText(channel.label)

      _state.value = State.Installed(tag, channel.label, pythonLibPresent(context))
      true
    } catch (e: Exception) {
      _state.value = State.Error(e.message ?: "Lỗi không xác định")
      false
    } finally {
      busy.set(false)
    }
  }

  fun uninstall(context: Context) {
    val dir = ytdlDir(context)
    File(dir, YTDL_SCRIPT).delete()
    File(dir, VERSION_FILE).delete()
    File(dir, "$VERSION_FILE.channel").delete()
    _state.value = State.NotInstalled
  }

  /** libpython.so + wrapper + stdlib zip all reachable where ytdl_hook expects them. */
  fun runtimeOk(context: Context): Boolean {
    val dir = ytdlDir(context)
    val native = context.applicationInfo.nativeLibraryDir
    return File(native, YTDL_WRAPPER).exists() &&
      (File(native, PYTHON_LIB).exists() || File(dir, PYTHON_LIB).exists()) &&
      (File(dir, PYTHON_STDLIB_ZIP).exists() || assetExists(context, PYTHON_STDLIB_ZIP))
  }

  private fun assetExists(context: Context, path: String): Boolean =
    runCatching { context.assets.open(path).close(); true }.getOrDefault(false)

  private fun copyAssetIfNeeded(context: Context, assetPath: String, target: File) {
    if (target.exists()) return
    runCatching {
      context.assets.open(assetPath).use { input -> target.outputStream().use { input.copyTo(it) } }
    }
  }

  private fun httpGet(url: String): String = URL(url).openConnection().let { c ->
    (c as HttpURLConnection).apply {
      connectTimeout = 15000
      readTimeout = 30000
      setRequestProperty("User-Agent", "TuiMPV")
    }
    val code = c.responseCode
    if (code !in 200..299) throw RuntimeException("HTTP $code từ $url")
    c.inputStream.bufferedReader().readText()
  }

  private fun httpGetBytes(url: String): ByteArray = URL(url).openConnection().let { c ->
    (c as HttpURLConnection).apply {
      connectTimeout = 15000
      readTimeout = 120000
      instanceFollowRedirects = true
      setRequestProperty("User-Agent", "TuiMPV")
    }
    val code = c.responseCode
    if (code !in 200..299) throw RuntimeException("HTTP $code tải $url")
    c.inputStream.use { it.readBytes() }
  }
}
