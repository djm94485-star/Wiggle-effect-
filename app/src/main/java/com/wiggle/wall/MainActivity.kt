package com.wiggle.wall

import android.app.Activity
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.io.File

private fun Context.dp(v: Int): Int = Glass.dp(this, v)

class MainActivity : Activity() {
    private lateinit var pv: ShapeEditorView
    private lateinit var sb: SeekBar
    private var sliderActive = false
    private var lastP = 0
    private lateinit var addB: GlassDockItem; private lateinit var delB: GlassDockItem; private lateinit var convB: GlassDockItem
    private lateinit var closeB: GlassDockItem; private lateinit var tfB: GlassDockItem
    private lateinit var undoB: GlassDockItem; private lateinit var redoB: GlassDockItem

    private lateinit var root: FrameLayout
    private lateinit var menu: GlassMenu
    private lateinit var scroll: ScrollView
    private lateinit var dock: HorizontalScrollView
    private var topInset = 0
    private var botInset = 0
    private var toastView: TextView? = null

    private val dockH = 64      // dp
    private val dockGap = 16    // dp, space between dock and screen bottom

    private fun sizeOf(p: Int) = .03f + p / 100f * .3f

    private fun styleItem(b: GlassDockItem, on: Boolean, enabled: Boolean = true) {
        b.setItemEnabled(enabled)
        b.active = on && enabled
    }

    private fun dockItem(icon: Int, label: String, desc: String = label, onClick: () -> Unit) =
        GlassDockItem(this, icon, label).apply {
            contentDescription = desc
            setOnClickListener { onClick() }
        }

    private fun refreshToolbar() {
        styleItem(addB, pv.addMode)
        styleItem(tfB, pv.transformMode)
        styleItem(delB, false, pv.selected >= 0 && pv.shape.canRemove())
        styleItem(convB, false, pv.selected >= 0)
        closeB.label = if (pv.shape.closed) "Open" else "Close"
        closeB.contentDescription = if (pv.shape.closed) "Open Path" else "Close Path"
        styleItem(closeB, false, pv.shape.size() >= 3)
        styleItem(undoB, false, pv.canUndo())
        styleItem(redoB, false, pv.canRedo())
    }

    private fun syncSlider() {
        sb.progress = ((pv.equivRadius() - .03f) / .3f * 100f).toInt().coerceIn(0, 100)
        lastP = sb.progress
    }

    /** Glass toast pill that floats above the dock (system toasts can't be styled on modern Android). */
    private fun glassToast(msg: String) {
        toastView?.let { root.removeView(it) }
        val t = TextView(this).apply {
            text = msg; textSize = 14f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(dp(20), dp(12), dp(20), dp(12))
            glass(GlassDrawable.Style.DOCK, Glass.R_PILL, 8)
            alpha = 0f; translationY = dp(12).toFloat()
        }
        root.addView(t, FrameLayout.LayoutParams(-2, -2).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            bottomMargin = botInset + dp(dockH + dockGap + 12)
            marginStart = dp(24); marginEnd = dp(24)
        })
        t.animate().alpha(1f).translationY(0f).setDuration(Glass.T_MED).start()
        t.postDelayed({
            t.animate().alpha(0f).translationY(dp(12).toFloat()).setDuration(Glass.T_MED)
                .withEndAction { root.removeView(t); if (toastView === t) toastView = null }.start()
        }, 2400)
        toastView = t
    }

    private fun menuBottom() = botInset + dp(dockH + dockGap + 10)
    private fun menuTop() = topInset + dp(16)

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (menu.isShowing) menu.dismiss() else super.onBackPressed()
    }

    private fun applyInsets() {
        scroll.setPadding(0, topInset, 0, botInset + dp(dockH + dockGap + 12))
        (dock.layoutParams as FrameLayout.LayoutParams).bottomMargin = botInset + dp(dockGap)
        dock.requestLayout()
    }

    @Suppress("DEPRECATION")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Glass.init(this)
        actionBar?.hide()
        window.setBackgroundDrawable(AuroraDrawable())
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        var flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        if (!Glass.dark) flags = flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        window.decorView.systemUiVisibility = flags

        pv = ShapeEditorView(this).apply {
            minimumHeight = dp(300)
            loadBmp()
            loadShape()
        }

        val title = TextView(this).apply {
            text = "Wiggle Wallpaper"
            textSize = 32f
            setTextColor(Glass.ink)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setPadding(dp(4), 0, 0, 0)
        }
        val caption = TextView(this).apply {
            text = "DRAG POINTS AND HANDLES TO SHAPE THE WIGGLE AREA  -  PINCH TO ZOOM"
            textSize = 12f
            setTextColor(Glass.inkSecondary)
            setPadding(dp(8), 0, dp(8), 0)
        }

        // --- glass card: slider row + lock screen row ---
        val sizeLabel = TextView(this).apply { text = "Area Size"; textSize = 17f; setTextColor(Glass.ink); setSingleLine(true) }
        sb = SeekBar(this).apply {
            max = 100
            // thin glass track + violet fill, centred inside a 36dp touch area
            val track = GradientDrawable().apply { cornerRadius = dp(5).toFloat(); setColor(Glass.trackColor) }
            val fillShape = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xFF9C86FF.toInt(), Glass.ACCENT)).apply { cornerRadius = dp(5).toFloat() }
            val layers = LayerDrawable(arrayOf(track, ClipDrawable(fillShape, Gravity.START, ClipDrawable.HORIZONTAL)))
            layers.setId(0, android.R.id.background)
            layers.setId(1, android.R.id.progress)
            val inset = dp(13)
            layers.setLayerInset(0, 0, inset, 0, inset)
            layers.setLayerInset(1, 0, inset, 0, inset)
            progressDrawable = layers
            setThumb(GlassThumbDrawable(resources.displayMetrics.density))
            thumbOffset = 0
            splitTrack = false
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, v: Int, u: Boolean) {
                    if (!u) return
                    pv.scaleAround(sizeOf(v) / sizeOf(lastP)); lastP = v
                }
                override fun onStartTrackingTouch(s: SeekBar?) { sliderActive = true; pv.beginSizeEdit() }
                override fun onStopTrackingTouch(s: SeekBar?) { pv.endSizeEdit(); sliderActive = false }
            })
        }
        val sliderRow = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(10))
            addView(sizeLabel)
            addView(sb, LinearLayout.LayoutParams(-1, dp(36)).apply { topMargin = dp(6) })
        }
        val separator = View(this).apply { setBackgroundColor(Glass.separator) }
        val lockRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), 0, dp(14), 0)
            addView(TextView(context).apply {
                text = "Lock Screen Touch"; textSize = 17f; setTextColor(Glass.ink)
                setSingleLine(true); ellipsize = android.text.TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(TextView(context).apply {
                text = "Accessibility"; textSize = 15f; setTextColor(Glass.inkSecondary); setSingleLine(true)
            }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(10) })
            addView(glassOrb(context, R.drawable.ic_gl_chevron, 32))
            glassPress(.985f)
            setOnClickListener {
                Toast.makeText(this@MainActivity, "Select Wiggle Wallpaper and turn it ON", Toast.LENGTH_LONG).show()
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }
        val group = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            glass(GlassDrawable.Style.CARD, Glass.R_CARD, 8)
            addView(sliderRow, LinearLayout.LayoutParams(-1, -2))
            addView(separator, LinearLayout.LayoutParams(-1, 1).apply { marginStart = dp(18); marginEnd = dp(18) })
            addView(lockRow, LinearLayout.LayoutParams(-1, dp(56)))
        }

        val pick = glassButton(this, "Choose Photo", false) {
            startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), 1)
        }
        val save = glassButton(this, "Set Wallpaper", true) {
            if (!pv.isValid()) {
                glassToast("Add at least 3 points to make a shape")
            } else {
                pv.save()
                startActivity(Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
                    .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, ComponentName(this@MainActivity, WiggleService::class.java)))
            }
        }

        // --- floating glass dock (same nine actions as before) ---
        val shapeB = dockItem(R.drawable.ic_gl_shape, "Shape", "Start from a shape") {
            menu.show("Start from a shape", ShapeTemplates.NAMES, menuBottom(), menuTop(), scroll) { which -> pv.applyTemplate(which) }
        }
        addB = dockItem(R.drawable.ic_gl_add, "Add", "Add Point") { pv.addMode = !pv.addMode }
        delB = dockItem(R.drawable.ic_gl_delete, "Delete", "Delete Point") {
            if (!pv.deleteSelected()) glassToast("Select a point first (a closed shape needs at least 3)")
        }
        convB = dockItem(R.drawable.ic_gl_convert, "Convert", "Convert Point") {
            menu.show("Convert point", arrayOf("Sharp corner", "Smooth", "Symmetric smooth", "Independent handles"), menuBottom(), menuTop(), scroll) { which -> pv.convertSelected(which) }
        }
        closeB = dockItem(R.drawable.ic_gl_close, "Close", "Close Path") {
            if (!pv.toggleClosed()) glassToast("Add at least 3 points to close the path")
        }
        tfB = dockItem(R.drawable.ic_gl_transform, "Transform") { pv.transformMode = !pv.transformMode }
        undoB = dockItem(R.drawable.ic_gl_undo, "Undo") { pv.undo() }
        redoB = dockItem(R.drawable.ic_gl_redo, "Redo") { pv.redo() }
        val resetB = dockItem(R.drawable.ic_gl_reset, "Reset", "Reset Shape") { pv.resetShape() }
        val dockRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), 0, dp(8), 0)
            for (item in listOf(shapeB, addB, delB, convB, closeB, tfB, undoB, redoB, resetB))
                addView(item, LinearLayout.LayoutParams(-2, dp(52)).apply { marginEnd = dp(2) })
        }
        dock = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isHorizontalFadingEdgeEnabled = true
            setFadingEdgeLength(dp(22))
            glass(GlassDrawable.Style.DOCK, Glass.R_PILL, 12)
            clipToOutline = true
            addView(dockRow, FrameLayout.LayoutParams(-2, -1))
        }
        pv.onChanged = { refreshToolbar(); if (!sliderActive) syncSlider() }
        refreshToolbar(); syncSlider()

        val footnote = TextView(this).apply {
            text = "Choose \"Home screen and lock screen\" when setting the wallpaper."
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Glass.inkSecondary)
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            setPadding(dp(16), dp(24), dp(16), dp(8))
            addView(title, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(16) })
            addView(pv, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(caption, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12); bottomMargin = dp(16) })
            addView(group, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(16) })
            addView(pick, LinearLayout.LayoutParams(-1, dp(52)).apply { bottomMargin = dp(12) })
            addView(save, LinearLayout.LayoutParams(-1, dp(52)).apply { bottomMargin = dp(12) })
            addView(footnote, LinearLayout.LayoutParams(-1, -2))
        }
        scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(content, ViewGroup.LayoutParams(-1, -2))
        }
        root = FrameLayout(this).apply {
            background = AuroraDrawable()
            clipChildren = false
            addView(scroll, FrameLayout.LayoutParams(-1, -1))
            addView(dock, FrameLayout.LayoutParams(-1, dp(dockH)).apply {
                gravity = Gravity.BOTTOM
                marginStart = dp(16); marginEnd = dp(16); bottomMargin = dp(dockGap)
            })
            setOnApplyWindowInsetsListener { _, ins ->
                topInset = ins.systemWindowInsetTop
                botInset = ins.systemWindowInsetBottom
                applyInsets()
                ins
            }
        }
        menu = GlassMenu(this, root)
        applyInsets()
        setContentView(root)
    }

    override fun onPause() {
        super.onPause()
        if (pv.isValid()) pv.save()   // keep the edited shape across restarts
    }

    override fun onActivityResult(rq: Int, rc: Int, d: Intent?) {
        val u = d?.data ?: return
        contentResolver.openInputStream(u)?.use { i -> File(filesDir, "bg.jpg").outputStream().use { o -> i.copyTo(o) } }
        pv.loadBmp()
    }
}
