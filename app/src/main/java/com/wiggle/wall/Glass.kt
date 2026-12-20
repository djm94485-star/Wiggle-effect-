package com.wiggle.wall

import android.app.Activity
import android.app.Dialog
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
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.os.Build
import android.os.PowerManager
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.Interpolator
import android.view.animation.OvershootInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.min

/**
 * Liquid Glass design system.
 * One place for tokens (colors, radii, timing) and reusable glass components, so no screen
 * duplicates styling. Everything is plain framework Views: no new dependencies.
 */
object Glass {
    // ---- palette: Monet / Material You from the system wallpaper (API 31+), light or dark.
    // Below API 31 a violet + teal palette is generated with the same tone logic. ----
    var dark = false; private set
    var ACCENT = 0xFF7357F6.toInt(); private set
    var ACCENT_DEEP = 0xFF5A3FE0.toInt(); private set
    var ACCENT_SOFT = 0xFF9C86FF.toInt(); private set
    var TEAL = 0xFF45BFB5.toInt(); private set
    var TEAL_DEEP = 0xFF2E9C94.toInt(); private set
    var INK = 0xFF1D1B2E.toInt(); private set
    var INK_SECONDARY = 0xFF6E6B84.toInt(); private set
    var SURF = 0xFFFFFFFF.toInt(); private set          // tint of translucent glass fills
    var RIM = 1f; private set                           // strength of white rim light
    var BTN1_TOP = 0xF2917BFF.toInt(); private set
    var BTN1_BOT = 0xEB5F42E6.toInt(); private set
    var BTN2_TOP = 0xF28FE3DA.toInt(); private set
    var BTN2_BOT = 0xEB35A9A1.toInt(); private set
    var DOCK_TOP = 0x8C2A2548.toInt(); private set
    var DOCK_BOT = 0x9E15122E.toInt(); private set
    var SHEET_TOP = 0xF4FFFFFF.toInt(); private set
    var SHEET_BOT = 0xEEF3F0FA.toInt(); private set
    var SPOT = 0xFF2A2250.toInt(); private set
    var SPOT1 = 0xFF5A3FE0.toInt(); private set
    var SPOT2 = 0xFF2E9C94.toInt(); private set
    var BG_TOP = 0xFFF6F0F6.toInt(); private set
    var BG_BOT = 0xFFE4E6F4.toInt(); private set
    var AURORA = intArrayOf(0xFFB9A6FF.toInt(), 0xFF9FE6DD.toInt(), 0xFFFFB9CB.toInt(), 0xFFFFE3D2.toInt()); private set
    var AURORA_A = 150; private set
    // Material You tonal roles (built from the same Monet tones)
    var CONTAINER = 0xFFE5DEFF.toInt(); private set      // tonal card / chip / icon tile fill
    var ON_CONTAINER = 0xFF1F0A6B.toInt(); private set   // icon + text on tonal surfaces
    var PILL_BG = 0xFFFFFFFF.toInt(); private set        // selected dock pill (bright, like a lit glass tab)
    var PILL_FG = 0xFF5A3FE0.toInt(); private set        // icon + label on the selected pill
    var BEAM = 0x70FFFFFF; private set                   // diagonal light streak in the backdrop
    /** Battery saver on: skip decorative sheen / glow / entrance motion. */
    var lite = false; private set

    private fun mix(a: Int, b: Int, f: Float): Int {
        fun ch(x: Int, y: Int) = (x + (y - x) * f).toInt().coerceIn(0, 255)
        return Color.argb(ch(a ushr 24, b ushr 24), ch((a shr 16) and 255, (b shr 16) and 255),
            ch((a shr 8) and 255, (b shr 8) and 255), ch(a and 255, b and 255))
    }
    fun alpha(c: Int, a: Int) = (c and 0x00FFFFFF) or (a.coerceIn(0, 255) shl 24)
    /** White rim/shine at alpha a (scaled down in dark mode). */
    fun shine(a: Int) = ((a * RIM).toInt().coerceIn(0, 255) shl 24) or 0xFFFFFF
    /** Glass fill tint at alpha a. */
    fun surf(a: Int) = (a shl 24) or (SURF and 0xFFFFFF)

    private fun ramp(seed: Int, t: Int): Int =
        if (t <= 500) mix(0xFFFFFFFF.toInt(), seed, t / 500f) else mix(seed, 0xFF000000.toInt(), (t - 500) / 1000f * 1.6f)

    private fun tone(c: Context, fam: String, t: Int, seed: Int): Int {
        if (Build.VERSION.SDK_INT >= 31) {
            val id = c.resources.getIdentifier("system_${fam}_$t", "color", "android")
            if (id != 0) return try { c.getColor(id) } catch (e: Exception) { ramp(seed, t) }
        }
        return ramp(seed, t)
    }

    /** Re-read the system (Monet) colours. Call at the start of every Activity.onCreate. */
    fun init(c: Context) {
        dark = (c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        lite = (c.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true
        fun a1(t: Int) = tone(c, "accent1", t, 0xFF7357F6.toInt())
        fun a2(t: Int) = tone(c, "accent2", t, 0xFF8A82A8.toInt())
        fun a3(t: Int) = tone(c, "accent3", t, 0xFF2E9C94.toInt())
        fun n1(t: Int) = tone(c, "neutral1", t, 0xFF7A7690.toInt())
        fun n2(t: Int) = tone(c, "neutral2", t, 0xFF7C7990.toInt())
        if (!dark) {
            ACCENT = a1(600); ACCENT_DEEP = a1(700); ACCENT_SOFT = a1(300)
            TEAL = a3(400); TEAL_DEEP = a3(600)
            INK = n1(900); INK_SECONDARY = n2(600)
            SURF = 0xFFFFFFFF.toInt(); RIM = 1f
            BTN1_TOP = alpha(a1(400), 0xF2); BTN1_BOT = alpha(a1(600), 0xEB)
            BTN2_TOP = alpha(a3(300), 0xF2); BTN2_BOT = alpha(a3(600), 0xEB)
            DOCK_TOP = alpha(mix(n1(900), a1(800), .35f), 0x9A); DOCK_BOT = alpha(mix(n1(1000), a1(900), .3f), 0xAA)
            SHEET_TOP = alpha(n1(10), 0xF4); SHEET_BOT = alpha(n1(50), 0xEE)
            SPOT = n1(900); SPOT1 = a1(700); SPOT2 = a3(700)
            BG_TOP = n1(10); BG_BOT = a2(100)
            AURORA = intArrayOf(a1(200), a3(200), a2(200), a1(100)); AURORA_A = 150
            CONTAINER = a1(100); ON_CONTAINER = a1(900); PILL_BG = n1(10); PILL_FG = a1(700); BEAM = 0x70FFFFFF
        } else {
            ACCENT = a1(300); ACCENT_DEEP = a1(200); ACCENT_SOFT = a1(200)
            TEAL = a3(300); TEAL_DEEP = a3(200)
            INK = n1(50); INK_SECONDARY = n2(300)
            SURF = n1(600); RIM = .45f
            BTN1_TOP = alpha(a1(500), 0xF2); BTN1_BOT = alpha(a1(700), 0xEB)
            BTN2_TOP = alpha(a3(500), 0xF2); BTN2_BOT = alpha(a3(700), 0xEB)
            DOCK_TOP = alpha(n1(700), 0xC8); DOCK_BOT = alpha(n1(800), 0xDC)
            SHEET_TOP = alpha(n1(800), 0xF4); SHEET_BOT = alpha(n1(900), 0xEE)
            SPOT = 0xFF000000.toInt(); SPOT1 = a1(900); SPOT2 = a3(900)
            BG_TOP = n1(900); BG_BOT = n1(1000)
            AURORA = intArrayOf(a1(700), a3(800), a2(800), a1(800)); AURORA_A = 120
            CONTAINER = a1(700); ON_CONTAINER = a1(100); PILL_BG = a1(200); PILL_FG = a1(900); BEAM = alpha(a1(300), 0x30)
        }
    }

    // ---- radii (dp) ----
    const val R_PANEL = 28   // editor panel and cards share one radius
    const val R_CARD = 28
    const val R_FIELD = 20   // rows nested inside a card (card radius minus its 8dp padding)
    const val R_TILE = 14    // icon tiles
    const val R_SHEET = 32
    const val R_PILL = 999

    // ---- timing (ms) ----
    const val T_FAST = 90L
    const val T_MED = 220L
    const val T_SLOW = 280L

    fun dp(c: Context, v: Int): Int = (v * c.resources.displayMetrics.density + .5f).toInt()

    /** True only where real behind-window blur exists (API 31+, and not disabled by battery saver / GPU). */
    fun blurSupported(c: Context): Boolean {
        if (Build.VERSION.SDK_INT < 31) return false
        val wm = c.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return false
        return wm.isCrossWindowBlurEnabled
    }
}

/** Soft pastel "aurora" used as the ambient backdrop the glass sits on. Static, drawn once per size change. */
class AuroraDrawable : Drawable() {
    private val base = Paint()
    private var alphaV = 255

    private class Spec(val cx: Float, val cy: Float, val r: Float, val color: Int)
    private val specs = listOf(
        Spec(.92f, .08f, .75f, Glass.AURORA[0]),   // accent, top right
        Spec(.05f, .55f, .70f, Glass.AURORA[1]),   // tertiary, left
        Spec(.95f, .90f, .80f, Glass.AURORA[2]),   // secondary, bottom right
        Spec(.10f, .02f, .55f, Glass.AURORA[3])    // soft accent, top left
    )
    private val shaders = ArrayList<Paint>()
    private val beam = Paint()

    override fun onBoundsChange(b: Rect) {
        // one soft diagonal streak of light (reference: glass nav over a lit gradient)
        beam.shader = LinearGradient(b.left.toFloat(), b.top + b.height() * .05f, b.right.toFloat(), b.top + b.height() * .65f,
            intArrayOf(0x00FFFFFF, Glass.BEAM, 0x00FFFFFF), floatArrayOf(0f, .38f, 1f), Shader.TileMode.CLAMP)
        base.shader = LinearGradient(0f, b.top.toFloat(), 0f, b.bottom.toFloat(), Glass.BG_TOP, Glass.BG_BOT, Shader.TileMode.CLAMP)
        shaders.clear()
        val m = maxOf(b.width(), b.height()).toFloat()
        for (s in specs) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            val cx = b.left + s.cx * b.width(); val cy = b.top + s.cy * b.height()
            val r = s.r * m * .6f
            p.shader = RadialGradient(cx, cy, r, intArrayOf(withAlpha(s.color, Glass.AURORA_A), withAlpha(s.color, 0)), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
            shaders.add(p)
        }
    }

    private fun withAlpha(c: Int, a: Int) = (c and 0x00FFFFFF) or (a shl 24)

    override fun draw(c: Canvas) {
        val b = bounds
        c.drawRect(b, base)
        for (p in shaders) c.drawRect(b, p)
        c.drawRect(b, beam)
    }

    override fun setAlpha(a: Int) { alphaV = a }
    override fun setColorFilter(cf: ColorFilter?) {}
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity() = PixelFormat.OPAQUE
}

/**
 * The core glass surface: translucent vertical fill, soft top gloss, optional bottom glow and a
 * diagonal "light catching the rim" border. All shaders are built once in onBoundsChange (no per-frame allocation).
 * Provides a rounded outline so view.elevation gives a soft ambient shadow outside the glass only.
 */
class GlassDrawable(private val style: Style, radiusDp: Int, private val density: Float) : Drawable() {
    enum class Style { CARD, DOCK, FIELD, PRIMARY, SECONDARY, INDICATOR, SHEET, SHEET_SOLID, TRACK, TONAL, PILL }

    private val radiusPx = radiusDp * density
    private val stroke = 1.1f * density

    private class Spec(
        val top: Int, val bottom: Int, val rim0: Int, val rim1: Int, val rim2: Int,
        val glossA: Int, val glowA: Int, val shadowA: Float
    )

    private fun w(a: Int) = Glass.surf(a)
    private fun h(a: Int) = Glass.shine(a)

    private val spec: Spec = when (style) {
        Style.CARD -> Spec(w(150), w(88), h(235), h(40), h(170), 70, 0, .32f)
        Style.FIELD -> Spec(w(170), w(120), h(235), h(60), h(190), 50, 0, .22f)
        Style.TRACK -> Spec(0x26FFFFFF, 0x40FFFFFF, h(200), h(70), h(160), 0, 0, 0f)
        Style.SHEET -> Spec(w(176), w(128), h(245), h(50), h(190), 80, 0, .35f)
        Style.SHEET_SOLID -> Spec(Glass.SHEET_TOP, Glass.SHEET_BOT, h(255), h(90), h(200), 40, 0, .35f)
        Style.DOCK -> Spec(Glass.DOCK_TOP, Glass.DOCK_BOT, h(210), h(28), h(120), 55, 0, .45f)
        Style.INDICATOR -> Spec(h(70), h(40), h(190), h(40), h(110), 40, 0, 0f)
        Style.PRIMARY -> Spec(Glass.BTN1_TOP, Glass.BTN1_BOT, h(230), h(40), h(150), 90, 70, .5f)
        Style.SECONDARY -> Spec(Glass.BTN2_TOP, Glass.BTN2_BOT, h(230), h(40), h(150), 90, 70, .5f)
        Style.TONAL -> Spec(Glass.alpha(Glass.CONTAINER, 0xF0), Glass.alpha(Glass.CONTAINER, 0xD8), h(190), h(30), h(110), 36, 0, .10f)
        Style.PILL -> Spec(Glass.alpha(Glass.PILL_BG, 0xFF), Glass.alpha(Glass.PILL_BG, 0xF0), h(255), h(60), h(150), 44, 0, .20f)
    }
    // soft inner glow along the edge (the "inset 0 0 18px" of the CSS rim) and a diagonal sheen
    private val innerA = if (Glass.lite) 0 else when (style) {
        Style.CARD -> 30; Style.SHEET, Style.SHEET_SOLID -> 30; Style.FIELD -> 22
        Style.DOCK -> 16; Style.PRIMARY, Style.SECONDARY -> 40; Style.TONAL -> 12; else -> 0
    }
    private val sheenA = when {
        Glass.lite || style == Style.TRACK || style == Style.INDICATOR || style == Style.PILL -> 0
        style == Style.TONAL -> 20
        else -> 34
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
    private val inner = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.style = Paint.Style.STROKE; strokeWidth = 7f * density; color = Glass.shine(innerA) }
    private val sheen = Paint(Paint.ANTI_ALIAS_FLAG)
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
        sheen.shader = LinearGradient(rect.left, rect.top, rect.right, rect.bottom,
            intArrayOf(Glass.shine(sheenA), Glass.shine(0), Glass.shine(sheenA / 3)), floatArrayOf(0f, .45f, 1f), Shader.TileMode.CLAMP)
        glowRect.set(rect.left, rect.bottom - rect.height() * .4f, rect.right, rect.bottom)
        glow.shader = LinearGradient(0f, glowRect.bottom, 0f, glowRect.top, (glowA shl 24) or 0xFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        applyAlpha()
    }

    private fun applyAlpha() { fill.alpha = alphaV; rim.alpha = alphaV; gloss.alpha = alphaV; glow.alpha = alphaV }

    override fun draw(c: Canvas) {
        if (rect.isEmpty) return
        c.drawRoundRect(rect, r, r, fill)
        if (glossA > 0 || glowA > 0 || innerA > 0 || sheenA > 0) {
            val n = c.save()
            c.clipPath(clip)
            if (sheenA > 0) c.drawRoundRect(rect, r, r, sheen)
            if (glossA > 0) c.drawRect(glossRect, gloss)
            if (glowA > 0) c.drawRect(glowRect, glow)
            if (innerA > 0) c.drawRoundRect(rect, r, r, inner)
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
        body.shader = LinearGradient(0f, cy - rr, 0f, cy + rr, if (Glass.dark) 0xFFF2F0FA.toInt() else 0xFFFFFFFF.toInt(), Glass.alpha(Glass.ACCENT_SOFT, 255).let { if (Glass.dark) 0xFFC9C5D8.toInt() else it }, Shader.TileMode.CLAMP)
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
                GlassDrawable.Style.PRIMARY -> Glass.SPOT1
                GlassDrawable.Style.SECONDARY -> Glass.SPOT2
                else -> Glass.SPOT
            }
            outlineSpotShadowColor = spot
            outlineAmbientShadowColor = spot
        }
    }
}

/** Damped spring: overshoots then settles. Used for release / selection so motion feels springy. */
class SpringInterpolator(private val freq: Float = 1.5f, private val decay: Float = 5.2f) : Interpolator {
    override fun getInterpolation(t: Float): Float =
        (1.0 - Math.exp(-decay * t.toDouble()) * Math.cos(2.0 * Math.PI * freq * t)).toFloat()
}

/** Fade + rise into place, with a spring-ish settle. Used for the staggered entrance. */
fun View.enter(delayMs: Long, risePx: Float) {
    if (Glass.lite) return
    alpha = 0f; translationY = risePx
    animate().alpha(1f).translationY(0f).setStartDelay(delayMs).setDuration(520L)
        .setInterpolator(DecelerateInterpolator(2.2f)).start()
}

/**
 * Pressed-state feedback: squishes down with a light haptic tick, then springs back past 1.0 and
 * settles. Only transform + alpha are animated (cheap, no relayout). Never consumes the touch.
 */
fun View.glassPress(scaleTo: Float = .94f) {
    setOnTouchListener { v, ev ->
        if (!v.isEnabled) return@setOnTouchListener false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                v.animate().cancel()
                v.animate().scaleX(scaleTo).scaleY(scaleTo).alpha(.9f).setDuration(110L)
                    .setStartDelay(0).setInterpolator(DecelerateInterpolator(1.6f)).start()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                v.animate().scaleX(1f).scaleY(1f).alpha(if (v.isEnabled) 1f else v.alpha).setDuration(460L)
                    .setStartDelay(0).setInterpolator(SpringInterpolator()).start()
        }
        false
    }
}

// ---- typography: one scale for the whole app ----
enum class TextRole(val sp: Float, val family: String, val bold: Boolean, val tracking: Float) {
    HEADLINE(32f, "sans-serif", true, -0.01f),
    TITLE(17f, "sans-serif-medium", false, 0f),
    BODY(15f, "sans-serif", false, 0f),
    LABEL(13f, "sans-serif-medium", false, 0.01f),
    CAPTION(12.5f, "sans-serif", false, 0.01f)
}

fun TextView.role(r: TextRole, color: Int): TextView {
    textSize = r.sp
    typeface = Typeface.create(r.family, if (r.bold) Typeface.BOLD else Typeface.NORMAL)
    letterSpacing = r.tracking
    setTextColor(color)
    return this
}

/**
 * Pill button with an optional leading icon. primary = Monet accent gradient with white label,
 * otherwise a clear glass pill with an accent label (so only one control per screen shouts).
 */
fun glassButton(ctx: Context, label: String, primary: Boolean, iconRes: Int = 0, onClick: () -> Unit): View {
    val d = ctx.resources.displayMetrics.density
    val fg = if (primary) Color.WHITE else Glass.ACCENT_DEEP
    return LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        isClickable = true; isFocusable = true
        contentDescription = label
        setPadding((18 * d).toInt(), 0, (18 * d).toInt(), 0)
        glass(if (primary) GlassDrawable.Style.PRIMARY else GlassDrawable.Style.FIELD, Glass.R_PILL, if (primary) 6 else 3)
        if (iconRes != 0) addView(ImageView(ctx).apply { setImageResource(iconRes); setColorFilter(fg) },
            LinearLayout.LayoutParams((20 * d).toInt(), (20 * d).toInt()).apply { marginEnd = (8 * d).toInt() })
        addView(TextView(ctx).apply {
            text = label; role(TextRole.TITLE, fg); maxLines = 1
            if (primary) setShadowLayer(3f, 0f, 1f, 0x40000000)
        })
        glassPress()
        setOnClickListener { onClick() }
    }
}

/** Small round tonal control (used for the chevron on settings rows). */
fun glassOrb(ctx: Context, iconRes: Int, sizeDp: Int = 34): View {
    val d = ctx.resources.displayMetrics.density
    return FrameLayout(ctx).apply {
        glass(GlassDrawable.Style.TONAL, Glass.R_PILL)
        addView(ImageView(ctx).apply {
            setImageResource(iconRes); setColorFilter(Glass.ON_CONTAINER)
        }, FrameLayout.LayoutParams((sizeDp * .6f * d).toInt(), (sizeDp * .6f * d).toInt(), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams((sizeDp * d).toInt(), (sizeDp * d).toInt())
    }
}

/** Rounded-square tonal icon tile that leads a settings row. */
fun glassTile(ctx: Context, iconRes: Int, sizeDp: Int = 40): View {
    val d = ctx.resources.displayMetrics.density
    return FrameLayout(ctx).apply {
        glass(GlassDrawable.Style.TONAL, Glass.R_TILE)
        addView(ImageView(ctx).apply {
            setImageResource(iconRes); setColorFilter(Glass.ON_CONTAINER)
        }, FrameLayout.LayoutParams((22 * d).toInt(), (22 * d).toInt(), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams((sizeDp * d).toInt(), (sizeDp * d).toInt())
    }
}

/**
 * One slot in the floating dock. Inactive: a bare white icon (label shows on long-press as a tooltip).
 * Active: a bright pill grows out of it carrying an accent icon and the label, like the segmented
 * pill nav in the reference. Width is animated (tiny hierarchy), colours/alpha follow the same fraction.
 */
class GlassDockItem(ctx: Context, iconRes: Int, label: String) : FrameLayout(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val argb = ArgbEvaluator()
    private val pill = View(ctx).apply {
        glass(GlassDrawable.Style.PILL, Glass.R_PILL)
        alpha = 0f
    }
    private val icon = ImageView(ctx).apply { setImageResource(iconRes); setColorFilter(Color.WHITE) }
    private val text = TextView(ctx).apply {
        this.text = label
        role(TextRole.LABEL, Glass.PILL_FG)
        textSize = 13.5f
        maxLines = 1; gravity = Gravity.CENTER_VERTICAL or Gravity.START
        setPadding((6 * d).toInt(), 0, (2 * d).toInt(), 0)
        alpha = 0f
    }
    private val textLp = LinearLayout.LayoutParams(0, -2)
    private var anim: ValueAnimator? = null
    private var frac = 0f

    private fun targetW(): Int = (text.paint.measureText(text.text.toString()) + 8 * d).toInt() + 1

    private fun render(f: Float) {
        frac = f
        val c = f.coerceIn(0f, 1f)
        textLp.width = (targetW() * f).toInt().coerceAtLeast(0)
        text.layoutParams = textLp
        text.alpha = c; pill.alpha = c
        icon.setColorFilter(argb.evaluate(c, Color.WHITE, Glass.PILL_FG) as Int)
    }

    private fun go(to: Float) {
        anim?.cancel()
        val from = frac
        if (Glass.lite || !isAttachedToWindow) { render(to); return }
        anim = ValueAnimator.ofFloat(from, to).apply {
            duration = if (to > from) 380L else Glass.T_MED
            interpolator = if (to > from) SpringInterpolator(1.2f, 6f) else DecelerateInterpolator()
            addUpdateListener { render(it.animatedValue as Float) }
            start()
        }
    }

    var active = false
        set(v) {
            if (field == v) return
            field = v
            go(if (v) 1f else 0f)
        }

    var label: String
        get() = text.text.toString()
        set(v) { text.text = v; tooltipText = v; if (frac > 0f) render(frac) }

    init {
        tooltipText = label
        addView(pill, LayoutParams(-1, -1))
        addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((12 * d).toInt(), 0, (12 * d).toInt(), 0)
            addView(icon, LinearLayout.LayoutParams((24 * d).toInt(), (24 * d).toInt()))
            addView(text, textLp)
        }, LayoutParams(-2, -1))
        glassPress(.92f)
    }

    override fun onDetachedFromWindow() {
        anim?.cancel(); anim = null
        super.onDetachedFromWindow()
    }

    fun setItemEnabled(e: Boolean) {
        isEnabled = e
        animate().alpha(if (e) 1f else .38f).setDuration(Glass.T_FAST).start()
    }
}

/**
 * Frosted bottom sheet replacing the stock AlertDialog list. Real blur-behind on API 31+ when the
 * system allows it; otherwise a more opaque frosted fill (no blur cost on weak GPUs).
 */
class GlassSheet(
    private val act: Activity,
    private val title: String,
    private val options: Array<out CharSequence>,
    private val message: CharSequence? = null,
    private val cancelLabel: String = "Cancel",
    private val onPick: (Int) -> Unit
) : Dialog(act) {
    private lateinit var sheet: View
    private var closing = false
    private val d = act.resources.displayMetrics.density

    init { requestWindowFeature(Window.FEATURE_NO_TITLE) }

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        val blur = Glass.blurSupported(act)
        window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.BOTTOM)
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setWindowAnimations(0)
            setDimAmount(if (blur) .18f else .32f)
            if (blur && Build.VERSION.SDK_INT >= 31) {
                addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                val lp = attributes; lp.blurBehindRadius = Glass.dp(act, 22); attributes = lp
            }
        }
        setCanceledOnTouchOutside(true)

        val col = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Glass.dp(act, 18), Glass.dp(act, 16), Glass.dp(act, 18), Glass.dp(act, 18))
            glass(if (blur) GlassDrawable.Style.SHEET else GlassDrawable.Style.SHEET_SOLID, Glass.R_SHEET, 14)
        }
        // grabber
        col.addView(View(act).apply {
            glass(GlassDrawable.Style.FIELD, Glass.R_PILL)
            background.alpha = 200
        }, LinearLayout.LayoutParams(Glass.dp(act, 36), Glass.dp(act, 5)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = Glass.dp(act, 12) })
        col.addView(TextView(act).apply {
            text = title; role(TextRole.TITLE, Glass.INK); textSize = 20f
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Glass.dp(act, 12); marginStart = Glass.dp(act, 4) })

        if (!message.isNullOrBlank()) col.addView(TextView(act).apply {
            text = message; role(TextRole.BODY, Glass.INK_SECONDARY)
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Glass.dp(act, 14); marginStart = Glass.dp(act, 4); marginEnd = Glass.dp(act, 4) })

        options.forEachIndexed { i, label ->
            col.addView(row(label.toString(), Glass.INK, false) { dismiss(); onPick(i) },
                LinearLayout.LayoutParams(-1, Glass.dp(act, 52)).apply { bottomMargin = Glass.dp(act, 8) })
        }
        col.addView(row(cancelLabel, Glass.ON_CONTAINER, true) { dismiss() },
            LinearLayout.LayoutParams(-1, Glass.dp(act, 52)).apply { topMargin = Glass.dp(act, 4) })

        sheet = col
        col.alpha = 0f; col.translationY = 60f * d
        setContentView(FrameLayout(act).apply {
            val m = Glass.dp(act, 12)
            setPadding(m, m, m, m)
            clipToPadding = false; clipChildren = false
            addView(col, FrameLayout.LayoutParams(-1, -2))
        })
        fitWindow()
    }

    // The dialog window must be re-sized AFTER the content is set and again on start, otherwise some
    // devices keep the theme's default (narrow, wrap-content) dialog width and the sheet squeezes.
    private fun fitWindow() {
        window?.apply {
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
            decorView.setPadding(0, 0, 0, 0)
            val lp = attributes
            lp.width = WindowManager.LayoutParams.MATCH_PARENT
            attributes = lp
        }
    }

    private fun row(label: String, color: Int, tonal: Boolean, click: () -> Unit) = TextView(act).apply {
        text = label; role(TextRole.TITLE, color); textSize = 16f; gravity = Gravity.CENTER
        glass(if (tonal) GlassDrawable.Style.TONAL else GlassDrawable.Style.FIELD, Glass.R_PILL)
        glassPress()
        setOnClickListener { click() }
    }

    override fun onStart() {
        super.onStart()
        fitWindow()
        sheet.animate().alpha(1f).translationY(0f).setDuration(Glass.T_SLOW + 60)
            .setInterpolator(DecelerateInterpolator(1.8f)).start()
        val col = sheet as ViewGroup
        for (i in 2 until col.childCount) col.getChildAt(i).enter(70L + (i - 2) * 38L, 14f * d)
    }

    override fun dismiss() {
        if (closing) return
        if (!isShowing) { super.dismiss(); return }
        closing = true
        sheet.animate().alpha(0f).translationY(40f * d).setDuration(180L)
            .setInterpolator(DecelerateInterpolator()).withEndAction { finish() }.start()
    }

    private fun finish() {
        try { super.dismiss() } catch (e: IllegalArgumentException) { /* activity already gone */ }
    }
}
