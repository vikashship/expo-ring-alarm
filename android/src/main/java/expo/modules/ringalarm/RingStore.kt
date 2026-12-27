package expo.modules.ringalarm

import android.content.Context
import android.os.Build
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject

/**
 * On disk, so it survives Android ending the app. Change it only while holding RingEngine's lock.
 * Reading is safe from any thread.
 */
internal object RingStore {
  private const val STOPPED_KEEP_MS = 24 * 60 * 60 * 1000L
  private const val MAX_ALERTS = 50
  private const val MAX_ACTIONS = 100
  private const val MAX_EVENTS = 200

  /** Belongs to the person who is signed in. `clear` empties it. */
  private fun prefs(c: Context) = c.getSharedPreferences("expo_ring_alarm", Context.MODE_PRIVATE)

  /** Belongs to the phone: stays after signing out. */
  private fun phone(c: Context) = c.getSharedPreferences("expo_ring_alarm_phone", Context.MODE_PRIVATE)

  private fun read(c: Context, key: String) = RingAlert.parse(prefs(c).getString(key, null)) ?: JSONObject()
  private fun list(c: Context, key: String) = JSONArray(prefs(c).getString(key, null) ?: "[]")

  // The screen, the service and JS all ask often. There is only one process, so memory is right.
  @Volatile private var known: List<RingAlert>? = null

  /** Every alert that has not ended, also silenced ones. Most urgent first. */
  fun alerts(c: Context): List<RingAlert> = known ?: synchronized(RingEngine) {
    known ?: read(c, "ringing").let { all ->
      all.keys().asSequence()
        .mapNotNull { key -> all.optJSONObject(key)?.let(RingAlert::fromStored) }
        .sortedWith(RingAlert.ORDER)
        .toList()
    }.also { known = it }
  }

  fun setAlerts(c: Context, alerts: List<RingAlert>) {
    val kept = alerts.sortedWith(RingAlert.ORDER).take(MAX_ALERTS)
    val all = JSONObject()
    kept.forEach { all.put(it.id, it.toStored()) }
    prefs(c).edit().putString("ringing", all.toString()).commit()
    known = kept
  }

  /** What makes a sound now. */
  fun ringing(c: Context): List<RingAlert> {
    val now = System.currentTimeMillis()
    val silenced = now < silencedUntil(c)
    return alerts(c).filter { it.snoozedUntil <= now && (!silenced || it.ignoreSilence) }
  }

  fun silencedUntil(c: Context): Long = prefs(c).getLong("silencedUntil", 0)

  fun setSilencedUntil(c: Context, until: Long) {
    prefs(c).edit().putLong("silencedUntil", until).commit()
  }

  /** Server time of this alert's last stop. 0 = none. */
  fun stoppedAt(c: Context, id: String): Long =
    maxOf(read(c, "stopped").optLong(id), prefs(c).getLong("stoppedAllAt", 0))

  fun markStopped(c: Context, id: String, sentAt: Long) {
    val old = read(c, "stopped")
    val next = JSONObject().put(id, maxOf(sentAt, old.optLong(id)))
    old.keys().forEach { if (it != id && old.optLong(it) > sentAt - STOPPED_KEEP_MS) next.put(it, old.optLong(it)) }
    prefs(c).edit().putString("stopped", next.toString()).commit()
  }

  fun markAllStopped(c: Context, sentAt: Long) {
    prefs(c).edit().putLong("stoppedAllAt", maxOf(sentAt, prefs(c).getLong("stoppedAllAt", 0))).commit()
  }

  // Actions wait for JS, events wait for the server.

  fun addAction(c: Context, action: JSONObject) = append(c, "actions", action, MAX_ACTIONS)

  fun takeActions(c: Context): String {
    val actions = prefs(c).getString("actions", null) ?: return "[]"
    prefs(c).edit().remove("actions").commit()
    return actions
  }

  fun addEvent(c: Context, event: JSONObject) = append(c, "events", event, MAX_EVENTS)
  fun firstEvent(c: Context): JSONObject? = list(c, "events").optJSONObject(0)

  fun removeEvent(c: Context, eventId: String) {
    val left = list(c, "events").items(MAX_EVENTS) { e -> (e as? JSONObject)?.takeIf { it.optString("eventId") != eventId } }
    prefs(c).edit().putString("events", JSONArray(left).toString()).commit()
  }

  private fun append(c: Context, key: String, item: JSONObject, max: Int) {
    val old = list(c, key)
    val next = JSONArray()
    for (i in maxOf(0, old.length() - max + 1) until old.length()) next.put(old.get(i))
    prefs(c).edit().putString(key, next.put(item).toString()).commit()
  }

  /** Encrypted, see RingServer. */
  fun server(c: Context): String? = prefs(c).getString("server", null)

  fun setServer(c: Context, sealed: String?) {
    prefs(c).edit().apply { if (sealed == null) remove("server").remove("events") else putString("server", sealed) }.commit()
  }

  /** Signing out: the next person must not get anything of this one. */
  fun clear(c: Context) {
    prefs(c).edit().clear().commit()
    known = emptyList()
  }

  // The phone

  fun defaults(c: Context): String? = phone(c).getString("defaults", null)
  fun setDefaults(c: Context, json: String?) = phone(c).edit().putString("defaults", json).apply()

  /** In percent. 0 = not chosen. */
  fun volume(c: Context): Int = phone(c).getInt("volume", 0)
  fun setVolume(c: Context, percent: Int) = phone(c).edit().putInt("volume", percent).apply()

  /** The alarm volume to put back after the ring. -1 = none. On disk, in case Android ends the app first. */
  fun volumeBefore(c: Context): Int = phone(c).getInt("volumeBefore", -1)
  fun setVolumeBefore(c: Context, volume: Int) {
    phone(c).edit().putInt("volumeBefore", volume).commit()
  }

  /** The person's word that autostart is on. A system update can reset the setting, so it ends the word too. */
  fun autostartConfirmed(c: Context): Boolean = phone(c).getString("autostartOn", null) == Build.FINGERPRINT
  fun setAutostartConfirmed(c: Context, confirmed: Boolean) {
    phone(c).edit().putString("autostartOn", if (confirmed) Build.FINGERPRINT else null).commit()
  }

  /** The server's time when this phone started, and when that was learned. Null after a restart. */
  fun serverStart(c: Context, boot: Int): Pair<Long, Long>? = phone(c).run {
    if (boot < 0 || getInt("serverStartBoot", -1) != boot) null
    else getLong("serverStart", 0) to getLong("serverStartLearned", 0)
  }

  fun setServerStart(c: Context, start: Long, learned: Long, boot: Int) = phone(c).edit()
    .putLong("serverStart", start).putLong("serverStartLearned", learned).putInt("serverStartBoot", boot).apply()

  private const val STOPPED_AFTER_MS = 12 * 60 * 60 * 1000L

  /**
   * Called when a push or a check-in runs, and when the app is opened. A long gap while the phone
   * was on means that the phone did not let the app run.
   */
  fun markRunning(c: Context) {
    val now = System.currentTimeMillis()
    val last = prefs(c).getLong("ranAt", 0)
    val gap = now - last
    val edit = prefs(c).edit().putLong("ranAt", now)
    if (last > 0 && gap > STOPPED_AFTER_MS && SystemClock.elapsedRealtime() > gap) edit.putLong("gapEndedAt", now)
    edit.apply()
  }

  /**
   * True once when a long gap ended only now, because the person opened the app. A check-in can
   * start a moment before the screen does. A gap that ended earlier ended by itself: no internet.
   */
  fun takeGapEndedByOpening(c: Context): Boolean {
    val ended = prefs(c).getLong("gapEndedAt", 0)
    if (ended == 0L) return false
    prefs(c).edit().remove("gapEndedAt").apply()
    return System.currentTimeMillis() - ended < 60_000
  }
}
