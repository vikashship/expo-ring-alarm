package expo.modules.ringalarm

import android.Manifest
import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat

/** The phone settings that decide whether an alert is heard. */
internal object RingStatus {
  private val AUTOSTART_BRANDS = setOf(
    "xiaomi", "redmi", "poco", "vivo", "iqoo", "oppo", "realme", "oneplus",
    "huawei", "honor", "tecno", "infinix", "itel", "asus"
  )

  // These screens have no public API; the names are the makers' own. Newer systems keep some of
  // them to themselves, so each is checked first. Every package is also in the manifest's <queries>.
  private val AUTOSTART = listOf(
    "com.miui.securitycenter" to "com.miui.permcenter.autostart.AutoStartManagementActivity",
    "com.vivo.permissionmanager" to "com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
    "com.iqoo.secure" to "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager",
    "com.oplus.safecenter" to "com.oplus.safecenter.startupapp.view.StartupAppListActivity",
    "com.coloros.safecenter" to "com.coloros.safecenter.startupapp.StartupAppListActivity",
    "com.coloros.safecenter" to "com.coloros.safecenter.permission.startup.StartupAppListActivity",
    "com.oppo.safe" to "com.oppo.safe.permission.startup.StartupAppListActivity",
    "com.oneplus.security" to "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity",
    "com.huawei.systemmanager" to "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
    "com.hihonor.systemmanager" to "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
    "com.transsion.phonemaster" to "com.cyin.himgr.autostart.AutoStartActivity",
    "com.asus.mobilemanager" to "com.asus.mobilemanager.autostart.AutoStartActivity"
  ).map { (pkg, screen) -> ComponentName(pkg, screen) }

  private fun canOpen(c: Context, screen: ComponentName): Boolean = try {
    val info = c.packageManager.getActivityInfo(screen, 0)
    info.exported && info.isEnabled &&
      (info.permission == null || c.checkSelfPermission(info.permission) == PackageManager.PERMISSION_GRANTED)
  } catch (_: PackageManager.NameNotFoundException) {
    false
  }

  /**
   * "Total silence" mutes alarms, and so does a Do Not Disturb that lets only some things through
   * when alarms are not among them. The system then mutes the alarm sound itself.
   */
  private fun mutesAlarms(c: Context, all: NotificationManager) =
    all.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_NONE ||
      (all.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_PRIORITY &&
        c.getSystemService(AudioManager::class.java).isStreamMute(AudioManager.STREAM_ALARM))

  /** The person chose "Restricted": Android starts nothing of this app while it is closed. */
  private fun isBackgroundRestricted(c: Context) =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
      c.getSystemService(ActivityManager::class.java).isBackgroundRestricted

  /** Without Wi-Fi the app then cannot reach the server in the background. */
  private fun isDataLimited(c: Context) =
    c.getSystemService(ConnectivityManager::class.java).restrictBackgroundStatus ==
      ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED

  /** The app chose it in the plugin options, or left it out. */
  private fun declares(c: Context, permission: String) =
    c.packageManager.getPackageInfo(c.packageName, PackageManager.GET_PERMISSIONS)
      .requestedPermissions?.contains(permission) == true

  /** In percent, as the person set it: a ring raises the volume, and puts it back when it ends. */
  private fun alarmVolume(c: Context): Int {
    val audio = c.getSystemService(AudioManager::class.java)
    val before = RingStore.volumeBefore(c)
    val now = if (before >= 0) before else audio.getStreamVolume(AudioManager.STREAM_ALARM)
    return now * 100 / audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)
  }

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
      "backgroundRestricted" to isBackgroundRestricted(c),
      "dataSaver" to isDataLimited(c),
      "totalSilence" to mutesAlarms(c, all),
      "alarmVolume" to alarmVolume(c),
      "exactAlarms" to RingWake.isExact(c),
      "needsAutostart" to needsAutostart,
      "autostartScreen" to (needsAutostart && AUTOSTART.any { canOpen(c, it) }),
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
      "dataSaver".takeIf { status[it] == true },
      // Not for an app that does without it, see the option "fullScreen".
      "fullScreen".takeIf { status[it] == false && declares(c, Manifest.permission.USE_FULL_SCREEN_INTENT) }
    )
    return status + ("problems" to problems)
  }

  /** Also Redmi and POCO phones name it as their maker. */
  private val isXiaomi = Build.MANUFACTURER.equals("xiaomi", ignoreCase = true)

  private fun canUseFullScreen(all: NotificationManager) =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE || all.canUseFullScreenIntent()

  // Xiaomi's own permissions, kept as extra Android app-ops. Not documented by Xiaomi.
  private const val XIAOMI_AUTOSTART = 10008
  private const val XIAOMI_SHOW_ON_LOCK_SCREEN = 10020

  /** Null when the phone does not tell: another brand, or a system without this permission. */
  private fun xiaomiAllows(c: Context, op: Int): Boolean? {
    if (!isXiaomi) return null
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
      "notifications" -> {
        val ofApp = Intent("android.settings.APP_NOTIFICATION_SETTINGS")
        val ofChannel = Intent("android.settings.CHANNEL_NOTIFICATION_SETTINGS")
          .putExtra("android.provider.extra.CHANNEL_ID", RingNotifications.CHANNEL)
        // Allowed for the app, so it is our channel that is off.
        val compat = NotificationManagerCompat.from(c)
        val isChannelOff =
          compat.getNotificationChannelCompat(RingNotifications.CHANNEL)?.importance == NotificationManagerCompat.IMPORTANCE_NONE
        (if (compat.areNotificationsEnabled() && isChannelOff) listOf(ofChannel, ofApp) else listOf(ofApp))
          .map { it.putExtra("android.provider.extra.APP_PACKAGE", c.packageName) }
      }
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
          listOfNotNull(
            // The app's own battery page, where "Unrestricted" is. Older systems only have the list.
            Intent("android.settings.VIEW_ADVANCED_POWER_USAGE_DETAIL", app)
              // On a Xiaomi only the list changes what Android itself reports.
              .takeIf { Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !isXiaomi },
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
          )
        }
      "dataSaver" -> listOf(Intent(Settings.ACTION_IGNORE_BACKGROUND_DATA_RESTRICTIONS_SETTINGS, app))
      "dnd" -> listOf(Intent("android.settings.ZEN_MODE_SETTINGS"))
      "volume" -> listOf(Intent(Settings.ACTION_SOUND_SETTINGS))
      "exactAlarms" -> listOf(Intent("android.settings.REQUEST_SCHEDULE_EXACT_ALARM", app))
      "autostart" -> AUTOSTART.filter { canOpen(c, it) }.map { Intent().setComponent(it) } +
        listOf(Intent("miui.intent.action.OP_AUTO_START").addCategory(Intent.CATEGORY_DEFAULT)).filter { isXiaomi }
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
