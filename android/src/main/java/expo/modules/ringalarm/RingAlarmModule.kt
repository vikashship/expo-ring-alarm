package expo.modules.ringalarm

import android.content.Context
import android.os.Handler
import android.os.Looper
import expo.modules.kotlin.exception.CodedException
import expo.modules.kotlin.exception.Exceptions
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition
import org.json.JSONArray
import org.json.JSONObject

internal class RingConfigException(cause: Throwable) :
  CodedException("ERR_RING_ALARM_CONFIG", "expo-ring-alarm: ${cause.message}", cause)

class RingAlarmModule : Module() {
  private val context: Context
    get() = appContext.reactContext?.applicationContext ?: throw Exceptions.ReactContextLost()

  override fun definition() = ModuleDefinition {
    Name("RingAlarm")
    Events("onChange")

    OnCreate {
      RingEngine.onChange = { sendEvent("onChange", emptyMap<String, Any>()) }
      RingStatus.noticeStoppedApp(context)
      RingEngine.endOverdue(context)
      RingServer.resume(context)
    }
    OnActivityEntersForeground {
      RingEngine.setAppVisible(context, true)
      RingStatus.noticeStoppedApp(context)
    }
    OnActivityEntersBackground { RingEngine.setAppVisible(context, false) }
    OnDestroy {
      appContext.reactContext?.let { RingEngine.setAppVisible(it.applicationContext, false) }
      RingEngine.onChange = null
    }

    /** Only the keys that are there change something. A null takes the setting away. */
    AsyncFunction("configure") { json: String ->
      val c = context
      val o = JSONObject(json)
      if (o.has("defaults")) RingConfig.setDefaults(c, o.optJSONObject("defaults"))
      if (o.has("volume")) {
        RingStore.setVolume(c, o.optInt("volume").coerceIn(0, 100))
        if (RingStore.ringing(c).isNotEmpty()) RingEngine.refresh(c) // heard at once
      }
      if (o.has("server")) {
        val server = o.optJSONObject("server")
        try {
          if (server == null) RingServer.clear(c) else RingServer.configure(c, server)
        } catch (e: Exception) {
          throw RingConfigException(e)
        }
      }
    }
    Function("getVolume") { RingStore.volume(context) }
    AsyncFunction("reset") { RingEngine.reset(context) }
    AsyncFunction("checkIn") { RingServer.checkIn(context) }

    AsyncFunction("ring") { json: String ->
      RingConfig.alert(context, JSONObject(json))?.let { RingEngine.ring(context, it) } ?: false
    }
    // Native, because React Native stops JS timers while the screen is off.
    AsyncFunction("ringAfter") { json: String, delayMs: Double ->
      val c = context
      val alert = JSONObject(json)
      Handler(Looper.getMainLooper()).postDelayed(
        { RingConfig.alert(c, alert)?.let { RingEngine.ring(c, it) } }, delayMs.toLong()
      )
      Unit
    }
    AsyncFunction("stop") { id: String -> RingEngine.stop(context, id) }
    AsyncFunction("stopAll") { RingEngine.stopAll(context) }
    AsyncFunction("silence") { id: String -> RingEngine.silence(context, id) }
    AsyncFunction("silenceUntil") { until: Double -> RingEngine.silenceUntil(context, until.toLong()) }
    Function("getSilencedUntil") { RingStore.silencedUntil(context).toDouble() }

    Function("getRingingIds") { RingStore.ringing(context).map { it.id } }
    Function("getAlerts") {
      val ringing = RingStore.ringing(context).map { it.id }.toSet()
      val now = System.currentTimeMillis()
      JSONArray(RingStore.alerts(context).map {
        it.toJson().put("isRinging", it.id in ringing)
          .apply { if (it.snoozedUntil > now) put("snoozedUntil", it.snoozedUntil) }
      }).toString()
    }
    Function("takeActions") { synchronized(RingEngine) { RingStore.takeActions(context) } }

    Function("getStatus") { RingStatus.read(context) }
    AsyncFunction("openSettings") { kind: String -> RingStatus.openSettings(context, kind) }
    Function("setAutostartConfirmed") { confirmed: Boolean -> RingStore.setAutostartConfirmed(context, confirmed) }
  }
}
