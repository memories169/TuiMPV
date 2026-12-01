package app.marlboroadvance.mpvex.tuitube.util

import java.util.concurrent.atomic.AtomicLong

/**
 * Generation counters, mirroring `bump_list_gen` / `detail_gen` in TuiTube (src/app.c:393-477).
 *
 * A result is only applied when its generation still matches; stale replies (a slow detail
 * response arriving after the user tapped another row) are dropped instead of overwriting the
 * newer selection.
 */
class TuiGenerations {
  private val listGen = AtomicLong(0)
  private val detailGen = AtomicLong(0)

  val currentList: Long get() = listGen.get()
  val currentDetail: Long get() = detailGen.get()

  fun bumpList(): Long = listGen.incrementAndGet()

  fun bumpDetail(): Long = detailGen.incrementAndGet()

  fun isListStale(gen: Long): Boolean = gen < listGen.get()

  fun isDetailStale(gen: Long): Boolean = gen < detailGen.get()
}
