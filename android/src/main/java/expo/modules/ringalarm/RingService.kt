package expo.modules.ringalarm

import android.app.Service
import android.content.Context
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
import android.os.SystemClock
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
  private var target = -1
  private var vibrating: List<Long> = emptyList()
  private val handler = Handler(Looper.getMainLooper())

  private val watch = object : Runnable {
    override fun run() {
      RingEngine.endOverdue(applicationContext)
      if (RingStore.ringing(applicationContext).isNotEmpty() && !RingNotifications.isShown(applicationContext)) {
        RingEngine.refresh(applicationContext)
      }
      val ringing = RingStore.ringing(applicationContext)
      if (ringing.any { it.persistent }) keepVolume()
      // The system's media service can fail while it plays. The sound must not stay away.
      if (ringing.isNotEmpty() && player?.isPlaying != true) play(ringing.first())
      handler.postDelayed(this, 5_000)
    }
  }

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onCreate() {
    super.onCreate()
    isRunning = true
    putVolumeBack(this) // from a ring that Android ended
    handler.postDelayed(watch, 5_000)
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    val alerts = RingStore.ringing(this)
    val type =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
    try {
      // Required after startForegroundService, even when there is nothing left to ring.
      ServiceCompat.startForeground(
        this, RingNotifications.RINGING_ID, RingNotifications.ringing(this, alerts), type
      )
    } catch (e: Exception) {
      Log.w(RingEngine.TAG, "startForeground refused", e)
      RingEngine.serviceStarted(this)?.let { RingNotifications.showFallback(this, it) }
      stopSelf(startId) // another start may wait: ended before its answer, it would crash the app
      return START_NOT_STICKY
    }
    val top = RingEngine.serviceStarted(this) // it may have ended meanwhile
    if (top == null) {
      stopSelf(startId)
      return START_NOT_STICKY
    }
    RingNotifications.cancelFallback(this) // it may have rung first
    play(top)
    return START_STICKY
  }

  private fun play(alert: RingAlert) {
    setAlarmVolume()
    val sound = RingConfig.sound(this, alert)
    val attributes = AudioAttributes.Builder()
      .setUsage(AudioAttributes.USAGE_ALARM)
      .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
      .build()
    if (playing != sound || player?.isPlaying != true) {
      player?.release()
      // A broken file must not mean silence.
      player = start(sound, attributes) ?: start(Settings.System.DEFAULT_ALARM_ALERT_URI, attributes)
      playing = sound
      fadeIn(alert.fadeInMs)
    }
    vibrate(alert.vibrate, attributes)
  }

  private fun fadeIn(duration: Long) {
    handler.removeCallbacks(fade)
    if (duration <= 0) return
    fadeStart = SystemClock.elapsedRealtime()
    fadeMs = duration
    fade.run()
  }

  private var fadeStart = 0L
  private var fadeMs = 0L
  private val fade = object : Runnable {
    override fun run() {
      val part = ((SystemClock.elapsedRealtime() - fadeStart).toFloat() / fadeMs).coerceIn(0f, 1f)
      val level = 0.05f + 0.95f * part * part // people hear loudness in steps, not evenly
      player?.setVolume(level, level)
      if (part < 1f) handler.postDelayed(this, 200)
    }
  }

  private fun vibrate(pattern: List<Long>, attributes: AudioAttributes) {
    if (pattern == vibrating) return
    vibrating = pattern
    val vibrator = getSystemService(Vibrator::class.java) ?: return
    vibrator.cancel()
    if (pattern.isEmpty()) return
    val times = pattern.toLongArray()
    @Suppress("DEPRECATION")
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      vibrator.vibrate(VibrationEffect.createWaveform(times, 0), attributes)
    } else {
      vibrator.vibrate(times, 0, attributes)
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

  /**
   * The volume that was chosen for the ring, or else at least `minVolume`: an alarm volume near zero
   * would make every alert silent. Put back afterwards. Set once, so the volume keys still work.
   */
  private fun setAlarmVolume() {
    val audio = getSystemService(AudioManager::class.java)
    val max = audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)
    val chosen = RingStore.volume(this)
    val wanted = ceil(if (chosen > 0) max * chosen / 100.0 else max * RingConfig.minVolume(this)).toInt()
    if (wanted == target) return
    target = wanted
    val current = audio.getStreamVolume(AudioManager.STREAM_ALARM)
    if (current == wanted || (chosen == 0 && current > wanted)) return
    val before = RingStore.volumeBefore(this)
    RingStore.setVolumes(this, if (before < 0) current else before, wanted)
    setVolume(this, wanted)
  }

  /** Turning the volume down must not be a way to miss a `persistent` alert. */
  private fun keepVolume() {
    if (target > getSystemService(AudioManager::class.java).getStreamVolume(AudioManager.STREAM_ALARM)) setVolume(this, target)
  }

  override fun onDestroy() {
    handler.removeCallbacksAndMessages(null)
    player?.release()
    player = null
    getSystemService(Vibrator::class.java)?.cancel()
    val before = RingStore.volumeBefore(this)
    if (before >= 0) {
      setVolume(this, before)
      RingStore.setVolumes(this, -1, -1)
    }
    isRunning = false
    super.onDestroy()
  }

  companion object {
    @Volatile var isRunning = false
      private set

    /** After Android ended a ring. Not when the person has chosen another volume since. */
    fun putVolumeBack(c: Context) {
      val before = RingStore.volumeBefore(c)
      if (before < 0) return
      val now = c.getSystemService(AudioManager::class.java).getStreamVolume(AudioManager.STREAM_ALARM)
      if (RingStore.volumeRaised(c) in setOf(-1, now)) setVolume(c, before)
      RingStore.setVolumes(c, -1, -1)
    }

    private fun setVolume(c: Context, volume: Int) {
      try {
        c.getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM, volume, 0)
      } catch (e: SecurityException) {
        Log.w(RingEngine.TAG, "alarm volume cannot be changed now", e)
      }
    }
  }
}
