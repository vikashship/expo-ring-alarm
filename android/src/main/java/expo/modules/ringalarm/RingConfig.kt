package expo.modules.ringalarm

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import org.json.JSONObject

/** The options of the config plugin (app.plugin.js), and the defaults from configure(). */
internal object RingConfig {
  @Volatile private var meta: Bundle? = null

  private fun value(c: Context, key: String): String? {
    @Suppress("DEPRECATION")
    val data = meta ?: (c.packageManager.getApplicationInfo(c.packageName, PackageManager.GET_META_DATA).metaData ?: Bundle())
      .also { meta = it }
    return data.getString("expo.modules.ringalarm.$key")?.removePrefix("=")?.ifEmpty { null }
  }

  @Volatile private var defaults: JSONObject? = null

  /** What the alert says wins, then configure(), then the plugin. */
  fun alert(c: Context, o: JSONObject): RingAlert? {
    val all = defaults ?: RingAlert.merge(
      RingAlert.parse(value(c, "DEFAULTS")) ?: JSONObject(),
      RingAlert.parse(RingStore.defaults(c)) ?: JSONObject()
    ).also { defaults = it }
    return RingAlert.fromJson(o, all)
  }

  /** An alert that the server wrote, so its times are the server's. */
  fun serverAlert(c: Context, o: JSONObject): RingAlert? = alert(c, o)?.let {
    val startedAt = if (o.optLong("startedAt") > 0) RingClock.toPhone(c, it.startedAt) else it.startedAt
    it.copy(startedAt = startedAt, fromPush = true)
  }

  fun setDefaults(c: Context, json: JSONObject?) {
    RingStore.setDefaults(c, json?.toString())
    defaults = null
  }

  fun channelName(c: Context) = value(c, "CHANNEL_NAME") ?: "Ringing alerts"
  fun quietChannelName(c: Context) = value(c, "QUIET_CHANNEL_NAME") ?: "Silenced alerts"
  fun silenceLabel(c: Context, alert: RingAlert) =
    alert.silenceLabel.ifEmpty { value(c, "SILENCE_LABEL") ?: "Silence" }
  fun openLabel(c: Context, alert: RingAlert) = alert.openLabel.ifEmpty { value(c, "OPEN_LABEL") ?: "Open" }
  fun waitingLabel(c: Context, alert: RingAlert) =
    alert.waitingLabel.ifEmpty { value(c, "WAITING_LABEL") ?: if (alert.countdown) "Time left" else "Waiting" }
  fun failedLabel(c: Context) = value(c, "FAILED_LABEL") ?: "That did not work. Try again."
  fun minVolume(c: Context): Double = value(c, "MIN_VOLUME")?.toDoubleOrNull() ?: 0.5

  fun color(c: Context, alert: RingAlert): Int =
    parse(alert.color) ?: parse(value(c, "COLOR")) ?: Color.parseColor("#B91C1C")

  fun parse(color: String?): Int? =
    try { if (color.isNullOrEmpty()) null else Color.parseColor(color) } catch (_: IllegalArgumentException) { null }

  /** The app's own picture from the plugin, or the bell. */
  fun icon(c: Context) = drawable(c, "ring_alarm_custom_icon") ?: R.drawable.ring_alarm_bell

  /** Null without a `logo`: then the bell shows in a circle. */
  fun logo(c: Context) = drawable(c, "ring_alarm_custom_logo")

  private fun drawable(c: Context, name: String) =
    c.resources.getIdentifier(name, "drawable", c.packageName).takeIf { it != 0 }

  fun buttonIcon(name: String): Int? = when (name) {
    "check" -> R.drawable.ring_alarm_check
    "close" -> R.drawable.ring_alarm_close
    "call" -> R.drawable.ring_alarm_call
    "open" -> R.drawable.ring_alarm_open
    "silence" -> R.drawable.ring_alarm_silence
    else -> null
  }

  /** The alert's sound, the app's default, or the one in this package: the first that exists. */
  fun sound(c: Context, alert: RingAlert): Uri {
    val file = listOf(alert.sound, value(c, "DEFAULT_SOUND"))
      .filter { !it.isNullOrEmpty() }
      .map { "ring_alarm_$it" }
      .firstOrNull { c.resources.getIdentifier(it, "raw", c.packageName) != 0 }
    return Uri.parse("android.resource://${c.packageName}/raw/${file ?: "ring_alarm_default"}")
  }
}
