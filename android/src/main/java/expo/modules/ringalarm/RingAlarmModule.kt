package expo.modules.ringalarm

import android.content.Context
import android.os.Handler
import android.os.Looper
import expo.modules.kotlin.exception.Exceptions
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition
import org.json.JSONObject

class RingAlarmModule : Module() {
  private val context: Context
    get() = appContext.reactContext?.applicationContext ?: throw Exceptions.ReactContextLost()

  override fun definition() = ModuleDefinition {
    Name("RingAlarm")
    Events("onChange")

    OnCreate { RingEngine.onChange = { sendEvent("onChange", emptyMap<String, Any>()) } }
    OnDestroy { RingEngine.onChange = null }

    AsyncFunction("ring") { json: String ->
      RingAlert.fromJson(JSONObject(json))?.let { RingEngine.ring(context, it) } ?: false
    }
    // Native, because React Native stops JS timers while the screen is off.
    AsyncFunction("ringAfter") { json: String, delayMs: Double ->
      val c = context
      RingAlert.fromJson(JSONObject(json))?.let {
        Handler(Looper.getMainLooper()).postDelayed({ RingEngine.ring(c, it) }, delayMs.toLong())
      }
      Unit
    }
    AsyncFunction("stop") { id: String -> RingEngine.stop(context, id) }
    AsyncFunction("stopAll") { RingEngine.stopAll(context) }
    Function("getRingingIds") { RingStore.ringing(context).map { it.id } }
    Function("takeActions") { RingStore.takeActions(context) }
    Function("getStatus") { RingStatus.read(context) }
    AsyncFunction("openSettings") { kind: String -> RingStatus.openSettings(context, kind) }
  }
}
