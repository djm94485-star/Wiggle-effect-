package com.wiggle.wall

import android.app.Activity
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import android.app.AlertDialog
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.io.File
import kotlin.math.min

// iOS-style palette
private const val IOS_BG = 0xFFF2F2F7.toInt()
private const val IOS_CARD = 0xFFFFFFFF.toInt()
private const val IOS_BLUE = 0xFF007AFF.toInt()
private const val IOS_LABEL = 0xFF000000.toInt()
private const val IOS_SECONDARY = 0xFF8E8E93.toInt()
private const val IOS_FILL = 0xFFE5E5EA.toInt()
private const val IOS_SEP = 0xFFD1D1D6.toInt()

private fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + .5f).toInt()

private fun roundBg(color: Int, radiusPx: Int) = GradientDrawable().apply {
    setColor(color); cornerRadius = radiusPx.toFloat()
}

class MainActivity : Activity() {
    private lateinit var pv: ShapeEditorView
    private lateinit var sb: SeekBar
    private var sliderActive = false
    private var lastP = 0
    private lateinit var addB: Button; private lateinit var delB: Button; private lateinit var convB: Button
    private lateinit var closeB: Button; private lateinit var tfB: Button
    private lateinit var undoB: Button; private lateinit var redoB: Button

    private fun sizeOf(p: Int) = .03f + p / 100f * .3f

    private fun styleChip(b: Button, on: Boolean, enabled: Boolean = true) {
        b.isEnabled = enabled
        b.setTextColor(if (!enabled) IOS_SECONDARY else if (on) Color.WHITE else IOS_BLUE)
        b.background = roundBg(if (!enabled) 0x0D000000 else if (on) IOS_BLUE else 0x1A007AFF, dp(10))
    }

    private fun chip(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; textSize = 14f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
        setPadding(dp(14), 0, dp(14), 0)
        stateListAnimator = null; elevation = 0f
        pressFx(this)
        setOnClickListener { onClick() }
        styleChip(this, false)
    }

    private fun refreshToolbar() {
        styleChip(addB, pv.addMode)
        styleChip(tfB, pv.transformMode)
        styleChip(delB, false, pv.selected >= 0 && pv.shape.canRemove())
        styleChip(convB, false, pv.selected >= 0)
        closeB.text = if (pv.shape.closed) "Open Path" else "Close Path"
        styleChip(closeB, false, pv.shape.size() >= 3)
        styleChip(undoB, false, pv.canUndo())
        styleChip(redoB, false, pv.canRedo())
    }

    private fun syncSlider() {
        sb.progress = ((pv.equivRadius() - .03f) / .3f * 100f).toInt().coerceIn(0, 100)
        lastP = sb.progress
    }

    private fun pressFx(v: View) {
        v.setOnTouchListener { view, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> view.alpha = .55f
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.alpha = 1f
            }
            false
        }
    }

    private fun iosButton(label: String, filled: Boolean, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 17f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextColor(if (filled) Color.WHITE else IOS_BLUE)
        background = roundBg(if (filled) IOS_BLUE else 0x1A007AFF, dp(14))
        stateListAnimator = null
        elevation = 0f
        pressFx(this)
        setOnClickListener { onClick() }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        actionBar?.hide()
        window.setBackgroundDrawable(ColorDrawable(IOS_BG))
        window.statusBarColor = IOS_BG
        window.navigationBarColor = IOS_BG
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR

        pv = ShapeEditorView(this).apply {
            minimumHeight = dp(300)
            loadBmp()
            loadShape()
        }

        val title = TextView(this).apply {
            text = "Wiggle Wallpaper"
            textSize = 32f
            setTextColor(IOS_LABEL)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }
        val caption = TextView(this).apply {
            text = "DRAG POINTS AND HANDLES TO SHAPE THE WIGGLE AREA  -  PINCH TO ZOOM"
            textSize = 13f
            setTextColor(IOS_SECONDARY)
            setPadding(dp(16), 0, dp(16), 0)
        }

        // --- grouped list card: slider row + lock screen row ---
        val sizeLabel = TextView(this).apply { text = "Area Size"; textSize = 17f; setTextColor(IOS_LABEL) }
        val thumbDrawable = GradientDrawable().apply {
            shape = GradientDrawable.OVAL; setColor(Color.WHITE); setSize(dp(28), dp(28)); setStroke(dp(1), 0x26000000)
        }
        sb = SeekBar(this).apply {
            max = 100
            progressTintList = ColorStateList.valueOf(IOS_BLUE)
            progressBackgroundTintList = ColorStateList.valueOf(IOS_FILL)
            setThumb(thumbDrawable)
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
            setPadding(dp(16), dp(12), dp(16), dp(12))
            addView(sizeLabel)
            addView(sb, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        }
        val separator = View(this).apply { setBackgroundColor(IOS_SEP) }
        val lockRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), 0, dp(16), 0)
            addView(TextView(context).apply {
                text = "Lock Screen Touch"; textSize = 17f; setTextColor(IOS_LABEL)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(TextView(context).apply {
                text = "Accessibility  ›"; textSize = 17f; setTextColor(IOS_SECONDARY)
            })
            pressFx(this)
            setOnClickListener {
                Toast.makeText(this@MainActivity, "Select Wiggle Wallpaper and turn it ON", Toast.LENGTH_LONG).show()
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }
        val group = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundBg(IOS_CARD, dp(12))
            addView(sliderRow, LinearLayout.LayoutParams(-1, -2))
            addView(separator, LinearLayout.LayoutParams(-1, 1).apply { marginStart = dp(16) })
            addView(lockRow, LinearLayout.LayoutParams(-1, dp(52)))
        }

        val pick = iosButton("Choose Photo", false) {
            startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), 1)
        }
        val save = iosButton("Set Wallpaper", true) {
            if (!pv.isValid()) {
                Toast.makeText(this@MainActivity, "Add at least 3 points to make a shape", Toast.LENGTH_LONG).show()
                return@iosButton
            }
            pv.save()
            startActivity(Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
                .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, ComponentName(this@MainActivity, WiggleService::class.java)))
        }
        val shapeB = chip("Shape") {
            AlertDialog.Builder(this).setTitle("Start from a shape")
                .setItems(ShapeTemplates.NAMES) { _, which -> pv.applyTemplate(which) }.show()
        }
        addB = chip("Add Point") { pv.addMode = !pv.addMode }
        delB = chip("Delete Point") {
            if (!pv.deleteSelected()) Toast.makeText(this, "Select a point first (a closed shape needs at least 3)", Toast.LENGTH_SHORT).show()
        }
        convB = chip("Convert Point") {
            AlertDialog.Builder(this).setTitle("Convert point")
                .setItems(arrayOf("Sharp corner", "Smooth", "Symmetric smooth", "Independent handles")) { _, which -> pv.convertSelected(which) }.show()
        }
        closeB = chip("Close Path") {
            if (!pv.toggleClosed()) Toast.makeText(this, "Add at least 3 points to close the path", Toast.LENGTH_SHORT).show()
        }
        tfB = chip("Transform") { pv.transformMode = !pv.transformMode }
        undoB = chip("Undo") { pv.undo() }
        redoB = chip("Redo") { pv.redo() }
        val resetB = chip("Reset Shape") { pv.resetShape() }
        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            for (b in listOf(shapeB, addB, delB, convB, closeB, tfB, undoB, redoB, resetB))
                addView(b, LinearLayout.LayoutParams(-2, dp(38)).apply { marginEnd = dp(8) })
        }
        val toolbarScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(toolbar) }
        pv.onChanged = { refreshToolbar(); if (!sliderActive) syncSlider() }
        refreshToolbar(); syncSlider()

        val footnote = TextView(this).apply {
            text = "Choose \"Home screen and lock screen\" when setting the wallpaper."
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(IOS_SECONDARY)
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(IOS_BG)
            setPadding(dp(16), dp(24), dp(16), dp(16))
            addView(title, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(16) })
            addView(pv, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(toolbarScroll, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
            addView(caption, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8); bottomMargin = dp(16) })
            addView(group, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(16) })
            addView(pick, LinearLayout.LayoutParams(-1, dp(50)).apply { bottomMargin = dp(10) })
            addView(save, LinearLayout.LayoutParams(-1, dp(50)).apply { bottomMargin = dp(12) })
            addView(footnote, LinearLayout.LayoutParams(-1, -2))
        }
        setContentView(ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(IOS_BG)
            addView(content, ViewGroup.LayoutParams(-1, -2))
        })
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
