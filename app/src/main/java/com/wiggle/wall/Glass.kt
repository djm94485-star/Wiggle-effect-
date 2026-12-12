package com.wiggle.wall

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.min

/**
 * Liquid Glass design system.
 * One place for tokens (colors, radii, timing) and reusable glass components, so no screen
 * duplicates styling. Everything is plain framework Views: no new dependencies.
 */
object Glass {
    // ---- accents (same in both themes) ----
    const val ACCENT = 0xFF7357F6.toInt()
    const val ACCENT_DEEP = 0xFF5A3FE0.toInt()
    const val TEAL = 0xFF45BFB5.toInt()
    const val TEAL_DEEP = 0xFF2E9C94.toInt()

    // ---- radii (dp) ----
    const val R_PANEL = 24
    const val R_CARD = 22
    const val R_SHEET = 26
    const val R_PILL = 999

    // ---- timing (ms) ----
    const val T_FAST = 90L
    const val T_MED = 220L
    const val T_SLOW = 280L

    /** Dark is the designed theme. It is only dropped when the system explicitly says "light". Call once per Activity.onCreate. */
    var dark = true
        private set

    fun init(c: Context) {
        dark = (c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) != Configuration.UI_MODE_NIGHT_NO
    }

    // ---- theme-dependent colours ----
    val ink: Int get() = if (dark) 0xFFF3F2FB.toInt() else 0xFF1D1B2E.toInt()
    val inkSecondary: Int get() = if (dark) 0xFFA4A1BC.toInt() else 0xFF6E6B84.toInt()
    val accentText: Int get() = if (dark) 0xFFB9A9FF.toInt() else ACCENT_DEEP
    val separator: Int get() = if (dark) 0x24FFFFFF else 0x1F3C3560
    val trackColor: Int get() = if (dark) 0x3AFFFFFF else 0x33605A8C

    fun dp(c: Context, v: Int): Int = (v * c.resources.displayMetrics.density + .5f).toInt()
}

/** Ambient backdrop the glass sits on: near-black with faint violet/teal light in dark mode (soft pastel in light mode). */
class AuroraDrawable : Drawable() {
    private val base = Paint()
    private val dk = Glass.dark

    private class Spec(val cx: Float, val cy: Float, val r: Float, val color: Int, val alpha: Int)
    private val specs = if (dk) listOf(
        Spec(.92f, .04f, .75f, 0xFF6C4DF0.toInt(), 80),    // violet glow, top right
        Spec(.00f, .60f, .65f, 0xFF1FA39A.toInt(), 38),    // teal hint, left
        Spec(.98f, .95f, .75f, 0xFF3B2A9A.toInt(), 60)     // indigo, bottom right
    ) else listOf(
        Spec(.92f, .08f, .75f, 0xFFB9A6FF.toInt(), 150),
        Spec(.05f, .55f, .70f, 0xFF9FE6DD.toInt(), 150),
        Spec(.95f, .90f, .80f, 0xFFFFB9CB.toInt(), 150),
        Spec(.10f, .02f, .55f, 0xFFFFE3D2.toInt(), 150)
    )
    private val shaders = ArrayList<Paint>()

    override fun onBoundsChange(b: Rect) {
        val c0 = if (dk) 0xFF0B0B13.toInt() else 0xFFF6F0F6.toInt()
        val c1 = if (dk) 0xFF14121F.toInt() else 0xFFE4E6F4.toInt()
        base.shader = LinearGradient(0f, b.top.toFloat(), 0f, b.bottom.toFloat(), c0, c1, Shader.TileMode.CLAMP)
        shaders.clear()
        val m = maxOf(b.width(), b.height()).toFloat()
        for (s in specs) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            val cx = b.left + s.cx * b.width(); val cy = b.top + s.cy * b.height()
            p.shader = RadialGradient(cx, cy, s.r * m * .6f,
                intArrayOf(withAlpha(s.color, s.alpha), withAlpha(s.color, 0)), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
            shaders.add(p)
        }
    }

    private fun withAlpha(c: Int, a: Int) = (c and 0x00FFFFFF) or (a shl 24)

    override fun draw(c: Canvas) {
        val b = bounds
        c.drawRect(b, base)
        for (p in shaders) c.drawRect(b, p)
    }

    override fun setAlpha(a: Int) {}
    override fun setColorFilter(cf: ColorFilter?) {}
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity() = PixelFormat.OPAQUE
}

/**
 * The core glass surface: translucent vertical fill, soft top gloss, optional bottom glow and a
 * diagonal "light catching the rim" border. All shaders are built once in onBoundsChange (no per-frame allocation).
 * Provides a rounded outline so view.elevation gives a soft ambient shadow outside the glass only.
 */
class GlassDrawable(private val style: Style, radiusDp: Int, density: Float) : Drawable() {
    enum class Style { CARD, DOCK, FIELD, PRIMARY, SECONDARY, INDICATOR, SHEET, SHEET_SOLID, TRACK }

    private val radiusPx = radiusDp * density
    private val stroke = 1.1f * density

    private class Spec(
        val top: Int, val bottom: Int, val rim0: Int, val rim1: Int, val rim2: Int,
        val glossA: Int, val glowA: Int, val shadowA: Float
    )

    private fun w(a: Int) = (a shl 24) or 0xFFFFFF

    private val spec: Spec = if (Glass.dark) darkSpec(style) else lightSpec(style)

    // dark glass: deep charcoal fills, thin translucent grey rims, restrained gloss
    private fun darkSpec(st: Style): Spec = when (st) {
        Style.CARD -> Spec(0xC22A2840.toInt(), 0xB8181726.toInt(), w(90), w(14), w(55), 20, 0, .45f)
        Style.FIELD -> Spec(0xCC353251.toInt(), 0xB8201E34.toInt(), w(100), w(18), w(60), 22, 0, .35f)
        Style.TRACK -> Spec(0x30FFFFFF, 0x22FFFFFF, w(70), w(20), w(50), 0, 0, 0f)
        Style.SHEET, Style.SHEET_SOLID -> Spec(0xF22C2A45.toInt(), 0xF51B1A31.toInt(), w(110), w(18), w(70), 24, 0, .6f)
        Style.DOCK -> Spec(0xC4242140.toInt(), 0xD2100F22.toInt(), w(100), w(16), w(60), 22, 0, .6f)
        Style.INDICATOR -> Spec(0x667357F6, 0x447357F6, w(120), w(30), w(70), 28, 0, 0f)
        Style.PRIMARY -> Spec(0xF28368F8.toInt(), 0xEB5238CC.toInt(), w(150), w(30), w(90), 55, 35, .55f)
        Style.SECONDARY -> Spec(0xEB45BDB3.toInt(), 0xE6228A83.toInt(), w(150), w(30), w(90), 55, 35, .5f)
    }

    private fun lightSpec(st: Style): Spec = when (st) {
        Style.CARD -> Spec(w(150), w(88), w(235), w(40), w(170), 70, 0, .32f)
        Style.FIELD -> Spec(w(170), w(120), w(235), w(60), w(190), 50, 0, .22f)
        Style.TRACK -> Spec(0x26FFFFFF, 0x40FFFFFF, w(200), w(70), w(160), 0, 0, 0f)
        Style.SHEET -> Spec(w(176), w(128), w(245), w(50), w(190), 80, 0, .35f)
        Style.SHEET_SOLID -> Spec(0xF4FFFFFF.toInt(), 0xEEF3F0FA.toInt(), w(255), w(90), w(200), 40, 0, .35f)
        Style.DOCK -> Spec(0x8C2A2548.toInt(), 0x9E15122E.toInt(), w(210), w(28), w(120), 55, 0, .45f)
        Style.INDICATOR -> Spec(w(70), w(40), w(190), w(40), w(110), 40, 0, 0f)
        Style.PRIMARY -> Spec(0xF2917BFF.toInt(), 0xEB5F42E6.toInt(), w(230), w(40), w(150), 90, 70, .5f)
        Style.SECONDARY -> Spec(0xF28FE3DA.toInt(), 0xEB35A9A1.toInt(), w(230), w(40), w(150), 90, 70, .5f)
    }
    private val top get() = spec.top
    private val bottom get() = spec.bottom
    private val rim0 get() = spec.rim0
    private val rim1 get() = spec.rim1
    private val rim2 get() = spec.rim2
    private val glossA get() = spec.glossA
    private val glowA get() = spec.glowA
    private val shadowA get() = spec.shadowA

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.style = Paint.Style.STROKE; strokeWidth = stroke }
    private val gloss = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val glossRect = RectF()
    private val glowRect = RectF()
    private val clip = Path()
    private var r = 0f
    private var alphaV = 255

    override fun onBoundsChange(b: Rect) {
        rect.set(b); rect.inset(stroke / 2f, stroke / 2f)
        r = min(radiusPx, min(rect.width(), rect.height()) / 2f)
        fill.shader = LinearGradient(0f, b.top.toFloat(), 0f, b.bottom.toFloat(), top, bottom, Shader.TileMode.CLAMP)
        rim.shader = LinearGradient(
            b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(),
            intArrayOf(rim0, rim1, rim2), floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP
        )
        clip.rewind(); clip.addRoundRect(rect, r, r, Path.Direction.CW)
        glossRect.set(rect.left, rect.top, rect.right, rect.top + rect.height() * .55f)
        gloss.shader = LinearGradient(0f, glossRect.top, 0f, glossRect.bottom, (glossA shl 24) or 0xFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        glowRect.set(rect.left, rect.bottom - rect.height() * .4f, rect.right, rect.bottom)
        glow.shader = LinearGradient(0f, glowRect.bottom, 0f, glowRect.top, (glowA shl 24) or 0xFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        applyAlpha()
    }

    private fun applyAlpha() { fill.alpha = alphaV; rim.alpha = alphaV; gloss.alpha = alphaV; glow.alpha = alphaV }

    override fun draw(c: Canvas) {
        if (rect.isEmpty) return
        c.drawRoundRect(rect, r, r, fill)
        if (glossA > 0 || glowA > 0) {
            val n = c.save()
            c.clipPath(clip)
            if (glossA > 0) c.drawRect(glossRect, gloss)
            if (glowA > 0) c.drawRect(glowRect, glow)
            c.restoreToCount(n)
        }
        c.drawRoundRect(rect, r, r, rim)
    }

    override fun getOutline(outline: Outline) {
        outline.setRoundRect(bounds, r)
        outline.setAlpha(shadowA)
    }

    override fun setAlpha(a: Int) { alphaV = a; applyAlpha(); invalidateSelf() }
    override fun setColorFilter(cf: ColorFilter?) {}
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** Glass slider thumb: a small glossy orb with its own soft contact shadow (drawn inside bounds). */
class GlassThumbDrawable(private val density: Float) : Drawable() {
    private val size = (30 * density).toInt()
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x22201A4A }
    private val body = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.2f * density; color = 0xCCFFFFFF.toInt() }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Glass.ACCENT }

    override fun getIntrinsicWidth() = size
    override fun getIntrinsicHeight() = size

    override fun onBoundsChange(b: Rect) {
        val cy = b.exactCenterY(); val rr = min(b.width(), b.height()) / 2f - 2f * density
        body.shader = LinearGradient(0f, cy - rr, 0f, cy + rr, 0xFFFFFFFF.toInt(), 0xFFE9E6F7.toInt(), Shader.TileMode.CLAMP)
    }

    override fun draw(c: Canvas) {
        val b = bounds; val cx = b.exactCenterX(); val cy = b.exactCenterY()
        val rr = min(b.width(), b.height()) / 2f - 2f * density
        c.drawCircle(cx, cy + 1.5f * density, rr, shadow)
        c.drawCircle(cx, cy, rr, body)
        c.drawCircle(cx, cy, rr, ring)
        c.drawCircle(cx, cy, rr * .32f, dot)
    }

    override fun setAlpha(a: Int) {}
    override fun setColorFilter(cf: ColorFilter?) {}
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

// ---------------------------------------------------------------------------------------------
// helpers

/** Apply a glass surface (+ optional elevation shadow) to any view. */
fun View.glass(style: GlassDrawable.Style, radiusDp: Int, elevationDp: Int = 0) {
    val d = context.resources.displayMetrics.density
    background = GlassDrawable(style, radiusDp, d)
    if (elevationDp > 0) {
        elevation = elevationDp * d
        if (Build.VERSION.SDK_INT >= 28) {
            val spot = when (style) {
                GlassDrawable.Style.PRIMARY -> if (Glass.dark) 0xFF3A22A8.toInt() else 0xFF5A3FE0.toInt()
                GlassDrawable.Style.SECONDARY -> if (Glass.dark) 0xFF145E59.toInt() else 0xFF2E9C94.toInt()
                else -> if (Glass.dark) 0xFF000000.toInt() else 0xFF2A2250.toInt()
            }
            outlineSpotShadowColor = spot
            outlineAmbientShadowColor = spot
        }
    }
}

/** Smooth pressed-state feedback: gentle scale + dim, released with a tiny overshoot. Never consumes the touch. */
fun View.glassPress(scaleTo: Float = .96f) {
    setOnTouchListener { v, ev ->
        if (!v.isEnabled) return@setOnTouchListener false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN ->
                v.animate().scaleX(scaleTo).scaleY(scaleTo).alpha(.88f).setDuration(Glass.T_FAST)
                    .setInterpolator(DecelerateInterpolator()).start()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                v.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(Glass.T_MED)
                    .setInterpolator(OvershootInterpolator(2.2f)).start()
        }
        false
    }
}

/** Glossy pill button. primary = violet, otherwise teal. */
fun glassButton(ctx: Context, label: String, primary: Boolean, onClick: () -> Unit): Button = Button(ctx).apply {
    text = label
    isAllCaps = false
    textSize = 17f
    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    setTextColor(Color.WHITE)
    setShadowLayer(3f, 0f, 1f, 0x40000000)
    setSingleLine(true)
    ellipsize = TextUtils.TruncateAt.END
    minWidth = 0; minimumWidth = 0
    setPadding(Glass.dp(ctx, 20), 0, Glass.dp(ctx, 20), 0)
    stateListAnimator = null
    glass(if (primary) GlassDrawable.Style.PRIMARY else GlassDrawable.Style.SECONDARY, Glass.R_PILL, 6)
    glassPress()
    setOnClickListener { onClick() }
}

/** Small round glass control (used for the chevron on settings rows). */
fun glassOrb(ctx: Context, iconRes: Int, sizeDp: Int = 34): View {
    val d = ctx.resources.displayMetrics.density
    return FrameLayout(ctx).apply {
        glass(GlassDrawable.Style.PRIMARY, Glass.R_PILL, 3)
        addView(ImageView(ctx).apply {
            setImageResource(iconRes); setColorFilter(Color.WHITE)
        }, FrameLayout.LayoutParams((sizeDp * .6f * d).toInt(), (sizeDp * .6f * d).toInt(), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams((sizeDp * d).toInt(), (sizeDp * d).toInt())
    }
}

/**
 * One slot in the floating dock: white icon + small label. The rounded glass indicator behind the
 * active item fades/scales in, so selection changes animate smoothly.
 */
class GlassDockItem(ctx: Context, iconRes: Int, label: String) : FrameLayout(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val indicator = View(ctx).apply {
        glass(GlassDrawable.Style.INDICATOR, Glass.R_PILL)
        alpha = 0f; scaleX = .86f; scaleY = .86f
    }
    private val icon = ImageView(ctx).apply { setImageResource(iconRes); setColorFilter(Color.WHITE) }
    private val text = TextView(ctx).apply {
        this.text = label; textSize = 11f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setSingleLine(true); ellipsize = null
    }

    var active = false
        set(v) {
            if (field == v) return
            field = v
            indicator.animate().alpha(if (v) 1f else 0f).scaleX(if (v) 1f else .86f).scaleY(if (v) 1f else .86f)
                .setDuration(Glass.T_MED).setInterpolator(DecelerateInterpolator()).start()
        }

    var label: String
        get() = text.text.toString()
        set(v) { text.text = v }

    init {
        minimumWidth = (68 * d).toInt()
        addView(indicator, LayoutParams(-1, -1).apply { setMargins((2 * d).toInt(), (2 * d).toInt(), (2 * d).toInt(), (2 * d).toInt()) })
        addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
            addView(icon, LinearLayout.LayoutParams((22 * d).toInt(), (22 * d).toInt()))
            addView(text, LinearLayout.LayoutParams(-2, -2).apply { topMargin = (2 * d).toInt() })
        }, LayoutParams(-2, -1))
        glassPress(.92f)
    }

    fun setItemEnabled(e: Boolean) {
        isEnabled = e
        animate().alpha(if (e) 1f else .38f).setDuration(Glass.T_FAST).start()
    }
}

/**
 * Dark glass popup menu drawn inside the activity (not a Dialog window), so its width is fully ours:
 * it sizes to the longest label, rows are single-line, it floats above the dock and can never leave the
 * screen. While open, the content behind it is blurred on Android 12+ (plain dim on older versions).
 */
class GlassMenu(private val act: Activity, private val root: FrameLayout) {
    private var scrim: View? = null
    private var card: View? = null
    private var blurTarget: View? = null
    private var closing = false
    private val d = act.resources.displayMetrics.density

    val isShowing: Boolean get() = scrim != null

    private fun dp(v: Int) = Glass.dp(act, v)

    fun show(title: String, options: Array<out CharSequence>, bottomPx: Int, topPx: Int, blur: View?, onPick: (Int) -> Unit) {
        if (isShowing) return
        closing = false

        val s = View(act).apply {
            setBackgroundColor(if (Glass.dark) 0x99000000.toInt() else 0x55201A4A)
            alpha = 0f
            setOnClickListener { dismiss() }
        }

        val list = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        options.forEachIndexed { i, label ->
            list.addView(row(label.toString()) { dismissThen { onPick(i) } }, LinearLayout.LayoutParams(-1, dp(48)))
        }
        val scroller = ScrollView(act).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(list)
        }
        val c = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            minimumWidth = dp(240)
            setPadding(dp(8), dp(10), dp(8), dp(8))
            glass(GlassDrawable.Style.SHEET, Glass.R_SHEET, 16)
            isClickable = true
            if (title.isNotEmpty()) addView(TextView(act).apply {
                text = title; textSize = 13f; setTextColor(Glass.inkSecondary)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setSingleLine(true); ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(12), dp(2), dp(12), dp(8))
            }, LinearLayout.LayoutParams(-1, -2))
            addView(scroller, LinearLayout.LayoutParams(-1, -2))
        }

        root.addView(s, FrameLayout.LayoutParams(-1, -1))
        root.addView(c, FrameLayout.LayoutParams(-2, -2).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            bottomMargin = bottomPx; topMargin = topPx
            marginStart = dp(16); marginEnd = dp(16)
        })
        scrim = s; card = c

        c.alpha = 0f; c.translationY = 24f * d; c.scaleX = .96f; c.scaleY = .96f
        s.animate().alpha(1f).setDuration(Glass.T_MED).start()
        c.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(Glass.T_SLOW)
            .setInterpolator(DecelerateInterpolator(1.8f)).start()

        if (Build.VERSION.SDK_INT >= 31 && blur != null) {
            blur.setRenderEffect(RenderEffect.createBlurEffect(14f * d, 14f * d, Shader.TileMode.CLAMP))
            blurTarget = blur
        }
    }

    private fun row(label: String, click: () -> Unit) = TextView(act).apply {
        text = label; textSize = 16f; setTextColor(Glass.ink)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
        setSingleLine(true); ellipsize = TextUtils.TruncateAt.END
        setPadding(dp(16), 0, dp(16), 0)
        val hi = { GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(0x667357F6) } }
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), hi())
            addState(intArrayOf(android.R.attr.state_selected), hi())
            addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
        }
        setOnClickListener { v -> v.isSelected = true; click() }
    }

    /** Let the tapped row show its selected state for a beat, then close and run the action. */
    private fun dismissThen(action: () -> Unit) {
        val c = card
        if (c == null) { action(); return }
        c.postDelayed({ dismiss(); action() }, 110L)
    }

    fun dismiss() {
        val s = scrim ?: return
        val c = card ?: return
        if (closing) return
        closing = true
        if (Build.VERSION.SDK_INT >= 31) blurTarget?.setRenderEffect(null)
        blurTarget = null
        s.animate().alpha(0f).setDuration(160L).start()
        c.animate().alpha(0f).translationY(16f * d).scaleX(.97f).scaleY(.97f).setDuration(160L)
            .withEndAction { root.removeView(s); root.removeView(c); scrim = null; card = null; closing = false }.start()
    }
}
