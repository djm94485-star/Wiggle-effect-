package com.wiggle.wall

import android.app.Activity
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.net.Uri
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun Context.dp(v: Int): Int = Glass.dp(this, v)

class MainActivity : Activity() {
    private lateinit var pv: ShapeEditorView
    private lateinit var sb: SeekBar
    private lateinit var valueTv: TextView
    private lateinit var savedRow: LinearLayout
    private lateinit var savedScroll: HorizontalScrollView
    private lateinit var savedHint: TextView
    private var sliderActive = false
    private var lastP = 0
    private lateinit var addB: GlassDockItem; private lateinit var delB: GlassDockItem; private lateinit var convB: GlassDockItem
    private lateinit var closeB: GlassDockItem; private lateinit var tfB: GlassDockItem
    private lateinit var undoB: GlassDockItem; private lateinit var redoB: GlassDockItem

    private lateinit var root: FrameLayout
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
            text = msg; role(TextRole.LABEL, Color.WHITE); textSize = 14f; gravity = Gravity.CENTER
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

    // ---------------- saved wallpapers ----------------
    private fun isWiggleActive(): Boolean {
        val i = try { WallpaperManager.getInstance(this).wallpaperInfo } catch (e: Exception) { null } ?: return false
        return i.packageName == packageName && i.serviceName == WiggleService::class.java.name
    }

    private fun openLiveWallpaperChooser() {
        startActivity(Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
            .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, ComponentName(this, WiggleService::class.java)))
    }

    private fun saveCurrent() {
        val snap = BezierPath().also { it.setFrom(pv.shape) }   // copy: the editor keeps changing while we work
        Thread {
            val r = SavedStore.saveCurrent(this, snap)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                when (r) {
                    SavedStore.SaveResult.SAVED -> { glassToast("Saved. Tap it any time to apply"); refreshSaved(false); savedScroll.post { savedScroll.smoothScrollTo(0, 0) } }
                    SavedStore.SaveResult.NO_PHOTO -> glassToast("Choose a photo first")
                    SavedStore.SaveResult.BAD_SHAPE -> glassToast("Add at least 3 points to make a shape")
                    SavedStore.SaveResult.DUPLICATE -> glassToast("This wallpaper is already saved")
                    SavedStore.SaveResult.FAILED -> glassToast("Could not save. Check free storage")
                }
            }
        }.start()
    }

    private fun applySaved(id: String) {
        Thread {
            val ok = SavedStore.apply(this, id)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (!ok) { glassToast("This saved wallpaper is damaged"); refreshSaved(false); return@runOnUiThread }
                pv.loadBmp(); pv.loadShape()      // photo first, then its own shape
                if (isWiggleActive()) glassToast("Applied. Go to your home screen to see it")
                else openLiveWallpaperChooser()
            }
        }.start()
    }

    private fun askDeleteSaved(id: String) {
        GlassSheet(this, "Delete saved wallpaper?", arrayOf("Delete")) { _ ->
            Thread {
                SavedStore.delete(this, id)
                runOnUiThread { if (!isDestroyed) refreshSaved(false) }
            }.start()
        }.show()
    }

    private fun savedCardSize() = Pair(dp(88), dp(156))

    private fun addTile(): View {
        val (w, h) = savedCardSize()
        return FrameLayout(this).apply {
            glass(GlassDrawable.Style.TONAL, Glass.R_FIELD)
            isClickable = true; isFocusable = true
            contentDescription = "Save current wallpaper"
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                addView(ImageView(context).apply { setImageResource(R.drawable.ic_gl_add); setColorFilter(Glass.ON_CONTAINER) },
                    LinearLayout.LayoutParams(dp(30), dp(30)))
                addView(TextView(context).apply {
                    text = "Save current"; role(TextRole.LABEL, Glass.ON_CONTAINER); gravity = Gravity.CENTER
                }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(6) })
            }, FrameLayout.LayoutParams(-1, -1))
            glassPress(.96f)
            setOnClickListener { saveCurrent() }
            layoutParams = LinearLayout.LayoutParams(w, h).apply { marginEnd = dp(10) }
        }
    }

    private fun savedCard(item: SavedStore.Item, bmp: Bitmap?): View {
        val (w, h) = savedCardSize()
        val date = SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(item.ts))
        return FrameLayout(this).apply {
            glass(GlassDrawable.Style.FIELD, Glass.R_FIELD, 3)
            setPadding(dp(4), dp(4), dp(4), dp(4))
            isClickable = true; isFocusable = true
            contentDescription = "Saved wallpaper from $date. Tap to apply, long press to delete"
            addView(ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                bmp?.let { setImageBitmap(it) }
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, dp(16).toFloat()) }
                }
                clipToOutline = true
            }, FrameLayout.LayoutParams(-1, -1))
            addView(TextView(context).apply {
                text = date; role(TextRole.LABEL, Glass.ON_CONTAINER); textSize = 11.5f
                setPadding(dp(10), dp(3), dp(10), dp(3))
                glass(GlassDrawable.Style.TONAL, Glass.R_PILL)
            }, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(8) })
            glassPress(.96f)
            setOnClickListener { applySaved(item.id) }
            setOnLongClickListener { askDeleteSaved(item.id); true }
            layoutParams = LinearLayout.LayoutParams(w, h).apply { marginEnd = dp(10) }
        }
    }

    /** Rebuild the horizontal list (previews are read off the main thread). The first tile is always "Save current". */
    private fun refreshSaved(animate: Boolean) {
        Thread {
            val items = SavedStore.list(this).map { Pair(it, SavedStore.thumb(this, it.id)) }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                savedRow.removeAllViews()
                savedRow.addView(addTile())
                items.forEachIndexed { i, (item, bmp) ->
                    val c = savedCard(item, bmp)
                    savedRow.addView(c)
                    if (animate && i < 6) c.enter(300L + i * 45L, dp(14).toFloat())
                }
                savedHint.text = if (items.isEmpty()) "Nothing saved yet. Set up a photo and area, then tap Save current."
                                 else "Tap to apply  \u00B7  Long-press to delete"
            }
        }.start()
    }

    // ---------------- about + updates ----------------
    private lateinit var verCaption: TextView
    private var awaitingInstallPermission = false

    private fun openUrl(u: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) } catch (e: Exception) { glassToast("No browser found") }
    }

    private fun aboutCaption(text: CharSequence, link: Boolean) = TextView(this).apply {
        this.text = text
        role(TextRole.CAPTION, if (link) Glass.ACCENT_DEEP else Glass.INK_SECONDARY)
        if (link) paintFlags = paintFlags or Paint.UNDERLINE_TEXT_FLAG
    }

    private fun aboutRow(icon: Int, title: String, caption: TextView, trailing: View?, desc: String, onClick: (() -> Unit)?): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(68)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            glass(GlassDrawable.Style.FIELD, Glass.R_FIELD)
            contentDescription = desc
            addView(glassTile(context, icon))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(context).apply { text = title; role(TextRole.TITLE, Glass.INK) })
                addView(caption)
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(12) })
            if (trailing != null) addView(trailing, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
            if (onClick != null) {
                isClickable = true; isFocusable = true
                glassPress(.985f)
                setOnClickListener { onClick() }
            }
        }

    /** One line under "Current version" that always tells the user what a tap will do next. */
    private fun renderUpdate() {
        if (isDestroyed || !::verCaption.isInitialized) return
        val i = Updater.info
        val (text, accent) = when (Updater.state) {
            UpState.IDLE -> Pair("Tap to check for updates", false)
            UpState.CHECKING -> Pair("Checking\u2026", false)
            UpState.UP_TO_DATE -> Pair("You have the latest version. Tap to check again", false)
            UpState.AVAILABLE -> Pair("Update available: v${i?.versionName ?: ""}  \u00B7  Tap to download", true)
            UpState.DOWNLOADING -> Pair("Downloading update\u2026 ${Updater.pct}%", true)
            UpState.READY -> Pair("v${i?.versionName ?: ""} downloaded  \u00B7  Tap to install", true)
            UpState.ERROR -> Pair("${Updater.error}  \u00B7  Tap to retry", false)
        }
        verCaption.text = text
        verCaption.setTextColor(if (accent) Glass.ACCENT_DEEP else Glass.INK_SECONDARY)
    }

    private fun onVersionTap() {
        when (Updater.state) {
            UpState.CHECKING, UpState.DOWNLOADING -> glassToast("Please wait\u2026")
            UpState.AVAILABLE -> startUpdateDownload()
            UpState.READY -> installUpdate()
            UpState.ERROR -> if (Updater.info != null) startUpdateDownload() else checkForUpdates(true)
            else -> checkForUpdates(true)
        }
    }

    private fun checkForUpdates(manual: Boolean) {
        Updater.check(this) { found ->
            if (isDestroyed || isFinishing) return@check
            if (manual) when {
                found -> glassToast("Update available: v${Updater.info?.versionName}")
                Updater.state == UpState.UP_TO_DATE -> glassToast("You have the latest version")
                Updater.state == UpState.ERROR -> glassToast(Updater.error)
            } else if (found) showUpdatePopup()
        }
    }

    private fun showUpdatePopup() {
        val i = Updater.info ?: return
        val notes = i.notes.lines().map { it.trim().trimStart('-', '*', ' ') }.filter { it.isNotEmpty() }
            .take(3).joinToString("\n") { "\u2022 $it" }
        val msg = "v${i.versionName} is ready. You have v${Updater.currentVersionName(this)}." + if (notes.isNotEmpty()) "\n\n$notes" else ""
        GlassSheet(this, "Update available", arrayOf("Update now"), msg.take(420), "Later") { startUpdateDownload() }.show()
    }

    private fun startUpdateDownload() {
        glassToast("Downloading update\u2026")
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
        Updater.download(this) { if (!isDestroyed && !isFinishing) installUpdate() }
    }

    private fun installUpdate() {
        if (!Updater.canInstall(this)) {
            // Android needs a one-time "install unknown apps" switch for this app
            awaitingInstallPermission = true
            Toast.makeText(this, "Allow Wiggle Wallpaper to install updates, then come back", Toast.LENGTH_LONG).show()
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            } catch (e: Exception) { awaitingInstallPermission = false }
            return
        }
        glassToast("Installing. The app will close, open it again after")
        Updater.install(this)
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
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
            (if (Glass.dark) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR)

        pv = ShapeEditorView(this).apply {
            minimumHeight = dp(300)
            loadBmp()
            loadShape()
        }

        val title = TextView(this).apply {
            text = "Wiggle Wallpaper"
            role(TextRole.HEADLINE, Glass.INK)
            setPadding(dp(4), 0, 0, 0)
        }
        // tonal hint chip under the editor (same text as before, sentence case)
        val caption = TextView(this).apply {
            text = "Drag points and handles to shape the wiggle area  \u00B7  Pinch to zoom"
            role(TextRole.CAPTION, Glass.ON_CONTAINER)
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(9), dp(16), dp(9))
            glass(GlassDrawable.Style.TONAL, Glass.R_FIELD)
        }

        // --- controls card: two nested glass rows (area size, lock screen touch) ---
        valueTv = TextView(this).apply {
            text = "0%"
            role(TextRole.LABEL, Glass.ON_CONTAINER)
            gravity = Gravity.CENTER
            minWidth = dp(48)
            setPadding(dp(10), dp(5), dp(10), dp(5))
            glass(GlassDrawable.Style.TONAL, Glass.R_PILL)
        }
        sb = SeekBar(this).apply {
            max = 100
            // thin glass track + accent fill, centred inside a 36dp touch area
            val track = GradientDrawable().apply { cornerRadius = dp(5).toFloat(); setColor(Glass.alpha(Glass.INK_SECONDARY, 0x40)) }
            val fillShape = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(Glass.ACCENT_SOFT, Glass.ACCENT)).apply { cornerRadius = dp(5).toFloat() }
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
                    valueTv.text = "$v%"
                    if (!u) return
                    pv.scaleAround(sizeOf(v) / sizeOf(lastP)); lastP = v
                }
                override fun onStartTrackingTouch(s: SeekBar?) { sliderActive = true; pv.beginSizeEdit() }
                override fun onStopTrackingTouch(s: SeekBar?) { pv.endSizeEdit(); sliderActive = false }
            })
        }
        val sliderRow = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(6))
            glass(GlassDrawable.Style.FIELD, Glass.R_FIELD)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(glassTile(context, R.drawable.ic_gl_tune))
                addView(TextView(context).apply { text = "Area Size"; role(TextRole.TITLE, Glass.INK) },
                    LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(12) })
                addView(valueTv, LinearLayout.LayoutParams(-2, -2))
            }, LinearLayout.LayoutParams(-1, -2))
            addView(sb, LinearLayout.LayoutParams(-1, dp(36)).apply { topMargin = dp(4) })
        }
        val lockRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), 0, dp(14), 0)
            glass(GlassDrawable.Style.FIELD, Glass.R_FIELD)
            addView(glassTile(context, R.drawable.ic_gl_lock))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(context).apply { text = "Lock Screen Touch"; role(TextRole.TITLE, Glass.INK) })
                addView(TextView(context).apply { text = "Accessibility"; role(TextRole.CAPTION, Glass.INK_SECONDARY) })
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(12) })
            addView(glassOrb(context, R.drawable.ic_gl_chevron, 32))
            isClickable = true; isFocusable = true
            glassPress(.985f)
            setOnClickListener {
                Toast.makeText(this@MainActivity, "Select Wiggle Wallpaper and turn it ON", Toast.LENGTH_LONG).show()
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }
        val group = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            glass(GlassDrawable.Style.CARD, Glass.R_CARD, 8)
            addView(sliderRow, LinearLayout.LayoutParams(-1, -2))
            addView(lockRow, LinearLayout.LayoutParams(-1, dp(68)).apply { topMargin = dp(8) })
        }

        // --- saved wallpapers: scroll, tap, applied ---
        savedHint = TextView(this).apply { text = "Tap to apply  \u00B7  Long-press to delete"; role(TextRole.CAPTION, Glass.INK_SECONDARY) }
        savedRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        savedScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false; clipChildren = false
            setPadding(dp(14), dp(4), dp(4), dp(6))
            addView(savedRow, FrameLayout.LayoutParams(-2, -2))
        }
        val savedCardView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(14), 0, dp(8))
            glass(GlassDrawable.Style.CARD, Glass.R_CARD, 8)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), 0, dp(14), 0)
                addView(glassTile(context, R.drawable.ic_gl_bookmark))
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(TextView(context).apply { text = "Saved Wallpapers"; role(TextRole.TITLE, Glass.INK) })
                    addView(savedHint)
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(12) })
            }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
            addView(savedScroll, LinearLayout.LayoutParams(-1, -2))
        }

        val pick = glassButton(this, "Choose Photo", false, R.drawable.ic_gl_image) {
            startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), 1)
        }
        val save = glassButton(this, "Set Wallpaper", true, R.drawable.ic_gl_check) {
            if (!pv.isValid()) {
                glassToast("Add at least 3 points to make a shape")
            } else {
                pv.save()
                openLiveWallpaperChooser()
            }
        }
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(pick, LinearLayout.LayoutParams(0, -1, 1f).apply { marginEnd = dp(12) })
            addView(save, LinearLayout.LayoutParams(0, -1, 1.25f))
        }

        // --- floating glass dock (same nine actions as before) ---
        val shapeB = dockItem(R.drawable.ic_gl_shape, "Shape", "Start from a shape") {
            GlassSheet(this, "Start from a shape", ShapeTemplates.NAMES) { which -> pv.applyTemplate(which) }.show()
        }
        addB = dockItem(R.drawable.ic_gl_add, "Add", "Add Point") { pv.addMode = !pv.addMode }
        delB = dockItem(R.drawable.ic_gl_delete, "Delete", "Delete Point") {
            if (!pv.deleteSelected()) glassToast("Select a point first (a closed shape needs at least 3)")
        }
        convB = dockItem(R.drawable.ic_gl_convert, "Convert", "Convert Point") {
            GlassSheet(this, "Convert point", arrayOf("Sharp corner", "Smooth", "Symmetric smooth", "Independent handles")) { which -> pv.convertSelected(which) }.show()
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
                addView(item, LinearLayout.LayoutParams(-2, dp(48)).apply { marginEnd = dp(4) })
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
            role(TextRole.CAPTION, Glass.INK_SECONDARY)
            gravity = Gravity.CENTER
        }

        // --- About: version + updater, author, clickable GitHub links ---
        verCaption = aboutCaption("", false)
        val verChip = TextView(this).apply {
            text = "v" + Updater.currentVersionName(context)
            role(TextRole.LABEL, Glass.ON_CONTAINER); gravity = Gravity.CENTER
            minWidth = dp(48)
            setPadding(dp(10), dp(5), dp(10), dp(5))
            glass(GlassDrawable.Style.TONAL, Glass.R_PILL)
        }
        val aboutCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            glass(GlassDrawable.Style.CARD, Glass.R_CARD, 8)
            addView(TextView(context).apply { text = "About"; role(TextRole.TITLE, Glass.INK) },
                LinearLayout.LayoutParams(-1, -2).apply { marginStart = dp(8); topMargin = dp(6); bottomMargin = dp(10) })
            addView(aboutRow(R.drawable.ic_gl_info, "Current version", verCaption, verChip, "Current version. Tap to check for updates") { onVersionTap() },
                LinearLayout.LayoutParams(-1, -2))
            addView(aboutRow(R.drawable.ic_gl_person, "Author", aboutCaption(Updater.AUTHOR, false), null, "Author", null),
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            addView(aboutRow(R.drawable.ic_gl_link, "GitHub", aboutCaption(Updater.GITHUB_URL.removePrefix("https://"), true), null,
                "Open author's GitHub profile") { openUrl(Updater.GITHUB_URL) },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            addView(aboutRow(R.drawable.ic_gl_code, "Repository", aboutCaption(Updater.REPO_URL.removePrefix("https://"), true), null,
                "Open the GitHub repository") { openUrl(Updater.REPO_URL) },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            setPadding(dp(16), dp(24), dp(16), dp(8))
            addView(title, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })
            addView(pv, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(caption, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12); bottomMargin = dp(14) })
            addView(group, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })
            addView(savedCardView, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })
            addView(buttons, LinearLayout.LayoutParams(-1, dp(56)).apply { bottomMargin = dp(12) })
            addView(footnote, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(18) })
            addView(aboutCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        }
        scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(content, ViewGroup.LayoutParams(-1, -2))
        }
        root = FrameLayout(this).apply {
            clipChildren = false   // backdrop comes from the window background (drawn once)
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
        applyInsets()
        setContentView(root)
        refreshSaved(b == null)
        Updater.listener = { renderUpdate() }
        renderUpdate()
        if (b == null) checkForUpdates(false)      // pop-up when a newer release exists
        if (b == null) {
            // staggered spring-in: title, editor, caption, card, buttons, footnote, then the dock
            for (i in 0 until content.childCount) content.getChildAt(i).enter(60L + i * 55L, dp(26).toFloat())
            dock.enter(420L, dp(40).toFloat())
        }
    }

    override fun onResume() {
        super.onResume()
        Updater.listener = { renderUpdate() }
        renderUpdate()
        if (awaitingInstallPermission && Updater.canInstall(this)) {
            awaitingInstallPermission = false
            if (Updater.state == UpState.READY) installUpdate()
        }
    }

    override fun onDestroy() {
        if (Updater.listener != null) Updater.listener = null
        super.onDestroy()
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
