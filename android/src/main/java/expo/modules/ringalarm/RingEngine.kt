package expo.modules.ringalarm

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/** Decides what rings. Safe to call from any thread. */
internal object RingEngine {
  const val TAG = "RingAlarm"

  private val main = Handler(Looper.getMainLooper())

  /** Set while JS is alive. */
  @Volatile var onChange: (() -> Unit)? = null

  /** Set while the full screen is visible. Called on the main thread. */
  @Volatile var onScreenChange: (() -> Unit)? = null

  /** Alert id to the button that waits for the server. */
  val waiting = ConcurrentHashMap<String, String>()

  /** Alert id to why its last button did not work. */
  val failures = ConcurrentHashMap<String, String>()

  /** The push's "ringAlarm" value: an alert with "action": "ring" (default), "stop" or "stopAll". */
  fun handlePush(c: Context, json: String) {
    val o = RingAlert.parse(json) ?: run {
      Log.w(TAG, "push ignored: \"ringAlarm\" is not valid JSON")
      return
    }
    when (val action = o.optString("action", "ring")) {
      "ring" -> {
        val alert = RingConfig.serverAlert(c, o) ?: run {
          Log.w(TAG, "push ignored: no \"id\"")
          return
        }
        RingServer.report(c, "received", alert)
        ring(c, alert)
      }
      "stop" -> stop(c, o.text("id", RingAlert.MAX_ID), o.optLong("sentAt"))
      "stopAll" -> stopAll(c, o.optLong("sentAt"))
      else -> Log.w(TAG, "push ignored: unknown action \"${action.take(40)}\"")
    }
  }

  @Synchronized
  fun ring(c: Context, alert: RingAlert): Boolean {
    followClock(c)
    if (alert.sentAt > 0 && alert.sentAt <= RingStore.stoppedAt(c, alert.id)) return false
    val now = System.currentTimeMillis()
    if (alert.isOver(now)) {
      Log.w(TAG, "does not ring: it was over ${(now - alert.endsAt) / 1000} s ago (startedAt + timeoutMs)")
      return false
    }
    val old = RingStore.alerts(c).find { it.id == alert.id }
    if (old != null && alert.sentAt in 1 until old.sentAt) return false // overtaken on the way
    val next = alert.copy(
      receivedAt = now,
      // Someone who asked for a pause gets it, also when the server repeats the push.
      snoozedUntil = if (alert.snoozeMs > 0) old?.snoozedUntil ?: 0 else 0,
      hasRung = old != null && old.hasRung && old.snoozedUntil <= now
    )
    RingStore.setAlerts(c, RingStore.alerts(c).filter { it.id != alert.id } + next)
    return refresh(c)
  }

  @Synchronized
  fun stop(c: Context, id: String, sentAt: Long = 0) {
    if (sentAt > 0) RingStore.markStopped(c, mapOf(id to sentAt)) else markEnded(c) { it.id == id }
    remove(c) { it.id == id && (sentAt == 0L || it.sentAt <= sentAt) }
  }

  /** From a push, alerts that were sent after it go on. */
  @Synchronized
  fun stopAll(c: Context, sentAt: Long = 0) {
    if (sentAt > 0) RingStore.markAllStopped(c, sentAt) else markEnded(c) { true }
    remove(c) { sentAt == 0L || it.sentAt <= sentAt }
  }

  /** The same push can arrive twice. It must not ring again for what was ended on this phone. */
  private fun markEnded(c: Context, which: (RingAlert) -> Boolean) {
    val ended = RingStore.alerts(c).filter { it.sentAt > 0 && which(it) }
    if (ended.isNotEmpty()) RingStore.markStopped(c, ended.associate { it.id to it.sentAt })
  }

  /** The server's list of what should ring. Alerts that JS started, or that are newer than the question, stay. */
  @Synchronized
  fun reconcile(c: Context, alerts: JSONArray, askedAt: Long) {
    val wanted = alerts.items(50) { (it as? JSONObject)?.let { o -> RingConfig.serverAlert(c, o) } }
    val ids = wanted.map { it.id }.toSet()
    remove(c) { it.fromPush && it.receivedAt < askedAt && it.id !in ids }
    val here = RingStore.alerts(c).map { it.id }.toSet()
    wanted.filter { it.id !in here }.forEach { ring(c, it) }
  }

  // What the person does. JS reads it with takeActions(), the server gets it as an event.

  @Synchronized
  fun silence(c: Context, id: String) {
    val alert = RingStore.alerts(c).find { it.id == id } ?: return
    if (alert.snoozeMs == 0L) {
      if (!alert.persistent) end(c, alert, "silence")
      return
    }
    val until = System.currentTimeMillis() + alert.snoozeMs
    record(c, alert, "silence")
    RingStore.setAlerts(c, RingStore.alerts(c).map { if (it.id == id) it.copy(snoozedUntil = until, hasRung = false) else it })
    refresh(c)
  }

  @Synchronized
  fun opened(c: Context, id: String) {
    val alert = RingStore.alerts(c).find { it.id == id } ?: return
    if (alert.persistent) record(c, alert, "open") else end(c, alert, "open")
  }

  /** `onDone` runs on the main thread, only when the press worked. */
  fun press(c: Context, id: String, buttonId: String, onDone: () -> Unit = {}) {
    val alert = RingStore.alerts(c).find { it.id == id } ?: return
    val button = alert.buttons.find { it.id == buttonId } ?: return
    if (!button.waitForServer || !RingServer.isSet(c)) {
      if (button.waitForServer) Log.w(TAG, "\"waitForServer\" needs configure({ server })")
      synchronized(this) { if (RingStore.alerts(c).any { it.id == id }) end(c, alert, "button", button.id) else return }
      main.post(onDone)
      return
    }
    if (waiting.putIfAbsent(id, button.id) != null) return // the first press counts
    failures.remove(id)
    refresh(c)
    RingServer.ask(c, alert, button) { answer ->
      waiting.remove(id)
      when {
        answer.isOk -> {
          synchronized(this) { end(c, alert, "button", button.id, report = false) }
          main.post(onDone)
        }
        // Not open any more: someone else was faster.
        answer.isGone -> {
          synchronized(this) { end(c, alert, "refused", button.id, answer.message, report = false) }
          if (answer.message.isNotEmpty()) main.post { Toast.makeText(c, answer.message, Toast.LENGTH_LONG).show() }
        }
        RingStore.alerts(c).any { it.id == id } -> {
          failures[id] = answer.message.ifEmpty { RingConfig.failedLabel(c) }
          refresh(c)
        }
      }
    }
  }

  @Synchronized
  fun endOverdue(c: Context) {
    followClock(c)
    val now = System.currentTimeMillis()
    // An answer is on its way: let it decide.
    RingStore.alerts(c).filter { it.isOver(now) && !waiting.containsKey(it.id) }.forEach { end(c, it, "timeout") }
  }

  /**
   * Rings on after something ended the app: a restart of the phone, an update, or Android itself.
   * A ring of the service is left alone. The system's own is taken over, when that is allowed now.
   */
  @Synchronized
  fun resume(c: Context) {
    if (!RingService.isRunning) RingService.putVolumeBack(c)
    if (RingStore.alerts(c).isEmpty()) return
    endOverdue(c)
    if (!RingService.isRunning) refresh(c)
  }

  /** The clock was changed, or exact alarms were allowed: the timer has to be set again. */
  @Synchronized
  fun resetTimer(c: Context) {
    RingWake.forget()
    endOverdue(c)
    refresh(c)
  }

  /** A pause and a timeout last as long as they should, also when someone changes the clock. */
  private fun followClock(c: Context) {
    val moved = RingClock.moved(c)
    if (moved == 0L) return
    val now = System.currentTimeMillis()
    RingStore.setAlerts(c, RingStore.alerts(c).map {
      it.copy(
        startedAt = minOf(it.startedAt + moved, now),
        receivedAt = minOf(it.receivedAt + moved, now),
        snoozedUntil = if (it.snoozedUntil > 0) it.snoozedUntil + moved else 0
      )
    })
  }

  /** 0 = ring again now. */
  @Synchronized
  fun silenceUntil(c: Context, until: Long) {
    RingStore.setSilencedUntil(c, until)
    refresh(c)
  }

  @Synchronized
  fun reset(c: Context) {
    RingServer.clear(c)
    stopAll(c)
    RingStore.clear(c)
    refresh(c)
  }

  private fun end(
    c: Context, alert: RingAlert, action: String, button: String = "", message: String = "", report: Boolean = true
  ) {
    record(c, alert, action, button, message, report)
    markEnded(c) { it.id == alert.id }
    remove(c) { it.id == alert.id }
  }

  private fun record(
    c: Context, alert: RingAlert, action: String, button: String = "", message: String = "", report: Boolean = true
  ) {
    val entry = JSONObject().put("id", alert.id).put("action", action).put("at", System.currentTimeMillis())
    if (button.isNotEmpty()) entry.put("button", button)
    if (message.isNotEmpty()) entry.put("message", message)
    if (alert.data.isNotEmpty()) entry.put("data", JSONObject(alert.data))
    RingStore.addAction(c, entry)
    if (report) RingServer.report(c, action, alert, button)
  }

  private fun remove(c: Context, which: (RingAlert) -> Boolean) {
    val all = RingStore.alerts(c)
    val (gone, left) = all.partition(which)
    if (gone.isEmpty()) return
    gone.forEach { failures.remove(it.id) }
    RingStore.setAlerts(c, left)
    refresh(c)
  }

  // Starts that the service has not answered yet, see serviceStarted.
  private var starting = 0

  /**
   * Android crashes an app that stops a service before it called startForeground(). Then the
   * service has to end itself, as soon as it has started.
   */
  private fun stopService(c: Context) {
    if (starting == 0) c.stopService(Intent(c, RingService::class.java))
  }

  /** The service called startForeground(). Returns what it should play, null = nothing. */
  @Synchronized
  fun serviceStarted(c: Context): RingAlert? {
    starting = maxOf(0, starting - 1)
    return RingStore.ringing(c).firstOrNull()
  }

  /** Makes the sound and the notification match the stored list. */
  @Synchronized
  fun refresh(c: Context): Boolean {
    followClock(c)
    val top = RingStore.ringing(c).firstOrNull()
    var ok = true
    if (top == null) {
      stopService(c)
      RingNotifications.cancelFallback(c)
    } else if (soundWouldBeMuted(c)) {
      stopService(c)
      ok = RingNotifications.showFallback(c, top)
      markRung(c, top, ok)
    } else {
      try {
        ContextCompat.startForegroundService(c, Intent(c, RingService::class.java))
        starting++
      } catch (e: IllegalStateException) {
        // Android 12+ can refuse a start from the background, for example when the push was not
        // high priority. A repeating alarm notification needs no service.
        Log.w(TAG, "service not allowed to start, using a repeating notification", e)
        ok = RingNotifications.showFallback(c, top)
      }
      markRung(c, top, ok)
    }
    RingNotifications.showQuiet(c, RingStore.alerts(c) - RingStore.ringing(c).toSet())
    RingWake.schedule(c)
    changed(c)
    return ok
  }

  private fun markRung(c: Context, alert: RingAlert, ok: Boolean) {
    if (!ok || alert.hasRung) return
    RingStore.setAlerts(c, RingStore.alerts(c).map { if (it.id == alert.id) it.copy(hasRung = true) else it })
    RingServer.report(c, "ringing", alert)
  }

  /** Set while the app itself is on the screen. */
  @Volatile var isAppVisible = false
    private set

  /** With `bannerInApp: false` the banner goes when the app comes to the front, and comes back after it. */
  fun setAppVisible(c: Context, visible: Boolean) {
    if (visible == isAppVisible) return
    isAppVisible = visible
    main.post {
      synchronized(this) {
        val ringing = RingStore.ringing(c)
        val top = ringing.firstOrNull() ?: return@post
        if (top.bannerInApp) return@post
        // The system's sound belongs to its notification, so the service has to take over first.
        if (isAppVisible && RingNotifications.isFallbackShown(c)) refresh(c)
        else RingNotifications.updateRinging(c, ringing)
      }
    }
  }

  /**
   * An app that targets Android 17 is muted there when its service was started from the background,
   * unless it may set exact alarms. A notification's sound is played by the system, so that works.
   * https://developer.android.com/about/versions/17/changes/bg-audio
   */
  fun soundWouldBeMuted(c: Context): Boolean =
    Build.VERSION.SDK_INT >= 37 && c.applicationInfo.targetSdkVersion >= 37 &&
      !isAppVisible && !RingActivity.isVisible &&
      !c.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

  // What JS was last told: the alerts, which of them ring, and the silence.
  private var told: Triple<List<RingAlert>, List<String>, Long>? = null

  /** A repeated push changes only times, and JS often loads something when it is told. */
  private fun changed(c: Context) {
    val alerts = RingStore.alerts(c).map { it.copy(startedAt = 0, sentAt = 0, receivedAt = 0, hasRung = false) }
    val now = Triple(alerts, RingStore.ringing(c).map { it.id }, RingStore.silencedUntil(c))
    if (now != told) {
      told = now
      onChange?.invoke()
    }
    onScreenChange?.let { main.post(it) }
  }
}
