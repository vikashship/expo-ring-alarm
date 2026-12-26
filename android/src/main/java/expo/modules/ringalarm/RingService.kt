package expo.modules.ringalarm

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.util.Log
import androidx.core.app.ServiceCompat
import kotlin.math.ceil

/** Repeats the top alert's sound as an ALARM, which plays in silent mode, until nothing is left. */
class RingService : Service() {
  private var player: MediaPlayer? = null
  private var playing: Uri? = null
  private var savedVolume: Int? = null
  private val handler = Handler(Looper.getMainLooper())

  private val watch = object : Runnable {
    override fun run() {
      RingEngine.endOverdue(applicationContext)
      if (RingStore.ringing(applicationContext).isNotEmpty() && !RingNotifications.isShown(applicationContext)) {
        RingEngine.refresh(applicationContext)
      }
      handler.postDelayed(this, 5_000)
    }
  }

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onCreate() {
    super.onCreate()
    handler.postDelayed(watch, 5_000)
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    val alerts = RingStore.ringing(this)
    val top = alerts.firstOrNull()
    val type =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
    try {
      // Required after startForegroundService, even when there is nothing left to ring.
      ServiceCompat.startForeground(
        this, RingNotifications.RINGING_ID, RingNotifications.ringing(this, top, alerts.size), type
      )
    } catch (e: Exception) {
      Log.w(RingEngine.TAG, "startForeground refused", e)
      if (top != null) RingNotifications.showFallback(this, top)
      stopSelf()
      return START_NOT_STICKY
    }
    if (top == null) {
      stopSelf()
      return START_NOT_STICKY
    }
    RingNotifications.cancelFallback(this) // it may have rung first
    play(top)
    return START_STICKY
  }

  private fun play(alert: RingAlert) {
    val sound = RingConfig.sound(this, alert)
    if (playing == sound && player?.isPlaying == true) return
    player?.release()
    raiseVolume()
    val attributes = AudioAttributes.Builder()
      .setUsage(AudioAttributes.USAGE_ALARM)
      .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
      .build()
    // A broken file must not mean silence.
    player = start(sound, attributes) ?: start(Settings.System.DEFAULT_ALARM_ALERT_URI, attributes)
    playing = sound

    val vibrator = getSystemService(Vibrator::class.java) ?: return
    val pattern = longArrayOf(0, 700, 500)
    @Suppress("DEPRECATION")
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      vibrator.vibrate(VibrationEffect.createWaveform(pattern, 0), attributes)
    } else {
      vibrator.vibrate(pattern, 0, attributes)
    }
  }

  private fun start(uri: Uri, attributes: AudioAttributes): MediaPlayer? {
    val next = MediaPlayer()
    return try {
      next.setAudioAttributes(attributes)
      next.setDataSource(this, uri)
      next.setWakeMode(applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
      next.isLooping = true
      next.prepare()
      next.start()
      next
    } catch (e: Exception) {
      Log.e(RingEngine.TAG, "could not play $uri", e)
      next.release()
      null
    }
  }

  /** An alarm volume near zero would make every alert silent. Put back afterwards. */
  private fun raiseVolume() {
    val audio = getSystemService(AudioManager::class.java)
    val min = ceil(audio.getStreamMaxVolume(AudioManager.STREAM_ALARM) * RingConfig.minVolume(this)).toInt()
    val current = audio.getStreamVolume(AudioManager.STREAM_ALARM)
    if (current >= min) return
    if (savedVolume == null) savedVolume = current
    setVolume(min)
  }

  private fun setVolume(volume: Int) {
    try {
      getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM, volume, 0)
    } catch (e: SecurityException) {
      Log.w(RingEngine.TAG, "alarm volume cannot be changed now", e)
    }
  }

  override fun onDestroy() {
    handler.removeCallbacksAndMessages(null)
    player?.release()
    player = null
    getSystemService(Vibrator::class.java)?.cancel()
    savedVolume?.let { setVolume(it) }
    super.onDestroy()
  }
}
