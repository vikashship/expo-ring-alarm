package expo.modules.ringalarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Gets every FCM message, also when the app is closed. Handles only those with "ringAlarm". */
class RingPushReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    val json = intent.getStringExtra("ringAlarm") ?: return
    RingEngine.handlePush(context.applicationContext, json)
  }
}

/** Buttons and swipes on the notification. */
class RingActionReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    val c = context.applicationContext
    when (intent.action) {
      SILENCE -> intent.getStringExtra(EXTRA_ID)?.let { RingEngine.act(c, it, "silence") }
      SHOW_AGAIN -> RingEngine.refresh(c)
    }
  }

  companion object {
    const val SILENCE = "expo.modules.ringalarm.SILENCE"
    const val SHOW_AGAIN = "expo.modules.ringalarm.SHOW_AGAIN"
    const val EXTRA_ID = "id"
  }
}
