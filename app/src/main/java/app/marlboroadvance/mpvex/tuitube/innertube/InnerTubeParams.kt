package app.marlboroadvance.mpvex.tuitube.innertube

import app.marlboroadvance.mpvex.tuitube.model.TuiSearchFilter
import app.marlboroadvance.mpvex.tuitube.model.TuiSort
import app.marlboroadvance.mpvex.tuitube.model.TuiType
import java.util.Base64

/**
 * Port of `innertube_encode_search_params` (TuiTube src/innertube.c:116-153).
 *
 * YouTube search filters are a tiny protobuf message; only three fields are used and every value
 * is below 128, so all varints are single byte:
 *
 * ```
 * field 1 (varint)              -> sort
 * field 2 (length-delimited)    -> sub-message
 *     sub-field 2 (varint)      -> type
 *     sub-field 8 (varint)      -> live only
 * ```
 *
 * Note the sort remap is *not* the enum order: RATING=1, UPLOAD_DATE=2, VIEW_COUNT=3.
 */
object InnerTubeParams {
  const val CHANNEL_VIDEOS_PARAMS = "EgZ2aWRlb3PyBgQKAjoA"
  const val CHANNEL_STREAMS_PARAMS = "EgdzdHJlYW1z8gYECgJ6AA=="

  private const val LIVE_TAB_PARAMS_PREFIX = "EgdzdHJlYW1z"

  private fun protoSort(sort: TuiSort): Int =
    when (sort) {
      TuiSort.RELEVANCE -> 0
      TuiSort.RATING -> 1
      TuiSort.DATE -> 2
      TuiSort.VIEWS -> 3
    }

  private fun protoType(type: TuiType): Int =
    when (type) {
      TuiType.VIDEO -> 1
      TuiType.CHANNEL -> 2
      TuiType.PLAYLIST -> 3
      TuiType.ALL -> 0
    }

  /** Raw protobuf bytes, exactly as the C encoder emits them. */
  fun encodeBytes(filter: TuiSearchFilter): ByteArray {
    val buf = ArrayList<Byte>(16)

    if (filter.sort != TuiSort.RELEVANCE || (filter.type == TuiType.ALL && !filter.liveOnly)) {
      buf.add(0x08) // field 1, varint
      buf.add(protoSort(filter.sort).toByte())
    }

    if (filter.type != TuiType.ALL || filter.liveOnly) {
      val sub = ArrayList<Byte>(8)
      if (filter.type != TuiType.ALL) {
        sub.add(0x10) // sub-field 2, varint
        sub.add(protoType(filter.type).toByte())
      }
      if (filter.liveOnly) {
        sub.add(0x40) // sub-field 8, varint
        sub.add(0x01)
      }
      buf.add(0x12) // field 2, length-delimited
      buf.add(sub.size.toByte())
      buf.addAll(sub)
    }

    return buf.toByteArray()
  }

  fun encode(filter: TuiSearchFilter): String = Base64.getEncoder().encodeToString(encodeBytes(filter))

  /**
   * The request body only carries `params` when the filter is not the default one; the C code
   * emits `08 00` ("CAA=") for RELEVANCE+ALL but then omits `params` entirely.
   */
  fun encodeForRequest(filter: TuiSearchFilter): String? = if (filter.isDefault) null else encode(filter)

  fun isLiveTabParams(params: String?): Boolean = params != null && params.startsWith(LIVE_TAB_PARAMS_PREFIX)
}
