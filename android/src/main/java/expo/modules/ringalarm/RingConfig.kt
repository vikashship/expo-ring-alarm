package expo.modules.ringalarm

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle

/** The options of the config plugin (app.plugin.js). */
internal object RingConfig {
  private fun value(c: Context, key: String): String? {
    @Suppress("DEPRECATION")
    val data: Bundle? = c.packageManager.getApplicationInfo(c.packageName, PackageManager.GET_META_DATA).metaData
    return data?.getString("expo.modules.ringalarm.$key")?.removePrefix("=")?.ifEmpty { null }
  }

  fun channelName(c: Context) = value(c, "CHANNEL_NAME") ?: "Ringing alerts"
  fun silenceLabel(c: Context) = value(c, "SILENCE_LABEL") ?: "Silence"
  fun openLabel(c: Context) = value(c, "OPEN_LABEL") ?: "Open"
  fun waitingLabel(c: Context) = value(c, "WAITING_LABEL") ?: "Waiting"
  fun minVolume(c: Context): Double = value(c, "MIN_VOLUME")?.toDoubleOrNull() ?: 0.5

  fun color(c: Context, alert: RingAlert): Int =
    parse(alert.color) ?: parse(value(c, "COLOR")) ?: Color.parseColor("#B91C1C")

  private fun parse(color: String?): Int? =
    try { if (color.isNullOrEmpty()) null else Color.parseColor(color) } catch (_: IllegalArgumentException) { null }

  /** The alert's sound, the app's default, or the one in this package: the first that exists. */
  fun sound(c: Context, alert: RingAlert): Uri {
    val file = listOf(alert.sound, value(c, "DEFAULT_SOUND"))
      .filter { !it.isNullOrEmpty() }
      .map { "ring_alarm_$it" }
      .firstOrNull { c.resources.getIdentifier(it, "raw", c.packageName) != 0 }
    return Uri.parse("android.resource://${c.packageName}/raw/${file ?: "ring_alarm_default"}")
  }
}
