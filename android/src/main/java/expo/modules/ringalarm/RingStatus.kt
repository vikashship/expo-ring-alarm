package expo.modules.ringalarm

import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat

/** The phone settings that decide whether an alert is heard. */
internal object RingStatus {
  private val AUTOSTART_BRANDS = setOf("xiaomi", "redmi", "poco", "vivo", "iqoo", "oppo", "realme", "oneplus")

  // These screens have no public API; the names are the makers' own.
  private val AUTOSTART = listOf(
    "com.miui.securitycenter" to "com.miui.permcenter.autostart.AutoStartManagementActivity",
    "com.vivo.permissionmanager" to "com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
    "com.iqoo.secure" to "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager",
    "com.coloros.safecenter" to "com.coloros.safecenter.permission.startup.StartupAppListActivity",
    "com.oppo.safe" to "com.oppo.safe.permission.startup.StartupAppListActivity",
    "com.oneplus.security" to "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity"
  )

  fun read(c: Context): Map<String, Any> {
    val all = c.getSystemService(NotificationManager::class.java)
    val compat = NotificationManagerCompat.from(c)
    // The user can also switch off only our channel. It does not exist before the first ring.
    val channel = compat.getNotificationChannelCompat(RingNotifications.CHANNEL)
    return mapOf(
      "notifications" to
        (compat.areNotificationsEnabled() && channel?.importance != NotificationManagerCompat.IMPORTANCE_NONE),
      "fullScreen" to
        (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE || all.canUseFullScreenIntent()),
      "batteryUnrestricted" to
        c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName),
      "totalSilence" to (all.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_NONE),
      "needsAutostart" to (Build.MANUFACTURER.lowercase() in AUTOSTART_BRANDS)
    )
  }

  fun openSettings(c: Context, kind: String): Boolean {
    val app = Uri.parse("package:${c.packageName}")
    val intents = when (kind) {
      "notifications" -> listOf(
        Intent("android.settings.APP_NOTIFICATION_SETTINGS")
          .putExtra("android.provider.extra.APP_PACKAGE", c.packageName)
      )
      "fullScreen" -> listOf(Intent("android.settings.MANAGE_APP_USE_FULL_SCREEN_INTENT", app))
      "battery" ->
        // Asking directly needs a permission that Google Play limits, see "batteryExemption".
        if (c.checkSelfPermission(BATTERY) == PackageManager.PERMISSION_GRANTED) {
          listOf(Intent("android.settings.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS", app))
        } else {
          listOf(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
      "dnd" -> listOf(Intent("android.settings.ZEN_MODE_SETTINGS"))
      "autostart" -> AUTOSTART.map { (pkg, screen) -> Intent().setComponent(ComponentName(pkg, screen)) }
      else -> emptyList()
    }
    for (intent in intents + Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app)) {
      try {
        c.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return true
      } catch (_: ActivityNotFoundException) {
      } catch (_: SecurityException) {
      }
    }
    return false
  }

  private const val BATTERY = "android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS"
}
