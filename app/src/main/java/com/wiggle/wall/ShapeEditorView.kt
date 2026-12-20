package com.wiggle.wall

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import java.io.File
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

private val EV_BLUE: Int get() = Glass.ACCENT                  // Monet accent (name kept to limit the diff)
private val EV_SECONDARY: Int get() = Glass.INK_SECONDARY
private val EV_FILL: Int get() = Glass.surf(0x66)               // frosted panel behind the photo

private const val M_IDLE = 0
private const val M_NODE = 1
private const val M_HIN = 2
private const val M_HOUT = 3
private const val M_EDGE = 4
private const val M_BODY = 5
private const val M_TF = 6
private const val M_PINCH = 7
private const val M_IGNORE = 8

private fun d2(ax: Float, ay: Float, bx: Float, by: Float): Float {
    val dx = ax - bx; val dy = ay - by; return sqrt(dx * dx + dy * dy)
}

/**
 * Interactive Bezier shape editor drawn over the photo. Replaces the old circle-only PV view.
 * Geometry lives in [BezierPath]; this class only handles drawing and touch.
 */
class ShapeEditorView(c: Context) : View(c) {
    var bmp: Bitmap? = null
    val shape = BezierPath()
    var ia = 0f
    var onChanged: (() -> Unit)? = null

    var addMode = false
        set(v) { field = v; if (v) transformMode = false; invalidate(); onChanged?.invoke() }
    var transformMode = false
        set(v) { field = v; if (v) { addMode = false; setSel(-1) }; invalidate(); onChanged?.invoke() }
    var selected = -1
        private set

    private val d = c.resources.displayMetrics.density
    private val slop = ViewConfiguration.get(c).scaledTouchSlop.toFloat()

    // --- paints (allocated once) ---
    private val ringOuter = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 4f * d; color = Color.WHITE; strokeJoin = Paint.Join.ROUND }
    private val ringInner = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f * d; color = EV_BLUE; strokeJoin = Paint.Join.ROUND }
    private val fillP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Glass.alpha(Glass.ACCENT, 0x2E) }
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = EV_FILL }
    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val hint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = EV_SECONDARY; textSize = 17f * d; textAlign = Paint.Align.CENTER }
    private val nodeFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.WHITE }
    private val nodeSelFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = EV_BLUE }
    private val nodeStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f * d; color = EV_BLUE }
    private val handleLine = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.5f * d; color = EV_BLUE }
    private val dashP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1.5f * d; color = Color.WHITE
        pathEffect = DashPathEffect(floatArrayOf(10f * d, 6f * d), 0f)
    }

    // glass frame drawn over the photo: diagonal rim light + soft top gloss
    private val frameRim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.5f * d }
    private val frameGloss = Paint(Paint.ANTI_ALIAS_FLAG)
    private val frameRect = RectF()
    private val frameR = Glass.R_PANEL * d

    private val clipP = Path()
    private val drawPath = Path()
    private var pathDirty = true

    // --- view transform: where the whole image sits on screen (zoom/pan applied) ---
    private val base = RectF()
    private val vr = RectF()

    // --- history ---
    private val undoStack = ArrayList<BezierPath>()
    private val redoStack = ArrayList<BezierPath>()

    // --- gesture state ---
    private var mode = M_IDLE
    private var downX = 0f; private var downY = 0f
    private var started = false
    private var undoPushed = false
    private val dragStart = BezierPath()
    private var edgeSeg = 0; private var edgeT = 0.5f
    private var tfId = 0
    private val tb = FloatArray(4)
    private var rotA0 = 0f
    private var pd = 1f; private var pmx = 0f; private var pmy = 0f

    // scratch
    private val tmp = FloatArray(2)
    private val bb = FloatArray(4)
    private val tfp = FloatArray(2)
    private var nSeg = -1; private var nT = 0f; private var nDist = 0f

    // slider-driven resize
    private val sizeSnap = BezierPath()
    private var sizeCx = .5f; private var sizeCy = .5f; private var sizeMoved = false

    private fun aspect() = if (ia > 0f) ia else 1f
    private fun sxOf(u: Float) = vr.left + u * vr.width()
    private fun syOf(v: Float) = vr.top + v * vr.height()
    private fun uOf(x: Float) = (x - vr.left) / vr.width()
    private fun vOf(y: Float) = (y - vr.top) / vr.height()

    // ================= public API =================
    fun loadBmp() {
        val f = File(context.filesDir, "bg.jpg"); if (!f.exists()) return
        val nb = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = 2 }) ?: return
        val newIa = nb.width.toFloat() / nb.height
        if (ia > 0f && abs(ia - newIa) > 1e-3f && shape.size() >= 2) {
            // keep the shape's physical proportions when the photo's aspect ratio changes
            shape.bounds(bb)
            shape.scale(ia / newIa, 1f, (bb[0] + bb[2]) / 2f, (bb[1] + bb[3]) / 2f)
            undoStack.clear(); redoStack.clear()
        }
        val old = bmp
        bmp = nb; ia = newIa
        old?.recycle()
        fitBase(); pathDirty = true; invalidate(); onChanged?.invoke()
    }

    fun loadShape() {
        shape.setFrom(ShapeStore.load(context, aspect()))
        undoStack.clear(); redoStack.clear(); setSel(-1)
        pathDirty = true; invalidate(); onChanged?.invoke()
    }

    fun save() { ShapeStore.save(context, shape, aspect()) }
    fun isValid() = shape.size() >= 3

    fun canUndo() = undoStack.isNotEmpty()
    fun canRedo() = redoStack.isNotEmpty()

    fun undo() {
        if (undoStack.isEmpty()) return
        redoStack.add(shape.copy())
        shape.setFrom(undoStack.removeAt(undoStack.size - 1))
        fixSel(); changed()
    }

    fun redo() {
        if (redoStack.isEmpty()) return
        undoStack.add(shape.copy())
        shape.setFrom(redoStack.removeAt(redoStack.size - 1))
        fixSel(); changed()
    }

    fun resetShape() {
        pushUndo(shape.copy())
        shape.setFrom(ShapeTemplates.create(ShapeTemplates.CIRCLE, .5f, .5f, .15f, aspect()))
        setSel(-1); changed()
    }

    fun applyTemplate(kind: Int) {
        var cx = .5f; var cy = .5f; var r = .15f
        if (shape.size() >= 3) {
            shape.bounds(bb); cx = (bb[0] + bb[2]) / 2f; cy = (bb[1] + bb[3]) / 2f
            r = equivRadius().coerceIn(.03f, .45f)
        }
        pushUndo(shape.copy())
        shape.setFrom(ShapeTemplates.create(kind, cx, cy, r, aspect()))
        setSel(-1)
        changed()
        if (kind == ShapeTemplates.FREEFORM) addMode = true
    }

    fun deleteSelected(): Boolean {
        if (selected < 0 || !shape.canRemove()) return false
        pushUndo(shape.copy()); shape.remove(selected); setSel(-1); changed(); return true
    }

    /** Toggles open/closed. Returns false if it could not be closed. */
    fun toggleClosed(): Boolean {
        if (!shape.closed && shape.size() < 3) return false
        pushUndo(shape.copy()); shape.closed = !shape.closed; changed(); return true
    }

    fun convertSelected(kind: Int) {
        if (selected < 0) return
        pushUndo(shape.copy()); shape.convertNode(selected, kind); changed()
    }

    fun equivRadius(): Float = if (shape.size() < 3) .15f else sqrt(shape.area(aspect()) / Math.PI.toFloat())

    // Area Size slider support (uniform scale around the shape's centre)
    fun beginSizeEdit() {
        sizeSnap.setFrom(shape); sizeMoved = false
        if (shape.size() >= 2) { shape.bounds(bb); sizeCx = (bb[0] + bb[2]) / 2f; sizeCy = (bb[1] + bb[3]) / 2f }
    }
    fun scaleAround(f: Float) {
        if (shape.size() < 2 || f <= 0f) return
        shape.scale(f, f, sizeCx, sizeCy); sizeMoved = true; pathDirty = true; invalidate()
    }
    fun endSizeEdit() {
        if (sizeMoved) pushUndo(sizeSnap.copy())
        sizeMoved = false; changed()
    }

    // ================= internals =================
    private fun pushUndo(p: BezierPath) {
        undoStack.add(p); if (undoStack.size > 100) undoStack.removeAt(0); redoStack.clear()
    }

    private fun setSel(i: Int) { if (selected != i) { selected = i; onChanged?.invoke() } }
    private fun fixSel() { if (selected >= shape.size()) selected = -1 }
    private fun changed() { pathDirty = true; invalidate(); onChanged?.invoke() }

    private fun fitBase() {
        val b = bmp ?: return
        if (width <= 0 || height <= 0) return
        val s = min(width / b.width.toFloat(), height / b.height.toFloat())
        val w = b.width * s; val h = b.height * s
        base.set((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2)
        vr.set(base); pathDirty = true
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh); fitBase()
        frameRect.set(0f, 0f, w.toFloat(), h.toFloat()); frameRect.inset(frameRim.strokeWidth / 2f, frameRim.strokeWidth / 2f)
        frameRim.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(),
            intArrayOf(Glass.shine(0xF0), Glass.shine(0x30), Glass.shine(0xB0)), floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
        frameGloss.shader = LinearGradient(0f, 0f, 0f, h * .35f, Glass.shine(0x40), Glass.shine(0), Shader.TileMode.CLAMP)
    }

    init {
        // rounded outline so the editor panel floats with a soft ambient shadow
        elevation = 8f * d
        outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(v: View, o: android.graphics.Outline) { o.setRoundRect(0, 0, v.width, v.height, frameR); o.setAlpha(.35f) }
        }
        if (android.os.Build.VERSION.SDK_INT >= 28) { outlineSpotShadowColor = Glass.SPOT; outlineAmbientShadowColor = Glass.SPOT }
    }

    // ---------------- drawing ----------------
    override fun onDraw(c: Canvas) {
        val rad = frameR
        clipP.rewind(); clipP.addRoundRect(0f, 0f, width.toFloat(), height.toFloat(), rad, rad, Path.Direction.CW)
        c.save(); c.clipPath(clipP)
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
        val b = bmp
        if (b == null) {
            c.drawText("No photo selected", width / 2f, height / 2f, hint)
        } else {
            c.drawBitmap(b, null, vr, bmpPaint)
            c.drawRect(0f, 0f, width.toFloat(), height * .35f, frameGloss)
            if (shape.size() >= 2) {
                if (pathDirty) { shape.toAndroidPath(drawPath, vr.left, vr.top, vr.width(), vr.height()); pathDirty = false }
                if (shape.size() >= 3) c.drawPath(drawPath, fillP)
                c.drawPath(drawPath, ringOuter)
                c.drawPath(drawPath, ringInner)
            }
            if (transformMode) drawTransform(c) else drawNodes(c)
            if (addMode && shape.size() < 3) {
                c.drawText("Tap the photo to add points", width / 2f, 32f * d, hint)
            }
        }
        c.restore()
        c.drawRoundRect(frameRect, frameR, frameR, frameRim)
    }

    private fun drawNodes(c: Canvas) {
        val n = shape.size()
        if (selected in 0 until n) {
            val nd = shape.nodes[selected]
            val x = sxOf(nd.x); val y = syOf(nd.y)
            if (nd.hasIn()) drawHandle(c, x, y, sxOf(nd.ix), syOf(nd.iy))
            if (nd.hasOut()) drawHandle(c, x, y, sxOf(nd.ox), syOf(nd.oy))
        }
        for (i in 0 until n) {
            val nd = shape.nodes[i]
            val x = sxOf(nd.x); val y = syOf(nd.y)
            val sel = i == selected
            val s = (if (sel) 8f else 6.5f) * d
            val fill = if (sel) nodeSelFill else nodeFill
            when (nd.type) {
                NodeType.CORNER -> { c.drawRect(x - s, y - s, x + s, y + s, fill); c.drawRect(x - s, y - s, x + s, y + s, nodeStroke) }
                NodeType.SMOOTH -> { c.drawCircle(x, y, s, fill); c.drawCircle(x, y, s, nodeStroke) }
                else -> {
                    c.drawCircle(x, y, s, fill); c.drawCircle(x, y, s, nodeStroke)
                    c.drawCircle(x, y, s * .4f, if (sel) nodeFill else nodeSelFill)
                }
            }
        }
    }

    private fun drawHandle(c: Canvas, ax: Float, ay: Float, hx: Float, hy: Float) {
        c.drawLine(ax, ay, hx, hy, handleLine)
        c.drawCircle(hx, hy, 5f * d, nodeFill); c.drawCircle(hx, hy, 5f * d, nodeStroke)
    }

    private fun tfPos(id: Int, b: FloatArray, o: FloatArray) {
        val x0 = sxOf(b[0]); val y0 = syOf(b[1]); val x1 = sxOf(b[2]); val y1 = syOf(b[3])
        val mx = (x0 + x1) / 2f; val my = (y0 + y1) / 2f
        when (id) {
            0 -> { o[0] = x0; o[1] = y0 }
            1 -> { o[0] = mx; o[1] = y0 }
            2 -> { o[0] = x1; o[1] = y0 }
            3 -> { o[0] = x1; o[1] = my }
            4 -> { o[0] = x1; o[1] = y1 }
            5 -> { o[0] = mx; o[1] = y1 }
            6 -> { o[0] = x0; o[1] = y1 }
            7 -> { o[0] = x0; o[1] = my }
            else -> { o[0] = mx; o[1] = y0 - 34f * d }
        }
    }

    private fun drawTransform(c: Canvas) {
        if (shape.size() < 2) return
        shape.bounds(bb)
        val x0 = sxOf(bb[0]); val y0 = syOf(bb[1]); val x1 = sxOf(bb[2]); val y1 = syOf(bb[3])
        c.drawRect(x0, y0, x1, y1, dashP)
        tfPos(8, bb, tfp)
        c.drawLine((x0 + x1) / 2f, y0, tfp[0], tfp[1], handleLine)
        c.drawCircle(tfp[0], tfp[1], 8f * d, nodeSelFill); c.drawCircle(tfp[0], tfp[1], 8f * d, nodeStroke)
        for (id in 0..7) {
            tfPos(id, bb, tfp)
            val s = 6f * d
            c.drawRect(tfp[0] - s, tfp[1] - s, tfp[0] + s, tfp[1] + s, nodeFill)
            c.drawRect(tfp[0] - s, tfp[1] - s, tfp[0] + s, tfp[1] + s, nodeStroke)
        }
    }

    // ---------------- hit testing ----------------
    private fun nearestOnPath(px: Float, py: Float) {
        nDist = Float.MAX_VALUE; nSeg = -1
        val steps = 20
        for (s in 0 until shape.segCount()) {
            shape.eval(s, 0f, tmp)
            var ax = sxOf(tmp[0]); var ay = syOf(tmp[1])
            for (k in 1..steps) {
                shape.eval(s, k / steps.toFloat(), tmp)
                val bx = sxOf(tmp[0]); val by = syOf(tmp[1])
                val vx = bx - ax; val vy = by - ay; val l2 = vx * vx + vy * vy
                var pr = if (l2 > 0f) ((px - ax) * vx + (py - ay) * vy) / l2 else 0f
                pr = pr.coerceIn(0f, 1f)
                val dd = d2(px, py, ax + vx * pr, ay + vy * pr)
                if (dd < nDist) { nDist = dd; nSeg = s; nT = (k - 1 + pr) / steps }
                ax = bx; ay = by
            }
        }
    }

    // ---------------- touch ----------------
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (bmp == null || vr.width() <= 0f) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { parent?.requestDisallowInterceptTouchEvent(true); onDown(e.x, e.y) }
            MotionEvent.ACTION_POINTER_DOWN -> { if (e.pointerCount == 2) startPinch(e) }
            MotionEvent.ACTION_MOVE -> {
                if (mode == M_PINCH) { if (e.pointerCount >= 2) doPinch(e) } else onMove(e.getX(0), e.getY(0))
            }
            MotionEvent.ACTION_POINTER_UP -> { if (mode == M_PINCH) mode = M_IGNORE }
            MotionEvent.ACTION_UP -> onUp()
            MotionEvent.ACTION_CANCEL -> onUp()
        }
        return true
    }

    private fun onDown(x: Float, y: Float) {
        downX = x; downY = y; started = false; undoPushed = false
        dragStart.setFrom(shape)
        val hit = 22f * d

        if (transformMode) {
            mode = M_BODY
            if (shape.size() >= 2) {
                shape.bounds(tb)
                var best = -1; var bd = hit
                for (id in 0..8) {
                    tfPos(id, tb, tfp)
                    val dd = d2(x, y, tfp[0], tfp[1])
                    if (dd <= bd) { bd = dd; best = id }
                }
                if (best >= 0) {
                    mode = M_TF; tfId = best
                    rotA0 = angleOf(uOf(x), vOf(y))
                }
            }
            return
        }

        if (selected in 0 until shape.size()) {
            val nd = shape.nodes[selected]
            if (nd.hasOut() && d2(x, y, sxOf(nd.ox), syOf(nd.oy)) <= hit) { mode = M_HOUT; return }
            if (nd.hasIn() && d2(x, y, sxOf(nd.ix), syOf(nd.iy)) <= hit) { mode = M_HIN; return }
        }

        var bi = -1; var bd = hit
        for (i in 0 until shape.size()) {
            val nd = shape.nodes[i]
            val dd = d2(x, y, sxOf(nd.x), syOf(nd.y))
            if (dd <= bd) { bd = dd; bi = i }
        }
        if (bi >= 0) { setSel(bi); mode = M_NODE; return }

        if (addMode) { addAt(x, y); return }

        if (shape.size() >= 2) {
            nearestOnPath(x, y)
            if (nSeg >= 0 && nDist <= 16f * d) { edgeSeg = nSeg; edgeT = nT; mode = M_EDGE; return }
        }
        mode = M_BODY   // dragging empty space/inside moves the whole shape; a plain tap deselects
    }

    private fun addAt(x: Float, y: Float) {
        val u = uOf(x); val v = vOf(y)
        pushUndo(shape.copy()); undoPushed = true
        if (shape.size() >= 2) nearestOnPath(x, y) else nSeg = -1
        val idx: Int
        if (nSeg >= 0 && nDist <= 28f * d) {
            idx = shape.insertAt(nSeg, nT.coerceIn(.02f, .98f))
        } else if (!shape.closed || nSeg < 0) {
            shape.nodes.add(BNode(u, v)); idx = shape.size() - 1
        } else {
            idx = shape.insertAt(nSeg, nT.coerceIn(.02f, .98f))
            val nd = shape.nodes[idx]
            nd.x = u; nd.y = v; nd.ix = u; nd.iy = v; nd.ox = u; nd.oy = v; nd.type = NodeType.CORNER
        }
        dragStart.setFrom(shape)
        mode = M_NODE; setSel(idx)
        pathDirty = true; invalidate()
    }

    private fun angleOf(u: Float, v: Float): Float {
        val cx = (tb[0] + tb[2]) / 2f; val cy = (tb[1] + tb[3]) / 2f
        return atan2(v - cy, (u - cx) * aspect())
    }

    private fun onMove(x: Float, y: Float) {
        if (mode == M_IDLE || mode == M_PINCH || mode == M_IGNORE) return
        if (!started) {
            if (d2(x, y, downX, downY) < slop) return
            started = true
            if (!undoPushed) { pushUndo(dragStart.copy()); undoPushed = true }
        }
        val du = (x - downX) / vr.width(); val dv = (y - downY) / vr.height()
        shape.setFrom(dragStart)
        when (mode) {
            M_NODE -> if (selected in 0 until shape.size()) shape.nodes[selected].translate(du, dv)
            M_HOUT -> if (selected in 0 until shape.size()) {
                val s0 = dragStart.nodes[selected]; shape.nodes[selected].setHandle(true, s0.ox + du, s0.oy + dv)
            }
            M_HIN -> if (selected in 0 until shape.size()) {
                val s0 = dragStart.nodes[selected]; shape.nodes[selected].setHandle(false, s0.ix + du, s0.iy + dv)
            }
            M_EDGE -> dragEdge(du, dv)
            M_BODY -> shape.translate(du, dv)
            M_TF -> applyTransform(x, y, du, dv)
        }
        pathDirty = true; invalidate()
    }

    private fun dragEdge(du: Float, dv: Float) {
        val n = shape.size()
        val a = shape.nodes[edgeSeg]; val bi = (edgeSeg + 1) % n; val b = shape.nodes[bi]
        val a0 = dragStart.nodes[edgeSeg]; val b0 = dragStart.nodes[bi]
        if (a0.hasOut() || b0.hasIn()) {
            // bend the curve so it follows the finger
            val t = edgeT.coerceIn(.15f, .85f); val f = 1f / (3f * t * (1f - t))
            a.setHandle(true, a0.ox + du * f, a0.oy + dv * f)
            b.setHandle(false, b0.ix + du * f, b0.iy + dv * f)
        } else {
            a.translate(du, dv); b.translate(du, dv)   // straight edge: move both end points
        }
    }

    private fun ratio(n: Float, dn: Float): Float {
        if (abs(dn) < 1e-5f) return 1f
        val r = n / dn
        return if (abs(r) < .02f) (if (r < 0f) -.02f else .02f) else r
    }

    private fun applyTransform(x: Float, y: Float, du: Float, dv: Float) {
        val x0 = tb[0]; val y0 = tb[1]; val x1 = tb[2]; val y1 = tb[3]
        val cx = (x0 + x1) / 2f; val cy = (y0 + y1) / 2f
        if (tfId == 8) {
            shape.rotate(angleOf(uOf(x), vOf(y)) - rotA0, cx, cy, aspect())
            return
        }
        val hx: Float; val hy: Float; val ax: Float; val ay: Float
        when (tfId) {
            0 -> { hx = x0; hy = y0; ax = x1; ay = y1 }
            1 -> { hx = cx; hy = y0; ax = cx; ay = y1 }
            2 -> { hx = x1; hy = y0; ax = x0; ay = y1 }
            3 -> { hx = x1; hy = cy; ax = x0; ay = cy }
            4 -> { hx = x1; hy = y1; ax = x0; ay = y0 }
            5 -> { hx = cx; hy = y1; ax = cx; ay = y0 }
            6 -> { hx = x0; hy = y1; ax = x1; ay = y0 }
            else -> { hx = x0; hy = cy; ax = x1; ay = cy }
        }
        val fx = if (tfId == 1 || tfId == 5) 1f else ratio(hx + du - ax, hx - ax)
        val fy = if (tfId == 3 || tfId == 7) 1f else ratio(hy + dv - ay, hy - ay)
        shape.scale(fx, fy, ax, ay)
    }

    private fun onUp() {
        val m = mode
        mode = M_IDLE
        if (m == M_IDLE || m == M_IGNORE) return
        if (m == M_PINCH) return
        if (!started && (m == M_BODY || m == M_EDGE)) setSel(-1)
        changed()
    }

    // ---------------- pinch zoom / two-finger pan ----------------
    private fun startPinch(e: MotionEvent) {
        // finish any one-finger drag cleanly before switching to zoom
        if (mode != M_IDLE && mode != M_IGNORE && mode != M_PINCH) changed()
        mode = M_PINCH
        pd = max(1f, d2(e.getX(0), e.getY(0), e.getX(1), e.getY(1)))
        pmx = (e.getX(0) + e.getX(1)) / 2f; pmy = (e.getY(0) + e.getY(1)) / 2f
    }

    private fun doPinch(e: MotionEvent) {
        val nd = max(1f, d2(e.getX(0), e.getY(0), e.getX(1), e.getY(1)))
        val mx = (e.getX(0) + e.getX(1)) / 2f; val my = (e.getY(0) + e.getY(1)) / 2f
        val minW = base.width(); val maxW = base.width() * 8f
        val f = (vr.width() * nd / pd).coerceIn(minW, maxW) / vr.width()
        vr.left = mx + (vr.left - mx) * f + (mx - pmx)
        vr.right = mx + (vr.right - mx) * f + (mx - pmx)
        vr.top = my + (vr.top - my) * f + (my - pmy)
        vr.bottom = my + (vr.bottom - my) * f + (my - pmy)
        // keep part of the photo on screen
        var sx = 0f; var sy = 0f
        if (vr.left > width * .8f) sx = width * .8f - vr.left
        if (vr.right < width * .2f) sx = width * .2f - vr.right
        if (vr.top > height * .8f) sy = height * .8f - vr.top
        if (vr.bottom < height * .2f) sy = height * .2f - vr.bottom
        vr.offset(sx, sy)
        pd = nd; pmx = mx; pmy = my
        pathDirty = true; invalidate()
    }
}
