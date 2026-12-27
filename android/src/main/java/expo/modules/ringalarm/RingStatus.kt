package expo.modules.ringalarm

import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Process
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
    val needsAutostart = Build.MANUFACTURER.lowercase() in AUTOSTART_BRANDS
    val autostart = when (if (needsAutostart) xiaomiAllows(c, XIAOMI_AUTOSTART) else true) {
      true -> if (needsAutostart) "on" else "notNeeded"
      false -> "off"
      null -> if (RingStore.autostartConfirmed(c)) "confirmed" else "unknown"
    }
    val status = mapOf(
      "notifications" to
        (compat.areNotificationsEnabled() && channel?.importance != NotificationManagerCompat.IMPORTANCE_NONE),
      "fullScreen" to
        (canUseFullScreen(all) && xiaomiAllows(c, XIAOMI_SHOW_ON_LOCK_SCREEN) != false),
      "batteryUnrestricted" to
        c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName),
      "totalSilence" to (all.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_NONE),
      "needsAutostart" to needsAutostart,
      "autostart" to autostart,
      "manufacturer" to Build.MANUFACTURER,
      "model" to Build.MODEL,
      "osVersion" to Build.VERSION.RELEASE
    )
    // In the order in which they matter.
    val problems = listOfNotNull(
      "notifications".takeIf { status[it] == false },
      "dnd".takeIf { status["totalSilence"] == true },
      "autostart".takeIf { autostart == "off" || autostart == "unknown" },
      "battery".takeIf { status["batteryUnrestricted"] == false },
      "fullScreen".takeIf { status[it] == false }
    )
    return status + ("problems" to problems)
  }

  private fun canUseFullScreen(all: NotificationManager) =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE || all.canUseFullScreenIntent()

  // Xiaomi's own permissions, kept as extra Android app-ops. Not documented by Xiaomi.
  private const val XIAOMI_AUTOSTART = 10008
  private const val XIAOMI_SHOW_ON_LOCK_SCREEN = 10020

  /** Null when the phone does not tell: another brand, or a system without this permission. */
  private fun xiaomiAllows(c: Context, op: Int): Boolean? {
    if (!Build.MANUFACTURER.equals("xiaomi", ignoreCase = true)) return null
    return try {
      val check = AppOpsManager::class.java
        .getMethod("checkOpNoThrow", Int::class.java, Int::class.java, String::class.java)
      when (check.invoke(c.getSystemService(AppOpsManager::class.java), op, Process.myUid(), c.packageName)) {
        AppOpsManager.MODE_ALLOWED -> true
        AppOpsManager.MODE_IGNORED, AppOpsManager.MODE_ERRORED -> false
        else -> null
      }
    } catch (_: Exception) {
      null
    }
  }

  /** The person opened the app. If the phone had stopped it, do not believe that autostart is on. */
  fun noticeStoppedApp(c: Context) {
    // Only regular check-ins make a long silence mean something.
    if (!RingServer.checksIn(c)) return
    RingStore.markRunning(c)
    val power = c.getSystemService(PowerManager::class.java)
    // With battery limits a long gap proves nothing about autostart.
    if (RingStore.takeGapEndedByOpening(c) && power.isIgnoringBatteryOptimizations(c.packageName)) {
      RingStore.setAutostartConfirmed(c, false)
    }
  }

  fun openSettings(c: Context, kind: String): Boolean {
    val app = Uri.parse("package:${c.packageName}")
    val intents = when (kind) {
      "notifications" -> listOf(
        Intent("android.settings.APP_NOTIFICATION_SETTINGS")
          .putExtra("android.provider.extra.APP_PACKAGE", c.packageName)
      )
      "fullScreen" ->
        if (!canUseFullScreen(c.getSystemService(NotificationManager::class.java))) {
          listOf(Intent("android.settings.MANAGE_APP_USE_FULL_SCREEN_INTENT", app))
        } else {
          // Allowed by Android, so Xiaomi's "Show on Lock screen" is what is off.
          listOf(
            Intent("miui.intent.action.APP_PERM_EDITOR").setPackage("com.miui.securitycenter")
              .putExtra("extra_pkgname", c.packageName)
          )
        }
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
