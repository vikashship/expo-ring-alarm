package expo.modules.ringalarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log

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
      WAKE -> RingWake.run(c)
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

/** The system tells that Android ended the app or its timer, or that the timer is wrong now. */
class RingSystemReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    val c = context.applicationContext
    when (intent.action) {
      Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> RingEngine.resume(c)
      Intent.ACTION_TIME_CHANGED, AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED ->
        RingEngine.resetTimer(c)
    }
    RingServer.finishAfterSending(goAsync())
  }
}

/** One timer for the next moment something changes by itself: a pause ends, or an alert runs out. */
internal object RingWake {
  @Volatile private var scheduled = 0L
  private val main = Handler(Looper.getMainLooper())

  fun run(c: Context) {
    RingEngine.endOverdue(c)
    RingEngine.refresh(c)
  }

  /** Sets the timer again next time, also when it is for the same moment. */
  fun forget() {
    scheduled = -1
  }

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
    main.removeCallbacksAndMessages(null)
    if (next == 0L) alarms.cancel(intent) else set(alarms, next, intent)
    // On time while the app runs and the phone is awake. The alarm is for all other cases.
    if (next > 0) main.postDelayed({ run(c.applicationContext) }, next - now + 50)
    scheduled = next
  }

  private fun isExact(alarms: AlarmManager) =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()

  /** Whether the timer comes on time on a sleeping phone. */
  fun isExact(c: Context) = isExact(c.getSystemService(AlarmManager::class.java))

  /**
   * Exact with the permission from the option "exactAlarms", which the user has to allow. Android also
   * allows it to apps without battery limits. For others it can be up to a few minutes late.
   */
  private fun set(alarms: AlarmManager, at: Long, intent: PendingIntent) {
    try {
      if (isExact(alarms)) {
        return alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
      }
    } catch (e: SecurityException) {
      Log.w(RingEngine.TAG, "exact alarm refused", e)
    }
    alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
  }
}
