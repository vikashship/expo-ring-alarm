package expo.modules.ringalarm

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** A button of the app's own, such as "Accept". */
internal data class RingButton(
  val id: String,
  val label: String,
  val color: String,
  val icon: String,
  val opensApp: Boolean,
  val url: String,
  /** Only after unlocking, so nobody else can press it. */
  val unlock: Boolean,
  /** Rings on until the server agrees. */
  val waitForServer: Boolean
) {
  /** Android lets only a screen unlock the phone or open an app, not a notification button. */
  val needsScreen get() = unlock || opensApp

  fun toJson(): JSONObject = JSONObject()
    .put("id", id)
    .put("label", label)
    .put("color", color)
    .put("icon", icon)
    .put("opensApp", opensApp)
    .put("url", url)
    .put("unlock", unlock)
    .put("waitForServer", waitForServer)
}

/** One thing to ring for. The same JSON comes from JS, from a push and from storage. */
internal data class RingAlert(
  val id: String,
  val title: String,
  val body: String,
  val label: String,
  val details: List<String>,
  val sound: String,
  val color: String,
  val backgroundColor: String,
  val textColor: String,
  val priority: Int,
  val url: String,
  val startedAt: Long,
  val timeoutMs: Long,
  /** Server clock. Only compared with other server times. 0 = not given. */
  val sentAt: Long,
  val buttons: List<RingButton>,
  val showSilence: Boolean,
  val showOpen: Boolean,
  val silenceLabel: String,
  val openLabel: String,
  val waitingLabel: String,
  val countdown: Boolean,
  val fullScreen: Boolean,
  /** Also while the app itself is on the screen. */
  val bannerInApp: Boolean,
  val isPrivate: Boolean,
  /** Pairs of wait and vibrate, in ms. Empty = none. */
  val vibrate: List<Long>,
  val fadeInMs: Long,
  /** Silence pauses the ring for this long instead of ending it. 0 = ends it. */
  val snoozeMs: Long,
  val ignoreSilence: Boolean,
  /** Only a button, a stop or the timeout ends it. */
  val persistent: Boolean,
  /** The app's own JSON object, as text. */
  val data: String,
  // Set on this phone, never by a push.
  val snoozedUntil: Long = 0,
  val fromPush: Boolean = false,
  val receivedAt: Long = 0,
  val hasRung: Boolean = false
) {
  /** 0 = never. */
  val endsAt get() = if (timeoutMs > 0) startedAt + timeoutMs else 0

  fun isOver(now: Long) = endsAt in 1..now

  fun toJson(): JSONObject = JSONObject()
    .put("id", id)
    .put("title", title)
    .put("body", body)
    .put("label", label)
    .put("details", JSONArray(details))
    .put("sound", sound)
    .put("color", color)
    .put("backgroundColor", backgroundColor)
    .put("textColor", textColor)
    .put("priority", priority)
    .put("url", url)
    .put("startedAt", startedAt)
    .put("timeoutMs", timeoutMs)
    .put("sentAt", sentAt)
    .put("buttons", JSONArray(buttons.map { it.toJson() }))
    .put("showSilence", showSilence)
    .put("showOpen", showOpen)
    .put("silenceLabel", silenceLabel)
    .put("openLabel", openLabel)
    .put("waitingLabel", waitingLabel)
    .put("countdown", countdown)
    .put("fullScreen", fullScreen)
    .put("bannerInApp", bannerInApp)
    .put("private", isPrivate)
    .put("vibrate", JSONArray(vibrate))
    .put("fadeInMs", fadeInMs)
    .put("snoozeMs", snoozeMs)
    .put("ignoreSilence", ignoreSilence)
    .put("persistent", persistent)
    .apply { if (data.isNotEmpty()) put("data", JSONObject(data)) }

  fun toStored(): JSONObject = toJson().put(
    "state",
    JSONObject()
      .put("snoozedUntil", snoozedUntil)
      .put("fromPush", fromPush)
      .put("receivedAt", receivedAt)
      .put("hasRung", hasRung)
  )

  companion object {
    private const val TIMEOUT_MS = 10 * 60_000L
    private val VIBRATE = listOf(0L, 700L, 500L)

    // A push must not be able to fill the memory or break the screen.
    const val MAX_ID = 200
    private const val MAX_LINE = 300
    private const val MAX_BODY = 1_000
    private const val MAX_DETAILS = 10
    private const val MAX_BUTTONS = 2
    private const val MAX_DATA = 4_000

    /** `defaults` fills in what the alert does not say. Null when it has no id. */
    fun fromJson(alert: JSONObject, defaults: JSONObject? = null): RingAlert? {
      val o = if (defaults == null) alert else merge(defaults, alert)
      val id = o.text("id", MAX_ID)
      if (id.isEmpty()) return null
      val lines = o.optJSONArray("details")
      val buttons = o.optJSONArray("buttons")
      return RingAlert(
        id = id,
        title = o.text("title"),
        body = o.text("body", MAX_BODY),
        label = o.text("label"),
        details = lines.items(MAX_DETAILS) { if (it is String || it is Number) it.toString().take(MAX_LINE) else null },
        sound = o.text("sound"),
        color = o.text("color"),
        backgroundColor = o.text("backgroundColor"),
        textColor = o.text("textColor"),
        priority = o.optInt("priority"),
        url = o.text("url", 2_000),
        startedAt = o.optLong("startedAt").takeIf { it > 0 } ?: System.currentTimeMillis(),
        timeoutMs = o.optLong("timeoutMs", TIMEOUT_MS).coerceAtLeast(0),
        sentAt = o.optLong("sentAt"),
        buttons = buttons.items(MAX_BUTTONS) { (it as? JSONObject)?.let(::button) }.distinctBy { it.id },
        showSilence = o.optBoolean("showSilence", true),
        showOpen = o.optBoolean("showOpen", true),
        silenceLabel = o.text("silenceLabel"),
        openLabel = o.text("openLabel"),
        waitingLabel = o.text("waitingLabel"),
        countdown = o.optBoolean("countdown"),
        fullScreen = o.optBoolean("fullScreen", true),
        bannerInApp = o.optBoolean("bannerInApp", true),
        isPrivate = o.optBoolean("private"),
        vibrate = vibration(o.opt("vibrate")),
        fadeInMs = o.optLong("fadeInMs").coerceIn(0, 60_000),
        snoozeMs = o.optLong("snoozeMs").coerceAtLeast(0),
        ignoreSilence = o.optBoolean("ignoreSilence"),
        persistent = o.optBoolean("persistent"),
        data = o.optJSONObject("data")?.toString()?.takeIf { it.length <= MAX_DATA } ?: ""
      )
    }

    fun fromStored(o: JSONObject): RingAlert? {
      val state = o.optJSONObject("state") ?: JSONObject()
      return fromJson(o)?.copy(
        snoozedUntil = state.optLong("snoozedUntil"),
        fromPush = state.optBoolean("fromPush"),
        receivedAt = state.optLong("receivedAt"),
        hasRung = state.optBoolean("hasRung")
      )
    }

    private fun button(o: JSONObject): RingButton? {
      val id = o.text("id", MAX_ID)
      val label = o.text("label", 60)
      if (id.isEmpty() || label.isEmpty()) return null
      return RingButton(
        id = id,
        label = label,
        color = o.text("color"),
        icon = o.text("icon"),
        opensApp = o.optBoolean("opensApp"),
        url = o.text("url", 2_000),
        unlock = o.optBoolean("unlock"),
        waitForServer = o.optBoolean("waitForServer")
      )
    }

    /** true or missing = the usual pattern, false = none, or a list of wait and vibrate times. */
    private fun vibration(value: Any?): List<Long> = when (value) {
      false -> emptyList()
      is JSONArray -> value.items(20) { (it as? Number)?.toLong()?.coerceIn(0, 10_000) }
        // Android refuses a pattern without any time in it.
        .takeIf { it.sum() > 0 } ?: emptyList()
      else -> VIBRATE
    }

    fun merge(defaults: JSONObject, over: JSONObject): JSONObject {
      val merged = JSONObject()
      for (o in listOf(defaults, over)) o.keys().forEach { if (!o.isNull(it)) merged.put(it, o.get(it)) }
      return merged
    }

    fun parse(json: String?): JSONObject? = try {
      if (json.isNullOrEmpty()) null else JSONObject(json)
    } catch (_: JSONException) {
      null
    }

    /** Most urgent first, then the one that has waited longest. */
    val ORDER: Comparator<RingAlert> = compareBy({ -it.priority }, { it.startedAt })
  }
}

/** Unlike optString, a JSON null is empty and not the word "null". */
internal fun JSONObject.text(key: String, max: Int = 300): String =
  if (isNull(key)) "" else optString(key).take(max)

internal fun <T : Any> JSONArray?.items(max: Int, read: (Any) -> T?): List<T> =
  if (this == null) emptyList() else (0 until length()).mapNotNull { opt(it)?.let(read) }.take(max)
