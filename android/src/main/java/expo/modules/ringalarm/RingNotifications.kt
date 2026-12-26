package expo.modules.ringalarm

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.net.Uri
import android.util.Log
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

internal object RingNotifications {
  const val RINGING_ID = 58101
  private const val FALLBACK_ID = 58102
  const val CHANNEL = "expo_ring_alarm"

  private const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

  private fun manager(c: Context) = c.getSystemService(NotificationManager::class.java)

  fun isShown(c: Context) =
    manager(c).activeNotifications.any { it.id == RINGING_ID || it.id == FALLBACK_ID }

  private fun action(c: Context, action: String, id: String) = PendingIntent.getBroadcast(
    c, id.hashCode(),
    Intent(c, RingActionReceiver::class.java).setAction(action).setData(key(id))
      .putExtra(RingActionReceiver.EXTRA_ID, id),
    FLAGS
  )

  private fun screen(c: Context, action: String, id: String) = PendingIntent.getActivity(
    c, id.hashCode(),
    Intent(c, RingActivity::class.java).setAction(action).setData(key(id))
      .putExtra(RingActionReceiver.EXTRA_ID, id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    FLAGS
  )

  /** Makes each alert's intents different, so one cannot replace another's. */
  private fun key(id: String) = Uri.fromParts("ringalarm", id, null)

  private fun builder(c: Context, channel: String, alert: RingAlert) =
    NotificationCompat.Builder(c, channel)
      .setSmallIcon(R.drawable.ring_alarm_bell)
      .setContentTitle(alert.title)
      .setContentText(alert.body)
      .setStyle(NotificationCompat.BigTextStyle().bigText(alert.body))
      .setColor(RingConfig.color(c, alert))
      .setCategory(NotificationCompat.CATEGORY_ALARM)
      .setPriority(NotificationCompat.PRIORITY_MAX)
      .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
      .setOngoing(true)
      .setWhen(alert.startedAt)
      .setUsesChronometer(true)
      .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
      .setContentIntent(screen(c, RingActivity.OPEN, alert.id))
      // Android 14+ lets people swipe it away while it rings; this brings it back.
      .setDeleteIntent(action(c, RingActionReceiver.SHOW_AGAIN, alert.id))
      .addAction(0, RingConfig.silenceLabel(c), action(c, RingActionReceiver.SILENCE, alert.id))
      .addAction(0, RingConfig.openLabel(c), screen(c, RingActivity.OPEN, alert.id))
      .apply {
        // The full screen already shows it: a banner on top would only repeat it.
        if (RingActivity.isVisible) setSilent(true)
        else setFullScreenIntent(screen(c, RingActivity.SHOW, alert.id), true)
      }

  /** Its channel is silent: the service plays the sound. */
  fun ringing(c: Context, top: RingAlert?, count: Int): Notification {
    NotificationManagerCompat.from(c).createNotificationChannel(
      NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_HIGH)
        .setName(RingConfig.channelName(c))
        .setSound(null, null)
        .build()
    )
    if (top == null) {
      return NotificationCompat.Builder(c, CHANNEL).setSmallIcon(R.drawable.ring_alarm_bell).setSilent(true).build()
    }
    return builder(c, CHANNEL, top).apply { if (count > 1) setSubText("+${count - 1}") }.build()
  }

  /** The system repeats the sound itself, so this works without the service. */
  fun showFallback(c: Context, alert: RingAlert): Boolean {
    val sound = RingConfig.sound(c, alert)
    // A channel keeps its first sound for ever, so each sound has its own.
    val channel = "${CHANNEL}_${sound.lastPathSegment}"
    NotificationManagerCompat.from(c).createNotificationChannel(
      NotificationChannelCompat.Builder(channel, NotificationManagerCompat.IMPORTANCE_HIGH)
        .setName("${RingConfig.channelName(c)} (${sound.lastPathSegment?.removePrefix("ring_alarm_")})")
        .setSound(sound, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
        .setVibrationEnabled(true)
        .build()
    )
    val notification = builder(c, channel, alert).build()
    notification.flags = notification.flags or Notification.FLAG_INSISTENT
    return try {
      manager(c).notify(FALLBACK_ID, notification)
      manager(c).areNotificationsEnabled()
    } catch (e: SecurityException) {
      Log.w(RingEngine.TAG, "notifications are not allowed", e)
      false
    }
  }

  fun cancelFallback(c: Context) = manager(c).cancel(FALLBACK_ID)
}
