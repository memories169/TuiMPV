package app.marlboroadvance.mpvex.tuitube.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import app.marlboroadvance.mpvex.tuitube.innertube.InnerTubeClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max

/**
 * Thumbnail cache for the TuiTube overlay — the same shape as mpvEx's own
 * `domain/thumbnail/ThumbnailRepository.kt` (memory LruCache keyed by kilobytes + a JPEG disk
 * cache), but for remote `i.ytimg.com` URLs instead of local files.
 *
 * Coil is not a dependency of this project, so bitmaps are decoded here and converted with
 * `asImageBitmap()` at the call site.
 */
class TuiThumbnailCache(
  cacheDir: File,
  private val httpClient: OkHttpClient,
  private val scope: CoroutineScope,
) {
  private val memoryCache: LruCache<String, Bitmap>
  private val diskDir = File(cacheDir, "tuitube_thumbnails").apply { mkdirs() }
  private val ongoing = ConcurrentHashMap<String, Deferred<Bitmap?>>()

  init {
    val maxMemoryKb = (Runtime.getRuntime().maxMemory() / 1024L).toInt()
    memoryCache =
      object : LruCache<String, Bitmap>(max(4 * 1024, maxMemoryKb / 8)) {
        override fun sizeOf(
          key: String,
          value: Bitmap,
        ): Int = value.byteCount / 1024
      }
  }

  suspend fun load(url: String): Bitmap? {
    if (url.isBlank()) return null
    val key = keyOf(url)

    memoryCache.get(key)?.let { return it }

    diskFile(key).takeIf { it.isFile && it.length() > 0 }?.let { cached ->
      val decoded = decode(cached)
      if (decoded != null) {
        memoryCache.put(key, decoded)
        return decoded
      }
    }

    val existing = ongoing[key]
    if (existing != null) return existing.await()

    val job = scope.async(Dispatchers.IO) { fetch(url, key) }
    ongoing[key] = job
    return try {
      job.await()
    } finally {
      ongoing.remove(key)
    }
  }

  private suspend fun fetch(
    url: String,
    key: String,
  ): Bitmap? =
    withContext(Dispatchers.IO) {
      val request =
        Request
          .Builder()
          .url(url)
          .header("User-Agent", InnerTubeClient.USER_AGENT)
          .header("Referer", InnerTubeClient.REFERER)
          .build()

      runCatching {
        httpClient.newCall(request).execute().use { response ->
          if (!response.isSuccessful) return@use null
          val bytes = response.body?.bytes() ?: return@use null
          if (bytes.size > MAX_IMAGE_BYTES) return@use null

          val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@use null
          memoryCache.put(key, bitmap)

          runCatching {
            val target = diskFile(key)
            target.parentFile?.mkdirs()
            FileOutputStream(target).use { out -> bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out) }
          }
          bitmap
        }
      }.getOrNull()
    }

  private fun decode(file: File): Bitmap? =
    runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()

  private fun diskFile(key: String): File = File(diskDir, "$key.jpg")

  private fun keyOf(url: String): String {
    val digest = MessageDigest.getInstance("SHA-1").digest(url.toByteArray())
    return digest.joinToString("") { "%02x".format(it) }
  }

  companion object {
    private const val MAX_IMAGE_BYTES = 4 * 1024 * 1024
  }
}
