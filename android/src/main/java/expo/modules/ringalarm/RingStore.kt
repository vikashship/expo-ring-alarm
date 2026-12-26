package expo.modules.ringalarm

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** What should ring now. On disk, so it survives Android ending the app. */
internal object RingStore {
  private const val STOPPED_KEEP_MS = 24 * 60 * 60 * 1000L
  private const val MAX_ACTIONS = 100

  private fun prefs(c: Context) = c.getSharedPreferences("expo_ring_alarm", Context.MODE_PRIVATE)
  private fun read(c: Context, key: String) = JSONObject(prefs(c).getString(key, null) ?: "{}")

  fun ringing(c: Context): List<RingAlert> {
    val all = read(c, "ringing")
    return all.keys().asSequence()
      .mapNotNull { RingAlert.fromJson(all.getJSONObject(it)) }
      .sortedWith(RingAlert.ORDER)
      .toList()
  }

  fun setRinging(c: Context, alerts: List<RingAlert>) {
    val all = JSONObject()
    alerts.forEach { all.put(it.id, it.toJson()) }
    prefs(c).edit().putString("ringing", all.toString()).commit()
  }

  /** Server time of this id's last stop. 0 = none. */
  fun stoppedAt(c: Context, id: String): Long = read(c, "stopped").optLong(id)

  fun markStopped(c: Context, id: String, sentAt: Long) {
    val old = read(c, "stopped")
    val next = JSONObject().put(id, sentAt)
    old.keys().forEach { if (it != id && old.optLong(it) > sentAt - STOPPED_KEEP_MS) next.put(it, old.optLong(it)) }
    prefs(c).edit().putString("stopped", next.toString()).commit()
  }

  fun addAction(c: Context, id: String, action: String) {
    val old = JSONArray(prefs(c).getString("actions", null) ?: "[]")
    val next = JSONArray()
    for (i in maxOf(0, old.length() - MAX_ACTIONS + 1) until old.length()) next.put(old.get(i))
    next.put(JSONObject().put("id", id).put("action", action).put("at", System.currentTimeMillis()))
    prefs(c).edit().putString("actions", next.toString()).commit()
  }

  fun takeActions(c: Context): String {
    val actions = prefs(c).getString("actions", null) ?: return "[]"
    prefs(c).edit().remove("actions").commit()
    return actions
  }
}
