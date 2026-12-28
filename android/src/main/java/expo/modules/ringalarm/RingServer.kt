package expo.modules.ringalarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Tells the app's own server what happens on this phone, without JS, so also while the app is
 * closed. The address comes only from configure(): a push can never choose it.
 */
internal object RingServer {
  class Config(json: JSONObject) {
    val url: String = json.getString("url")
    val headers: Map<String, String> =
      json.optJSONObject("headers")?.let { h -> h.keys().asSequence().associateWith { h.getString(it) } } ?: emptyMap()
    val events: Set<String>? = json.optJSONArray("events")?.items(20) { it as? String }?.toSet()

    /** 0 = never. */
    val checkInMinutes: Long =
      json.optLong("checkInMinutes").let { if (it <= 0) 0 else it.coerceIn(15, 24 * 60) }
  }

  class Answer(val code: Int, body: String) {
    private val json = RingAlert.parse(body)
    val isOk = code in 200..299
    val isGone = code == 404 || code == 409 || code == 410
    /** Sending the same again will not help. */
    val isFinal = isOk || (code in 400..499 && code != 408 && code != 425 && code != 429)
    val signedOut = json?.optBoolean("signedOut") == true
    val message = json?.text("message", 200) ?: ""
    val alerts = json?.optJSONArray("alerts")
  }

  private const val TIMEOUT_MS = 8_000
  private const val KEEP_MS = 24 * 60 * 60 * 1000L
  private const val MAX_ANSWER = 256 * 1024
  private const val EVENTS_WORK = "expo_ring_alarm_events"
  private const val CHECK_IN_WORK = "expo_ring_alarm_check_in"

  // One for the events, so they arrive in order, and one for a button that someone waits for.
  private val eventQueue = Executors.newSingleThreadExecutor()
  private val buttonQueue = Executors.newSingleThreadExecutor()
  private val main = Handler(Looper.getMainLooper())

  @Volatile private var config: Config? = null

  private fun config(c: Context): Config? = config ?: synchronized(this) {
    config ?: RingStore.server(c)?.let { sealed ->
      try {
        Config(JSONObject(SecretBox.open(sealed)))
      } catch (e: Exception) {
        // For example files restored from another phone's backup. configure() writes it again.
        Log.w(RingEngine.TAG, "server settings cannot be read on this phone: ${e.javaClass.simpleName}")
        null
      }
    }.also { config = it }
  }

  fun isSet(c: Context) = config(c) != null
  fun checksIn(c: Context) = (config(c)?.checkInMinutes ?: 0) > 0

  /** Throws with a clear message when the settings are not usable. */
  fun configure(c: Context, json: JSONObject) {
    val url = URL(json.getString("url"))
    val isLocal = url.host in setOf("localhost", "127.0.0.1")
    val isDebug = c.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    require(url.protocol == "https" || (url.protocol == "http" && (isLocal || isDebug))) {
      "server.url must start with https://. Only a development build may use http://."
    }
    require(url.userInfo == null) { "put the password in server.headers, not in server.url." }
    val next = Config(json)
    require(next.headers.all { (k, v) -> k.matches(HEADER_NAME) && v.none { it < ' ' } }) {
      "server.headers has a name or value that HTTP does not allow."
    }
    synchronized(RingEngine) { RingStore.setServer(c, SecretBox.seal(json.toString())) }
    config = next
    val works = WorkManager.getInstance(c)
    if (next.checkInMinutes == 0L) {
      works.cancelUniqueWork(CHECK_IN_WORK)
    } else {
      works.enqueueUniquePeriodicWork(
        CHECK_IN_WORK, ExistingPeriodicWorkPolicy.UPDATE,
        PeriodicWorkRequestBuilder<RingCheckInWorker>(next.checkInMinutes, TimeUnit.MINUTES)
          .setInitialDelay(next.checkInMinutes, TimeUnit.MINUTES)
          .setConstraints(online).build()
      )
      eventQueue.launch { checkIn(c) }
    }
  }

  private val HEADER_NAME = Regex("[A-Za-z0-9!#$%&'*+.^_`|~-]{1,100}")

  fun clear(c: Context) {
    config = null
    synchronized(RingEngine) { RingStore.setServer(c, null) }
    // Asking for WorkManager starts it, so only when it can have work of ours.
    if (WorkManager.isInitialized()) {
      WorkManager.getInstance(c).cancelUniqueWork(EVENTS_WORK)
      WorkManager.getInstance(c).cancelUniqueWork(CHECK_IN_WORK)
    }
  }

  // Events

  private fun body(event: String, alert: RingAlert? = null, button: String = "") = JSONObject()
    .put("event", event)
    // The same after a retry, so a server can ignore what it already has.
    .put("eventId", UUID.randomUUID().toString())
    .put("at", System.currentTimeMillis())
    .apply {
      if (alert != null) put("id", alert.id)
      if (button.isNotEmpty()) put("button", button)
      if (!alert?.data.isNullOrEmpty()) put("data", JSONObject(alert!!.data))
    }

  /** Kept on disk until the server has it. */
  fun report(c: Context, event: String, alert: RingAlert, button: String = "") {
    val used = config(c) ?: return
    if (used.events?.contains(event) == false) return
    synchronized(RingEngine) { RingStore.addEvent(c, body(event, alert, button)) }
    // The worker is only for when Android ends the app before this has sent it.
    eventQueue.launch {
      if (!sendEvents(c)) {
        WorkManager.getInstance(c).enqueueUniqueWork(
          EVENTS_WORK, ExistingWorkPolicy.REPLACE,
          OneTimeWorkRequestBuilder<RingEventsWorker>()
            .setConstraints(online)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
            .build()
        )
      }
    }
  }

  /** Sends what an earlier run of the app left behind. */
  fun resume(c: Context) = eventQueue.launch { sendEvents(c) }

  private val sending = Any()

  /** Oldest first. False when some have to wait for a better moment. */
  fun sendEvents(c: Context): Boolean {
    synchronized(sending) {
      while (true) {
        val used = config(c) ?: return true
        val event = RingStore.firstEvent(c) ?: return true
        // One that the server never takes must not hold up the rest for ever.
        val isOld = System.currentTimeMillis() - event.optLong("at") > KEEP_MS
        val answer = if (isOld) null else post(c, used, event)
        if (!isOld && answer?.isFinal != true) return false
        synchronized(RingEngine) { RingStore.removeEvent(c, event.optString("eventId")) }
      }
    }
  }

  fun ask(c: Context, alert: RingAlert, button: RingButton, onAnswer: (Answer) -> Unit) = buttonQueue.launch {
    onAnswer(config(c)?.let { post(c, it, body("button", alert, button.id)) } ?: Answer(0, ""))
  }

  /** Reports the phone's settings, and takes over the server's list when it sends one. */
  fun checkIn(c: Context): Boolean {
    val used = config(c) ?: return false
    val askedAt = System.currentTimeMillis()
    val question = body("checkIn")
      .put("status", JSONObject(RingStatus.read(c)))
      .put("alerts", JSONArray(RingStore.alerts(c).map { it.id }))
      .put("silencedUntil", RingStore.silencedUntil(c))
    val answer = post(c, used, question) ?: return false
    if (answer.isOk) answer.alerts?.let { RingEngine.reconcile(c, it, askedAt) }
    return answer.isFinal
  }

  /** Null when the server could not be reached. Never logs the address, headers or body. */
  private fun post(c: Context, used: Config, body: JSONObject): Answer? {
    var connection: HttpURLConnection? = null
    try {
      connection = URL(used.url).openConnection() as HttpURLConnection
      connection.requestMethod = "POST"
      connection.connectTimeout = TIMEOUT_MS
      connection.readTimeout = TIMEOUT_MS
      connection.instanceFollowRedirects = false // would hand the headers to another address
      connection.useCaches = false
      connection.doOutput = true
      used.headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
      connection.setRequestProperty("Content-Type", "application/json")
      val asked = SystemClock.elapsedRealtime()
      connection.outputStream.use { it.write(body.toString().toByteArray()) }
      val code = connection.responseCode
      RingClock.learn(c, connection.date, asked, SystemClock.elapsedRealtime())
      val text = (if (code < 400) connection.inputStream else connection.errorStream)?.use { input ->
        val out = ByteArrayOutputStream()
        val part = ByteArray(8 * 1024)
        while (out.size() < MAX_ANSWER) {
          val n = input.read(part)
          if (n < 0) break
          out.write(part, 0, n)
        }
        out.toString("UTF-8")
      } ?: ""
      val answer = Answer(code, text)
      if (!answer.isOk) Log.w(RingEngine.TAG, "the server answered $code to \"${body.optString("event")}\"")
      // Not when configure() was called meanwhile: the answer was for the old key.
      if (answer.signedOut && config === used) {
        Log.w(RingEngine.TAG, "signed out by the server")
        RingEngine.reset(c)
      }
      return answer
    } catch (e: Exception) {
      Log.w(RingEngine.TAG, "server not reached for \"${body.optString("event")}\": ${e.javaClass.simpleName}")
      return null
    } finally {
      connection?.disconnect()
    }
  }

  private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

  // Android may freeze the app as soon as a receiver is done, so it waits for the sending. Not
  // longer than 8 seconds: after 10 Android calls it a hang.

  private val busy = AtomicInteger()
  private val waitingReceivers = mutableListOf<() -> Unit>()

  private fun Executor.launch(work: () -> Unit) {
    busy.incrementAndGet()
    execute {
      try {
        work()
      } catch (e: Exception) {
        Log.e(RingEngine.TAG, "unexpected", e)
      }
      if (busy.decrementAndGet() == 0) {
        synchronized(waitingReceivers) { waitingReceivers.toList().also { waitingReceivers.clear() } }.forEach { it() }
      }
    }
  }

  fun finishAfterSending(receiver: BroadcastReceiver.PendingResult) {
    val finished = AtomicBoolean()
    val finish = { if (finished.compareAndSet(false, true)) receiver.finish() }
    synchronized(waitingReceivers) { waitingReceivers.add(finish) }
    if (busy.get() == 0) finish() else main.postDelayed(finish, 8_000)
  }
}

class RingEventsWorker(c: Context, params: WorkerParameters) : Worker(c, params) {
  override fun doWork(): Result =
    if (RingServer.sendEvents(applicationContext)) Result.success() else Result.retry()
}

class RingCheckInWorker(c: Context, params: WorkerParameters) : Worker(c, params) {
  override fun doWork(): Result {
    RingStore.markRunning(applicationContext)
    RingEngine.resume(applicationContext)
    RingServer.sendEvents(applicationContext)
    RingServer.checkIn(applicationContext)
    return Result.success() // the next one comes by itself
  }
}
