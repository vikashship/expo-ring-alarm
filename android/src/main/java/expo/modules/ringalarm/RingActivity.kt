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
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

/** The full screen, also over the lock screen. Plain Android views, so it needs no JS. */
class RingActivity : Activity() {
  private var shown: Shown? = null
  private var pulse: ValueAnimator? = null

  /** Everything the screen depends on. The same again means there is nothing to draw. */
  private data class Shown(
    val alert: RingAlert, val others: List<RingAlert>, val locked: Boolean, val waiting: String?, val failure: String?
  )

  /** The one the person picked from the list of others. */
  private var chosen: String? = null

  // Follows the list: moves on to the next alert, or closes when nothing rings.
  private val follow = { render() }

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
    if (savedInstanceState == null) actIfAsked(intent) // not again after Android recreated the screen
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    actIfAsked(intent)
  }

  /** Notification buttons that unlock or open the app go through here: a receiver may not. */
  private fun actIfAsked(intent: Intent) {
    val alert = RingStore.alerts(this).find { it.id == intent.getStringExtra(RingActionReceiver.EXTRA_ID) }
    when (intent.action) {
      OPEN -> open(alert)
      PRESS -> {
        val button = alert?.buttons?.find { it.id == intent.getStringExtra(RingActionReceiver.EXTRA_BUTTON) }
        if (alert != null && button != null) press(alert, button)
      }
    }
  }

  override fun onStart() {
    super.onStart()
    isVisible = true
    RingEngine.onScreenChange = follow
    // Now the service may play, with the chosen volume and the rest.
    if (RingNotifications.isFallbackShown(this)) RingEngine.refresh(applicationContext)
    pulse?.start()
    render()
  }

  /** Also when the phone was unlocked meanwhile: a private alert may show everything now. */
  override fun onWindowFocusChanged(hasFocus: Boolean) {
    super.onWindowFocusChanged(hasFocus)
    if (hasFocus) render()
  }

  override fun onStop() {
    isVisible = false
    if (RingEngine.onScreenChange === follow) RingEngine.onScreenChange = null
    pulse?.cancel()
    super.onStop()
  }

  override fun onDestroy() {
    pulse?.cancel()
    super.onDestroy()
  }

  private fun render() {
    if (isFinishing) return
    val alerts = RingStore.ringing(this)
    val top = alerts.find { it.id == chosen } ?: alerts.firstOrNull() ?: return finish()
    val locked = getSystemService(KeyguardManager::class.java).isKeyguardLocked
    // Without what changes with every repeated push but does not show.
    val visible = { a: RingAlert -> a.copy(hasRung = true, receivedAt = 0, sentAt = 0) }
    val others = alerts.filter { it.id != top.id }.map(visible)
    val now = Shown(visible(top), others, locked, RingEngine.waiting[top.id], RingEngine.failures[top.id])
    if (now == shown) return
    shown = now

    val color = RingConfig.color(this, top)
    val plain = RingConfig.parse(top.backgroundColor)
    ink = RingConfig.parse(top.textColor)
      ?: if (plain != null && ColorUtils.calculateLuminance(plain) > 0.45) Color.BLACK else Color.WHITE
    WindowCompat.getInsetsController(window, window.decorView).apply {
      val isLight = ColorUtils.calculateLuminance(ink) < 0.5
      isAppearanceLightStatusBars = isLight
      isAppearanceLightNavigationBars = isLight
    }
    val root = LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL
      // Darker than the alert colour, so white text is readable on any of them.
      background = GradientDrawable(
        GradientDrawable.Orientation.TOP_BOTTOM,
        if (plain != null) intArrayOf(plain, plain)
        else intArrayOf(ColorUtils.blendARGB(color, Color.BLACK, 0.25f), ColorUtils.blendARGB(color, Color.BLACK, 0.6f))
      )
    }
    ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
      val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
      view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
      insets
    }
    // Long text scrolls; the buttons always stay in view.
    root.addView(
      ScrollView(this).apply {
        isFillViewport = true
        isVerticalScrollBarEnabled = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) defaultFocusHighlightEnabled = false
        addView(content(now))
      },
      LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
    )
    if (top.buttons.isNotEmpty()) root.addView(ownButtons(now, color))
    root.addView(buttons(top, color))
    setContentView(root)
  }

  private var ink = Color.WHITE
  private fun ink(alpha: Int) = ColorUtils.setAlphaComponent(ink, alpha)

  private fun content(now: Shown) = LinearLayout(this).apply {
    val alert = now.alert
    val hidden = alert.isPrivate && now.locked
    orientation = LinearLayout.VERTICAL
    gravity = Gravity.CENTER
    setPadding(dp(24), dp(16), dp(24), dp(16))
    addView(picture())
    if (alert.label.isNotEmpty()) {
      addView(text(alert.label, 15f, bold = true, top = 16).apply {
        background = GradientDrawable().apply {
          cornerRadius = dp(20).toFloat()
          setColor(ink(0x33))
        }
        setPadding(dp(14), dp(6), dp(14), dp(6))
      })
    }
    addView(text(alert.title, 30f, bold = true, top = 12))
    if (alert.body.isNotEmpty() && !hidden) addView(text(alert.body, 17f, top = 6))
    if (!hidden) alert.details.forEachIndexed { i, line ->
      addView(text(line, 20f, bold = true, top = if (i == 0) 20 else 4).apply {
        maxLines = 4
        ellipsize = TextUtils.TruncateAt.END
      })
    }
    addView(Chronometer(context).apply {
      val left = alert.countdown && alert.endsAt > 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N
      val from = if (left) alert.endsAt else alert.startedAt.coerceAtMost(System.currentTimeMillis())
      base = SystemClock.elapsedRealtime() + (from - System.currentTimeMillis())
      if (left && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) isCountDown = true
      format = RingConfig.waitingLabel(context, alert).replace("%", "%%") + " %s"
      textSize = 16f
      setTextColor(ink(0xDD))
      layoutParams = wrap(20)
      start()
    })
    now.others.take(RingNotifications.MAX_OTHERS).forEachIndexed { i, other -> addView(otherRow(other, now.locked, if (i == 0) 20 else 8)) }
    val more = now.others.size - RingNotifications.MAX_OTHERS
    if (more > 0) addView(text("+$more", 15f, bold = true, top = 8))
    now.failure?.let { why ->
      addView(text(why, 16f, bold = true, top = 16).apply {
        setTextColor(Color.BLACK)
        background = GradientDrawable().apply {
          cornerRadius = dp(12).toFloat()
          setColor(0xFFFDE68A.toInt())
        }
        setPadding(dp(14), dp(10), dp(14), dp(10))
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_ASSERTIVE
      })
    }
  }

  /** Rings at the same time. A tap brings it to the front, with its own buttons. */
  private fun otherRow(alert: RingAlert, locked: Boolean, top: Int) = LinearLayout(this).apply {
    gravity = Gravity.CENTER_VERTICAL
    minimumHeight = dp(52)
    setPadding(dp(14), dp(8), dp(14), dp(8))
    val shape = { fill: Int -> GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(fill) } }
    background = RippleDrawable(ColorStateList.valueOf(ink(0x33)), shape(ink(0x26)), shape(Color.WHITE))
    isFocusable = true
    setOnClickListener {
      chosen = alert.id
      render()
    }
    addView(View(context).apply {
      background = circle(RingConfig.color(context, alert)).apply { setStroke(dp(2), ink) }
    }, square(16))
    val words = listOf(alert.title, if (alert.isPrivate && locked) "" else alert.body).filter { it.isNotEmpty() }
    addView(text(words.joinToString("\n"), 16f, bold = true, top = 0).apply {
      gravity = Gravity.START
      layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    })
    addView(ImageView(context).apply {
      setImageResource(R.drawable.ring_alarm_open)
      imageTintList = ColorStateList.valueOf(ink)
    }, LinearLayout.LayoutParams(dp(18), dp(18)))
    layoutParams = LinearLayout.LayoutParams(
      LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = dp(top) }
  }

  /** The app's logo, or a bell, with a wave spreading from it like a ringing phone. */
  private fun picture(): View {
    val logo = RingConfig.logo(this)
    val wave = View(this).apply { background = circle(ink(0x55)) }
    val icon = ImageView(this).apply {
      if (logo != null) {
        setImageResource(logo)
        scaleType = ImageView.ScaleType.CENTER_CROP
        background = circle(Color.WHITE)
        clipToOutline = true
      } else {
        setImageResource(R.drawable.ring_alarm_bell)
        imageTintList = ColorStateList.valueOf(ink)
        background = circle(ink(0x40))
        setPadding(dp(22), dp(22), dp(22), dp(22))
      }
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

  /** The app's own buttons, wide, above Silence and Open. */
  private fun ownButtons(now: Shown, color: Int) = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    setPadding(dp(24), dp(4), dp(24), dp(12))
    for (b in now.alert.buttons) {
      val own = RingConfig.parse(b.color)
      val fill = own ?: ink
      val tint = when {
        own == null -> if (ink == Color.WHITE) ColorUtils.blendARGB(color, Color.BLACK, 0.25f) else Color.WHITE
        ColorUtils.calculateLuminance(own) > 0.45 -> Color.BLACK
        else -> Color.WHITE
      }
      val shape = { fillColor: Int -> GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(fillColor) } }
      addView(LinearLayout(context).apply {
        gravity = Gravity.CENTER
        minimumHeight = dp(60)
        setPadding(dp(16), dp(10), dp(16), dp(10))
        background = RippleDrawable(ColorStateList.valueOf(0x33000000), shape(fill), shape(Color.WHITE))
        contentDescription = b.label
        isFocusable = true
        // One answer at a time.
        isEnabled = now.waiting == null
        alpha = if (now.waiting == null || now.waiting == b.id) 1f else 0.45f
        if (now.waiting == b.id) {
          addView(ProgressBar(context).apply { indeterminateTintList = ColorStateList.valueOf(tint) }, square(24))
        } else {
          RingConfig.buttonIcon(b.icon)?.let { icon ->
            addView(ImageView(context).apply {
              setImageResource(icon)
              imageTintList = ColorStateList.valueOf(tint)
            }, square(24))
          }
        }
        addView(text(b.label, 19f, bold = true, top = 0).apply { setTextColor(tint) })
        setOnClickListener { press(now.alert, b) }
      }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        .apply { topMargin = dp(10) })
    }
  }

  private fun square(size: Int) = LinearLayout.LayoutParams(dp(size), dp(size)).apply { marginEnd = dp(10) }

  private fun buttons(alert: RingAlert, color: Int) = LinearLayout(this).apply {
    setPadding(dp(16), dp(8), dp(16), dp(24))
    val half = { LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f) }
    if (RingNotifications.canSilence(alert)) {
      addView(button(RingConfig.silenceLabel(context, alert), R.drawable.ring_alarm_silence, ink(0x40), ink) {
        RingEngine.silence(applicationContext, alert.id)
      }, half())
    }
    if (alert.showOpen) {
      val tint = if (ink == Color.WHITE) color else Color.WHITE
      addView(button(RingConfig.openLabel(context, alert), R.drawable.ring_alarm_open, ink, tint) { open(alert) }, half())
    }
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

  private fun press(alert: RingAlert, button: RingButton) {
    val go = {
      RingEngine.press(applicationContext, alert.id, button.id) {
        if (button.opensApp) launch(button.url.ifEmpty { alert.url })
        render()
      }
    }
    if (button.needsScreen) unlocked(go) else go()
  }

  /** The ring goes on until the app really opens, and a `persistent` one also after that. */
  private fun open(alert: RingAlert?) = unlocked {
    launch(alert?.url ?: "")
    if (alert != null) RingEngine.opened(applicationContext, alert.id)
    finish()
  }

  /** Asks to unlock first. Nothing happens when the person does not. */
  private fun unlocked(work: () -> Unit) {
    val keyguard = getSystemService(KeyguardManager::class.java)
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !keyguard.isKeyguardLocked) return work()
    keyguard.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
      override fun onDismissSucceeded() = work()
    })
  }

  private fun launch(url: String) {
    val app = packageManager.getLaunchIntentForPackage(packageName)
    // Limited to this app, so a push can never open anything else.
    val link = url.ifEmpty { null }
      ?.let { Intent(Intent.ACTION_VIEW, Uri.parse(it)).setPackage(packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
    // Android may have ended the app and kept it in the recent apps. It would then come back as it
    // was started before, and React Native would never see the link. So it starts fresh.
    if (RingEngine.onChange == null) link?.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
    try {
      (link ?: app)?.let { startActivity(it) }
    } catch (e: ActivityNotFoundException) {
      Log.w(RingEngine.TAG, "this app has no screen for the alert's url")
      app?.let { startActivity(it) }
    }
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
    setTextColor(ink)
    if (bold) setTypeface(typeface, Typeface.BOLD)
    layoutParams = wrap(top)
  }

  companion object {
    const val SHOW = "expo.modules.ringalarm.SHOW"
    const val OPEN = "expo.modules.ringalarm.OPEN"
    const val PRESS = "expo.modules.ringalarm.PRESS"

    @Volatile var isVisible = false
      private set
  }
}
