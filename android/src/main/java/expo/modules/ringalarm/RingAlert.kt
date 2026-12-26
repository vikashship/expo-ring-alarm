package expo.modules.ringalarm

import org.json.JSONArray
import org.json.JSONObject

/** One thing to ring for. The same JSON comes from JS, from a push and from storage. */
internal data class RingAlert(
  val id: String,
  val title: String,
  val body: String,
  val label: String,
  val details: List<String>,
  val sound: String,
  val color: String,
  val priority: Int,
  val url: String,
  val startedAt: Long,
  val timeoutMs: Long,
  /** Server clock. Only compared with other server times. 0 = not given. */
  val sentAt: Long
) {
  fun isOver(now: Long) = timeoutMs > 0 && now - startedAt >= timeoutMs

  fun toJson(): JSONObject = JSONObject()
    .put("id", id)
    .put("title", title)
    .put("body", body)
    .put("label", label)
    .put("details", JSONArray(details))
    .put("sound", sound)
    .put("color", color)
    .put("priority", priority)
    .put("url", url)
    .put("startedAt", startedAt)
    .put("timeoutMs", timeoutMs)
    .put("sentAt", sentAt)

  companion object {
    private const val TIMEOUT_MS = 10 * 60_000L

    fun fromJson(o: JSONObject): RingAlert? {
      val id = o.optString("id")
      if (id.isEmpty()) return null
      val lines = o.optJSONArray("details")
      return RingAlert(
        id = id,
        title = o.optString("title"),
        body = o.optString("body"),
        label = o.optString("label"),
        details = if (lines == null) emptyList() else (0 until lines.length()).map { lines.optString(it) },
        sound = o.optString("sound"),
        color = o.optString("color"),
        priority = o.optInt("priority"),
        url = o.optString("url"),
        startedAt = o.optLong("startedAt").takeIf { it > 0 } ?: System.currentTimeMillis(),
        timeoutMs = o.optLong("timeoutMs", TIMEOUT_MS),
        sentAt = o.optLong("sentAt")
      )
    }

    /** Most urgent first, then the one that has waited longest. */
    val ORDER: Comparator<RingAlert> = compareBy({ -it.priority }, { it.startedAt })
  }
}
