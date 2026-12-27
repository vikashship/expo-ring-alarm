package expo.modules.ringalarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Gets every FCM message, also when the app is closed. Handles only those with "ringAlarm". */
class RingPushReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    val json = intent.getStringExtra("ringAlarm") ?: return
    val c = context.applicationContext
    RingStore.markRunning(c)
    RingEngine.handlePush(c, json)
    RingServer.finishAfterSending(goAsync())
  }
}

/** Buttons and swipes on the notification, and the timer. */
class RingActionReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    val c = context.applicationContext
    val id = intent.getStringExtra(EXTRA_ID)
    when (intent.action) {
      SILENCE -> id?.let { RingEngine.silence(c, it) }
      PRESS -> id?.let { RingEngine.press(c, it, intent.getStringExtra(EXTRA_BUTTON) ?: "") }
      SHOW_AGAIN -> RingEngine.refresh(c)
      WAKE -> {
        RingEngine.endOverdue(c)
        RingEngine.refresh(c)
      }
    }
    RingServer.finishAfterSending(goAsync())
  }

  companion object {
    const val SILENCE = "expo.modules.ringalarm.SILENCE"
    const val PRESS = "expo.modules.ringalarm.PRESS"
    const val SHOW_AGAIN = "expo.modules.ringalarm.SHOW_AGAIN"
    const val WAKE = "expo.modules.ringalarm.WAKE"
    const val EXTRA_ID = "id"
    const val EXTRA_BUTTON = "button"
  }
}

/** One timer for the next moment something changes by itself: a pause ends, or an alert runs out. */
internal object RingWake {
  @Volatile private var scheduled = 0L

  fun schedule(c: Context) {
    val now = System.currentTimeMillis()
    val alerts = RingStore.alerts(c)
    val times = alerts.flatMap { listOf(it.snoozedUntil, it.endsAt) } +
      if (alerts.isEmpty()) emptyList() else listOf(RingStore.silencedUntil(c))
    val next = times.filter { it > now }.minOrNull() ?: 0
    if (next == scheduled) return
    val alarms = c.getSystemService(AlarmManager::class.java)
    val intent = PendingIntent.getBroadcast(
      c, 0, Intent(c, RingActionReceiver::class.java).setAction(RingActionReceiver.WAKE),
      PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )
    // Not exact, which would need a permission that Google Play limits.
    if (next == 0L) alarms.cancel(intent) else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, intent)
    scheduled = next
  }
}
