package expo.modules.ringalarm

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import org.json.JSONException
import org.json.JSONObject

/** Decides what rings. Safe to call from any thread. */
internal object RingEngine {
  const val TAG = "RingAlarm"

  /** Set while JS is alive. */
  @Volatile var onChange: (() -> Unit)? = null

  /** The push's "ringAlarm" value: an alert with "action": "ring" (default), "stop" or "stopAll". */
  fun handlePush(c: Context, json: String) {
    val o = try {
      JSONObject(json)
    } catch (e: JSONException) {
      Log.w(TAG, "push ignored: \"ringAlarm\" is not valid JSON", e)
      return
    }
    when (val action = o.optString("action", "ring")) {
      "ring" -> RingAlert.fromJson(o)?.let { ring(c, it) } ?: Log.w(TAG, "push ignored: no \"id\"")
      "stop" -> stop(c, o.optString("id"), o.optLong("sentAt"))
      "stopAll" -> stopAll(c)
      else -> Log.w(TAG, "push ignored: unknown action \"$action\"")
    }
  }

  @Synchronized
  fun ring(c: Context, alert: RingAlert): Boolean {
    if (alert.sentAt > 0 && alert.sentAt <= RingStore.stoppedAt(c, alert.id)) return false
    if (alert.isOver(System.currentTimeMillis())) return false
    RingStore.setRinging(c, RingStore.ringing(c).filter { it.id != alert.id } + alert)
    return refresh(c)
  }

  @Synchronized
  fun stop(c: Context, id: String, sentAt: Long = 0) {
    if (sentAt > 0) RingStore.markStopped(c, id, sentAt)
    remove(c) { it.id == id }
  }

  @Synchronized
  fun stopAll(c: Context) = remove(c) { true }

  /** The user acted on this phone. JS reads it with takeActions(). */
  @Synchronized
  fun act(c: Context, id: String, action: String) {
    if (RingStore.ringing(c).none { it.id == id }) return
    RingStore.addAction(c, id, action)
    remove(c) { it.id == id }
  }

  @Synchronized
  fun endOverdue(c: Context) {
    val now = System.currentTimeMillis()
    RingStore.ringing(c).filter { it.isOver(now) }.forEach { act(c, it.id, "timeout") }
  }

  private fun remove(c: Context, which: (RingAlert) -> Boolean) {
    val all = RingStore.ringing(c)
    val left = all.filterNot(which)
    if (left.size == all.size) return
    RingStore.setRinging(c, left)
    refresh(c)
  }

  /** Makes the sound and the notification match the stored list. */
  @Synchronized
  fun refresh(c: Context): Boolean {
    val top = RingStore.ringing(c).firstOrNull()
    var ok = true
    if (top == null) {
      c.stopService(Intent(c, RingService::class.java))
      RingNotifications.cancelFallback(c)
    } else {
      try {
        ContextCompat.startForegroundService(c, Intent(c, RingService::class.java))
      } catch (e: IllegalStateException) {
        // Android 12+ can refuse a start from the background, for example when the push was not
        // high priority. A repeating alarm notification needs no service.
        Log.w(TAG, "service not allowed to start, using a repeating notification", e)
        ok = RingNotifications.showFallback(c, top)
      }
    }
    onChange?.invoke()
    return ok
  }
}
