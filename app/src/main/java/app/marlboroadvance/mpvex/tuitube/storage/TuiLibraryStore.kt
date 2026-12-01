package app.marlboroadvance.mpvex.tuitube.storage

import app.marlboroadvance.mpvex.tuitube.model.TuiFavorite
import app.marlboroadvance.mpvex.tuitube.model.TuiFavoriteKind
import app.marlboroadvance.mpvex.tuitube.model.TuiHistoryEntry
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Favorites + history persistence, data-compatible with TuiTube's `favlist.json` / `history.json`
 * (same file names, same JSON array shape) so a desktop config directory can be reused.
 */
@Suppress("TooGenericExceptionCaught", "SwallowedException")
class TuiLibraryStore(
  private val dir: File,
  private val json: Json,
) {
  private val favFile = File(dir, FAVLIST_FILE)
  private val historyFile = File(dir, HISTORY_FILE)
  private val serializer = ListSerializer(TuiFavorite.serializer())
  private val historySerializer = ListSerializer(TuiHistoryEntry.serializer())

  val historyLimit: Int = HISTORY_MAX_ENTRIES

  fun loadFavorites(): List<TuiFavorite> =
    runCatching {
      if (!favFile.isFile) return emptyList()
      json.decodeFromString(serializer, favFile.readText())
    }.getOrDefault(emptyList())

  fun saveFavorites(favorites: List<TuiFavorite>) {
    runCatching {
      ensureDir()
      favFile.writeText(json.encodeToString(serializer, favorites))
    }
  }

  fun containsFavorite(key: String): Boolean = favoritesKeySet().contains(key)

  fun favoritesKeySet(): Set<String> = loadFavorites().map { it.id }.toSet()

  /** TuiTube coerces any kind to channel/playlist; a video favorite keys on its channel id. */
  fun toggleFavorite(item: TuiFavorite): Boolean {
    val current = loadFavorites().toMutableList()
    val index = current.indexOfFirst { it.id == item.id }
    val added: Boolean
    if (index >= 0) {
      current.removeAt(index)
      added = false
    } else {
      current.add(item)
      added = true
    }
    saveFavorites(current)
    return added
  }

  fun loadHistory(): List<TuiHistoryEntry> =
    runCatching {
      if (!historyFile.isFile) return emptyList()
      json.decodeFromString(historySerializer, historyFile.readText())
    }.getOrDefault(emptyList())

  /** Mirrors `history_record` (model.c:532-599): dedupe, MRU insert at 0, cap at 500. */
  fun recordHistory(entry: TuiHistoryEntry) {
    if (entry.videoId.isBlank()) return
    val current = loadHistory().toMutableList()
    val existing = current.firstOrNull { it.videoId == entry.videoId }
    current.removeAll { it.videoId == entry.videoId }
    val merged =
      if (existing != null && entry.originalTitle.isBlank() && existing.originalTitle.isNotBlank()) {
        entry.copy(originalTitle = existing.originalTitle)
      } else {
        entry
      }
    current.add(0, merged)
    while (current.size > historyLimit) {
      current.removeAt(current.lastIndex)
    }
    runCatching {
      ensureDir()
      historyFile.writeText(json.encodeToString(historySerializer, current))
    }
  }

  fun patchOriginalTitle(
    videoId: String,
    title: String,
  ) {
    if (title.isBlank()) return
    val current = loadHistory()
    if (current.none { it.videoId == videoId }) return
    val updated = current.map { if (it.videoId == videoId && it.originalTitle.isBlank()) it.copy(originalTitle = title) else it }
    runCatching { historyFile.writeText(json.encodeToString(historySerializer, updated)) }
  }

  private fun ensureDir() {
    if (!dir.isDirectory) dir.mkdirs()
  }

  companion object {
    const val FAVLIST_FILE = "favlist.json"
    const val HISTORY_FILE = "history.json"

    /** model.h:9 */
    const val HISTORY_MAX_ENTRIES = 500

    fun favoriteKindOf(id: String): TuiFavoriteKind = if (id.startsWith("UC")) TuiFavoriteKind.CHANNEL else TuiFavoriteKind.PLAYLIST
  }
}
