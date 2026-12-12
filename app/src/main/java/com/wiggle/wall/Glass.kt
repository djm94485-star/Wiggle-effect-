package com.wiggle.wall

import android.app.Activity
import android.app.Dialog
import android.content.Context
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
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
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
    // ---- palette (light pastel ambient, dark smoky dock, violet + teal accents) ----
    const val ACCENT = 0xFF7357F6.toInt()
    const val ACCENT_DEEP = 0xFF5A3FE0.toInt()
    const val TEAL = 0xFF45BFB5.toInt()
    const val TEAL_DEEP = 0xFF2E9C94.toInt()
    const val INK = 0xFF1D1B2E.toInt()
    const val INK_SECONDARY = 0xFF6E6B84.toInt()

    // ---- radii (dp) ----
    const val R_PANEL = 24
    const val R_CARD = 22
    const val R_SHEET = 28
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
        Spec(.92f, .08f, .75f, 0xFFB9A6FF.toInt()),   // lavender, top right
        Spec(.05f, .55f, .70f, 0xFF9FE6DD.toInt()),   // mint / teal, left
        Spec(.95f, .90f, .80f, 0xFFFFB9CB.toInt()),   // rose, bottom right
        Spec(.10f, .02f, .55f, 0xFFFFE3D2.toInt())    // warm cream, top left
    )
    private val shaders = ArrayList<Paint>()

    override fun onBoundsChange(b: Rect) {
        base.shader = LinearGradient(0f, b.top.toFloat(), 0f, b.bottom.toFloat(), 0xFFF6F0F6.toInt(), 0xFFE4E6F4.toInt(), Shader.TileMode.CLAMP)
        shaders.clear()
        val m = maxOf(b.width(), b.height()).toFloat()
        for (s in specs) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            val cx = b.left + s.cx * b.width(); val cy = b.top + s.cy * b.height()
            val r = s.r * m * .6f
            p.shader = RadialGradient(cx, cy, r, intArrayOf(withAlpha(s.color, 150), withAlpha(s.color, 0)), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
            shaders.add(p)
        }
    }

    private fun withAlpha(c: Int, a: Int) = (c and 0x00FFFFFF) or (a shl 24)

    override fun draw(c: Canvas) {
        val b = bounds
        c.drawRect(b, base)
        for (p in shaders) c.drawRect(b, p)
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
class GlassDrawable(private val style: Style, radiusDp: Int, density: Float) : Drawable() {
    enum class Style { CARD, DOCK, FIELD, PRIMARY, SECONDARY, INDICATOR, SHEET, SHEET_SOLID, TRACK }

    private val radiusPx = radiusDp * density
    private val stroke = 1.1f * density

    private class Spec(
        val top: Int, val bottom: Int, val rim0: Int, val rim1: Int, val rim2: Int,
        val glossA: Int, val glowA: Int, val shadowA: Float
    )

    private fun w(a: Int) = (a shl 24) or 0xFFFFFF

    private val spec: Spec = when (style) {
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
                GlassDrawable.Style.PRIMARY -> 0xFF5A3FE0.toInt()
                GlassDrawable.Style.SECONDARY -> 0xFF2E9C94.toInt()
                else -> 0xFF2A2250.toInt()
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
        this.text = label; textSize = 10.5f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); maxLines = 1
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
        minimumWidth = (64 * d).toInt()
        addView(indicator, LayoutParams(-1, -1).apply { setMargins((2 * d).toInt(), (2 * d).toInt(), (2 * d).toInt(), (2 * d).toInt()) })
        addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding((8 * d).toInt(), 0, (8 * d).toInt(), 0)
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
 * Frosted bottom sheet replacing the stock AlertDialog list. Real blur-behind on API 31+ when the
 * system allows it; otherwise a more opaque frosted fill (no blur cost on weak GPUs).
 */
class GlassSheet(
    private val act: Activity,
    private val title: String,
    private val options: Array<out CharSequence>,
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
            text = title; textSize = 19f; setTextColor(Glass.INK)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Glass.dp(act, 12); marginStart = Glass.dp(act, 4) })

        options.forEachIndexed { i, label ->
            col.addView(row(label.toString(), Glass.INK) { dismiss(); onPick(i) },
                LinearLayout.LayoutParams(-1, Glass.dp(act, 50)).apply { bottomMargin = Glass.dp(act, 8) })
        }
        col.addView(row("Cancel", Glass.ACCENT_DEEP) { dismiss() },
            LinearLayout.LayoutParams(-1, Glass.dp(act, 50)).apply { topMargin = Glass.dp(act, 4) })

        sheet = col
        col.alpha = 0f; col.translationY = 60f * d
        setContentView(FrameLayout(act).apply {
            val m = Glass.dp(act, 12)
            setPadding(m, m, m, m)
            clipToPadding = false; clipChildren = false
            addView(col, FrameLayout.LayoutParams(-1, -2))
        })
    }

    private fun row(label: String, color: Int, click: () -> Unit) = TextView(act).apply {
        text = label; textSize = 16f; setTextColor(color); gravity = Gravity.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        glass(GlassDrawable.Style.FIELD, Glass.R_PILL)
        glassPress()
        setOnClickListener { click() }
    }

    override fun onStart() {
        super.onStart()
        sheet.animate().alpha(1f).translationY(0f).setDuration(Glass.T_SLOW)
            .setInterpolator(DecelerateInterpolator(1.8f)).start()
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
