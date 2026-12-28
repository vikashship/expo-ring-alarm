package expo.modules.ringalarm

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

internal object RingNotifications {
  const val RINGING_ID = 58101
  private const val FALLBACK_ID = 58102
  const val MAX_OTHERS = 4
  private const val QUIET_ID = 58103
  const val CHANNEL = "expo_ring_alarm"
  private const val QUIET_CHANNEL = "expo_ring_alarm_quiet"

  private const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

  private fun manager(c: Context) = c.getSystemService(NotificationManager::class.java)

  fun isShown(c: Context) =
    manager(c).activeNotifications.any { it.id == RINGING_ID || it.id == FALLBACK_ID }

  fun isFallbackShown(c: Context) = manager(c).activeNotifications.any { it.id == FALLBACK_ID }

  private fun action(c: Context, action: String, id: String, button: String = "") = PendingIntent.getBroadcast(
    c, id.hashCode(), intent(c, RingActionReceiver::class.java, action, id, button), FLAGS
  )

  private fun screen(c: Context, action: String, id: String, button: String = "") = PendingIntent.getActivity(
    c, id.hashCode(),
    intent(c, RingActivity::class.java, action, id, button).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    FLAGS
  )

  /** The address makes each one different, so one cannot replace another's. */
  private fun intent(c: Context, target: Class<*>, action: String, id: String, button: String) =
    Intent(c, target).setAction(action)
      .setData(Uri.fromParts("ringalarm", id, button.ifEmpty { null }))
      .putExtra(RingActionReceiver.EXTRA_ID, id)
      .putExtra(RingActionReceiver.EXTRA_BUTTON, button)

  private fun builder(c: Context, channel: String, alert: RingAlert, quiet: Boolean = false): NotificationCompat.Builder {
    val note = when {
      RingEngine.waiting.containsKey(alert.id) -> "…"
      else -> RingEngine.failures[alert.id]
    }
    val text = listOfNotNull(note, alert.body.ifEmpty { null }).joinToString("\n")
    return NotificationCompat.Builder(c, channel)
      .setSmallIcon(RingConfig.icon(c))
      .setContentTitle(alert.title)
      .setContentText(note ?: alert.body)
      .setStyle(NotificationCompat.BigTextStyle().bigText(text))
      .setColor(RingConfig.color(c, alert))
      .setCategory(NotificationCompat.CATEGORY_ALARM)
      .setVisibility(
        if (alert.isPrivate) NotificationCompat.VISIBILITY_PRIVATE else NotificationCompat.VISIBILITY_PUBLIC
      )
      .setOngoing(!quiet)
      .setContentIntent(screen(c, RingActivity.OPEN, alert.id))
      .apply {
        if (alert.isPrivate) {
          setPublicVersion(
            NotificationCompat.Builder(c, channel).setSmallIcon(RingConfig.icon(c))
              .setContentTitle(alert.title).setColor(RingConfig.color(c, alert)).build()
          )
        }
        if (alert.countdown && alert.endsAt > 0) {
          setWhen(alert.endsAt)
          setChronometerCountDown(true)
        } else {
          setWhen(alert.startedAt)
        }
        setUsesChronometer(true)
        // Android shows at most three. A tap on the notification also opens the app.
        for (b in alert.buttons) {
          addAction(0, b.label,
            if (b.needsScreen) screen(c, RingActivity.PRESS, alert.id, b.id)
            else action(c, RingActionReceiver.PRESS, alert.id, b.id))
        }
        if (canSilence(alert) && !quiet) {
          addAction(0, RingConfig.silenceLabel(c, alert), action(c, RingActionReceiver.SILENCE, alert.id))
        }
        if (alert.showOpen) addAction(0, RingConfig.openLabel(c, alert), screen(c, RingActivity.OPEN, alert.id))
      }
  }

  /** Without any button there would be no way to end the noise. A persistent alert can only pause. */
  fun canSilence(alert: RingAlert) =
    if (alert.persistent) alert.showSilence && alert.snoozeMs > 0
    else alert.showSilence || (!alert.showOpen && alert.buttons.isEmpty())

  private fun loud(c: Context, channel: String, alert: RingAlert) =
    builder(c, channel, alert)
      .setPriority(NotificationCompat.PRIORITY_MAX)
      .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
      // Android 14+ lets people swipe it away while it rings; this brings it back.
      .setDeleteIntent(action(c, RingActionReceiver.SHOW_AGAIN, alert.id))
      .apply {
        // The full screen already shows it: a banner on top would only repeat it.
        if (RingActivity.isVisible) setSilent(true)
        else if (alert.fullScreen) setFullScreenIntent(screen(c, RingActivity.SHOW, alert.id), true)
      }

  /** Its channel is silent: the service plays the sound. */
  fun ringing(c: Context, alerts: List<RingAlert>): Notification {
    val top = alerts.firstOrNull()
    NotificationManagerCompat.from(c).createNotificationChannel(
      NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_HIGH)
        .setName(RingConfig.channelName(c))
        .setSound(null, null)
        .build()
    )
    if (top == null) {
      return NotificationCompat.Builder(c, CHANNEL).setSmallIcon(RingConfig.icon(c)).setSilent(true).build()
    }
    return loud(c, CHANNEL, top).apply {
      if (!top.bannerInApp && RingEngine.isAppVisible) setSilent(true).setFullScreenIntent(null, false)
      if (alerts.size > 1) {
        setSubText("+${alerts.size - 1}")
        val others = alerts.drop(1).take(MAX_OTHERS).map { listOf(it.title, it.body).filter(String::isNotEmpty).joinToString(" · ") }
        // A private one would show its body on the lock screen.
        if (alerts.none { it.isPrivate }) {
          setStyle(NotificationCompat.BigTextStyle().bigText((listOf(top.body) + others).joinToString("\n")))
        }
      }
    }.build()
  }

  /** Changes the service's notification without starting the service again. */
  fun updateRinging(c: Context, alerts: List<RingAlert>) {
    if (manager(c).activeNotifications.any { it.id == RINGING_ID }) manager(c).notify(RINGING_ID, ringing(c, alerts))
  }

  // Android mutes a notification that is shown again within a second, and stops its sound.
  private const val AGAIN_MS = 1_200L
  private val main = Handler(Looper.getMainLooper())
  private var shownAt = 0L
  private var isWaiting = false

  /** The system repeats the sound itself, so this works without the service. */
  @Synchronized
  fun showFallback(c: Context, alert: RingAlert): Boolean {
    val now = SystemClock.elapsedRealtime()
    if (shownAt > 0 && now < shownAt + AGAIN_MS && isFallbackShown(c)) {
      if (!isWaiting) main.postDelayed({ isWaiting = false; RingEngine.refresh(c) }, shownAt + AGAIN_MS - now)
      isWaiting = true
      return true
    }
    shownAt = now
    val sound = RingConfig.sound(c, alert)
    val vibrates = alert.vibrate.isNotEmpty()
    // A channel keeps its first sound for ever, so each sound has its own.
    val channel = "${CHANNEL}_${sound.lastPathSegment}" + if (vibrates) "" else "_still"
    NotificationManagerCompat.from(c).createNotificationChannel(
      NotificationChannelCompat.Builder(channel, NotificationManagerCompat.IMPORTANCE_HIGH)
        .setName("${RingConfig.channelName(c)} (${sound.lastPathSegment?.removePrefix("ring_alarm_")})")
        .setSound(sound, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
        .setVibrationEnabled(vibrates)
        .build()
    )
    val notification = loud(c, channel, alert).build()
    notification.flags = notification.flags or Notification.FLAG_INSISTENT
    return try {
      manager(c).notify(FALLBACK_ID, notification)
      manager(c).areNotificationsEnabled()
    } catch (e: SecurityException) {
      Log.w(RingEngine.TAG, "notifications are not allowed", e)
      false
    }
  }

  /** Alerts that are paused or silenced stay visible, without a sound. */
  fun showQuiet(c: Context, alerts: List<RingAlert>) {
    val top = alerts.firstOrNull() ?: return manager(c).cancel(QUIET_ID)
    NotificationManagerCompat.from(c).createNotificationChannel(
      NotificationChannelCompat.Builder(QUIET_CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW)
        .setName(RingConfig.quietChannelName(c))
        .build()
    )
    try {
      manager(c).notify(
        QUIET_ID,
        builder(c, QUIET_CHANNEL, top, quiet = true)
          .apply { if (alerts.size > 1) setSubText("+${alerts.size - 1}") }
          .build()
      )
    } catch (e: SecurityException) {
      Log.w(RingEngine.TAG, "notifications are not allowed", e)
    }
  }

  fun cancelFallback(c: Context) = manager(c).cancel(FALLBACK_ID)
}
