package expo.modules.ringalarm

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import kotlin.math.abs

/**
 * A push says in server time when its alert began. On a phone whose clock is wrong, that alert
 * would look over before it rang, or ring for too long. So server time is turned into this phone's
 * time first.
 *
 * What is remembered is the server's time when the phone started. It stays right when the user, or
 * the network, corrects the clock.
 */
internal object RingClock {
  private const val TOLERANCE_MS = 5_000L

  /** The phone counts the time since its start a little too fast or slow: at most 1 in this many. */
  private const val DRIFT = 5_000L

  /** `date` is from an answer of the app's server, asked for and received at these elapsedRealtime()s. */
  fun learn(c: Context, date: Long, asked: Long, received: Long) {
    if (date <= 0 || received - asked > 10_000) return
    // The header has whole seconds.
    RingStore.setServerStart(c, date + 500 - (asked + received) / 2, received, bootCount(c))
  }

  /** Server time as this phone's clock would show it. */
  fun toPhone(c: Context, time: Long): Long {
    val ahead = phoneAhead(c)
    if (ahead != 0L) Log.w(RingEngine.TAG, "this phone's clock is wrong by ${ahead / 1000} s, so the push's time was corrected")
    return time + ahead
  }

  /** 0 when the clock is right, or when nothing tells. Negative when it is behind. */
  private fun phoneAhead(c: Context): Long {
    val now = System.currentTimeMillis()
    val running = SystemClock.elapsedRealtime()
    val learned = RingStore.serverStart(c, bootCount(c))
    val real = if (learned != null) learned.first + running else networkTime() ?: return 0
    val drift = if (learned != null) (running - learned.second) / DRIFT else 0
    return (now - real).takeIf { abs(it) > TOLERANCE_MS + drift } ?: 0
  }

  /** Android's own time from the internet, which it has also when the user set the clock by hand. */
  private fun networkTime(): Long? = try {
    if (Build.VERSION.SDK_INT >= 33) SystemClock.currentNetworkTimeClock().millis() else null
  } catch (_: RuntimeException) {
    null // DateTimeException: not known yet. Android 7 does not have that class
  }

  // A clock that is corrected a little all the time is not a change.
  private const val CHANGE_MS = 1_000L

  /** What the clock says at the phone's start, and which start that was. */
  fun anchor(c: Context): Pair<Long, Int> =
    System.currentTimeMillis() - SystemClock.elapsedRealtime() to bootCount(c)

  /**
   * How far someone moved the clock while alerts wait, told once. 0 after a restart: how long the
   * phone was off is not known.
   */
  fun moved(c: Context): Long {
    val (start, boot) = RingStore.clockAnchor(c) ?: return 0
    val now = anchor(c)
    val moved = if (now.second == boot) now.first - start else 0
    if (now.second != boot || abs(moved) >= CHANGE_MS) RingStore.setClockAnchor(c, now)
    return moved.takeIf { abs(it) >= CHANGE_MS } ?: 0
  }

  private fun bootCount(c: Context) = Settings.Global.getInt(c.contentResolver, Settings.Global.BOOT_COUNT, -1)
}
