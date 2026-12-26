package expo.modules.ringalarm

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.app.Activity
import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Chronometer
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

/** The full screen, also over the lock screen. Plain Android views, so it needs no JS. */
class RingActivity : Activity() {
  private val handler = Handler(Looper.getMainLooper())
  private var shown: RingAlert? = null
  private var shownCount = 0
  private var pulse: ValueAnimator? = null

  // Follows the list: moves on to the next alert, or closes when nothing rings.
  private val follow = object : Runnable {
    override fun run() {
      render()
      if (!isFinishing) handler.postDelayed(this, 500)
    }
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
      setShowWhenLocked(true)
      setTurnScreenOn(true)
    } else {
      @Suppress("DEPRECATION")
      window.addFlags(
        WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
      )
    }
    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    WindowCompat.setDecorFitsSystemWindows(window, false)
    @Suppress("DEPRECATION")
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
      window.statusBarColor = Color.TRANSPARENT
      window.navigationBarColor = Color.TRANSPARENT
    }
    WindowCompat.getInsetsController(window, window.decorView).apply {
      isAppearanceLightStatusBars = false
      isAppearanceLightNavigationBars = false
    }
    openIfAsked(intent)
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    openIfAsked(intent)
  }

  /** The notification's Open goes through here: Android forbids it from a receiver. */
  private fun openIfAsked(intent: Intent) {
    if (intent.action != OPEN) return
    val alert = RingStore.ringing(this).find { it.id == intent.getStringExtra(RingActionReceiver.EXTRA_ID) }
    open(alert)
  }

  override fun onStart() {
    super.onStart()
    isVisible = true
    pulse?.start()
    handler.post(follow)
  }

  override fun onStop() {
    isVisible = false
    handler.removeCallbacksAndMessages(null)
    pulse?.cancel()
    super.onStop()
  }

  private fun render() {
    val alerts = RingStore.ringing(this)
    val top = alerts.firstOrNull() ?: return finish()
    if (top == shown && alerts.size == shownCount) return
    shown = top
    shownCount = alerts.size

    val color = RingConfig.color(this, top)
    val root = LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL
      // Darker than the alert colour, so white text is readable on any of them.
      background = GradientDrawable(
        GradientDrawable.Orientation.TOP_BOTTOM,
        intArrayOf(ColorUtils.blendARGB(color, Color.BLACK, 0.25f), ColorUtils.blendARGB(color, Color.BLACK, 0.6f))
      )
    }
    ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
      val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
      view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
      insets
    }
    // Long text scrolls; the two buttons always stay in view.
    root.addView(
      ScrollView(this).apply {
        isFillViewport = true
        isVerticalScrollBarEnabled = false
        addView(content(top, alerts.size))
      },
      LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
    )
    root.addView(buttons(top, color))
    setContentView(root)
  }

  private fun content(alert: RingAlert, count: Int) = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    gravity = Gravity.CENTER
    setPadding(dp(24), dp(16), dp(24), dp(16))
    addView(bell())
    if (alert.label.isNotEmpty()) {
      addView(text(alert.label, 15f, bold = true, top = 16).apply {
        background = GradientDrawable().apply {
          cornerRadius = dp(20).toFloat()
          setColor(0x33FFFFFF)
        }
        setPadding(dp(14), dp(6), dp(14), dp(6))
      })
    }
    addView(text(alert.title, 30f, bold = true, top = 12))
    if (alert.body.isNotEmpty()) addView(text(alert.body, 17f, top = 6))
    alert.details.forEachIndexed { i, line ->
      addView(text(line, 20f, bold = true, top = if (i == 0) 20 else 4).apply {
        maxLines = 4
        ellipsize = TextUtils.TruncateAt.END
      })
    }
    addView(Chronometer(context).apply {
      base = SystemClock.elapsedRealtime() - (System.currentTimeMillis() - alert.startedAt).coerceAtLeast(0)
      format = RingConfig.waitingLabel(context).replace("%", "%%") + " %s"
      textSize = 16f
      setTextColor(0xDDFFFFFF.toInt())
      layoutParams = wrap(20)
      start()
    })
    if (count > 1) addView(text("+${count - 1}", 15f, bold = true, top = 8))
  }

  /** A bell with a wave spreading from it, like a ringing phone. */
  private fun bell(): View {
    val wave = View(this).apply { background = circle(0x55FFFFFF) }
    val icon = ImageView(this).apply {
      setImageResource(R.drawable.ring_alarm_bell)
      background = circle(0x40FFFFFF)
      setPadding(dp(22), dp(22), dp(22), dp(22))
    }
    pulse?.cancel()
    pulse = ObjectAnimator.ofPropertyValuesHolder(
      wave,
      PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.55f),
      PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.55f),
      PropertyValuesHolder.ofFloat(View.ALPHA, 1f, 0f)
    ).apply {
      duration = 1400
      repeatCount = ValueAnimator.INFINITE
      start()
    }
    return FrameLayout(this).apply {
      addView(wave, FrameLayout.LayoutParams(dp(88), dp(88), Gravity.CENTER))
      addView(icon, FrameLayout.LayoutParams(dp(88), dp(88), Gravity.CENTER))
      layoutParams = LinearLayout.LayoutParams(dp(140), dp(140))
    }
  }

  private fun buttons(alert: RingAlert, color: Int) = LinearLayout(this).apply {
    setPadding(dp(16), dp(8), dp(16), dp(24))
    val half = { LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f) }
    addView(button(RingConfig.silenceLabel(context), R.drawable.ring_alarm_silence, 0x40FFFFFF, Color.WHITE) {
      RingEngine.act(applicationContext, alert.id, "silence")
      render()
    }, half())
    addView(button(RingConfig.openLabel(context), R.drawable.ring_alarm_open, Color.WHITE, color) { open(alert) }, half())
  }

  private fun button(label: String, icon: Int, fill: Int, tint: Int, onClick: () -> Unit) =
    LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL
      gravity = Gravity.CENTER_HORIZONTAL
      contentDescription = label
      isFocusable = true
      setOnClickListener { onClick() }
      addView(ImageView(context).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(tint)
        background = RippleDrawable(ColorStateList.valueOf(0x33000000), circle(fill), circle(Color.WHITE))
        isDuplicateParentStateEnabled = true
        setPadding(dp(20), dp(20), dp(20), dp(20))
      }, LinearLayout.LayoutParams(dp(76), dp(76)))
      addView(text(label, 17f, bold = true, top = 10))
    }

  /** Asks to unlock first. The ring goes on until the app really opens. */
  private fun open(alert: RingAlert?) {
    val keyguard = getSystemService(KeyguardManager::class.java)
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !keyguard.isKeyguardLocked) return openNow(alert)
    keyguard.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
      override fun onDismissSucceeded() = openNow(alert)
    })
  }

  private fun openNow(alert: RingAlert?) {
    val app = packageManager.getLaunchIntentForPackage(packageName)
    // Limited to this app, so a push can never open anything else.
    val link = alert?.url?.ifEmpty { null }
      ?.let { Intent(Intent.ACTION_VIEW, Uri.parse(it)).setPackage(packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
    try {
      (link ?: app)?.let { startActivity(it) }
    } catch (e: ActivityNotFoundException) {
      Log.w(RingEngine.TAG, "this app does not open ${alert?.url}", e)
      app?.let { startActivity(it) }
    }
    if (alert != null) RingEngine.act(applicationContext, alert.id, "open")
    finish()
  }

  private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

  private fun circle(fill: Int) = GradientDrawable().apply {
    shape = GradientDrawable.OVAL
    setColor(fill)
  }

  private fun wrap(top: Int) = LinearLayout.LayoutParams(
    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
  ).apply { topMargin = dp(top) }

  private fun text(value: String, size: Float, bold: Boolean = false, top: Int) = TextView(this).apply {
    text = value
    textSize = size
    gravity = Gravity.CENTER
    setTextColor(Color.WHITE)
    if (bold) setTypeface(typeface, Typeface.BOLD)
    layoutParams = wrap(top)
  }

  companion object {
    const val SHOW = "expo.modules.ringalarm.SHOW"
    const val OPEN = "expo.modules.ringalarm.OPEN"

    @Volatile var isVisible = false
      private set
  }
}
