package com.wiggle.wall

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Pure geometry model for the freeform shape (no rendering, no touch code).
 * All coordinates are in image-UV space: x,y in [0,1] across the photo, y pointing down.
 * Physical (aspect-correct) lengths use x * ia, where ia = imageWidth / imageHeight.
 */

object NodeType {
    const val CORNER = 0     // handles fully independent
    const val SMOOTH = 1     // handles collinear, independent lengths
    const val SYMMETRIC = 2  // handles collinear and equal length
}

object ConvertKind {
    const val SHARP = 0        // corner, handles retracted
    const val SMOOTH = 1
    const val SYMMETRIC = 2
    const val INDEPENDENT = 3  // corner with two independent handles
}

private fun len(dx: Float, dy: Float): Float = sqrt(dx * dx + dy * dy)

class BNode(
    var x: Float, var y: Float,
    var ix: Float = x, var iy: Float = y,   // incoming handle (absolute position)
    var ox: Float = x, var oy: Float = y,   // outgoing handle (absolute position)
    var type: Int = NodeType.CORNER
) {
    fun set(o: BNode) { x = o.x; y = o.y; ix = o.ix; iy = o.iy; ox = o.ox; oy = o.oy; type = o.type }
    fun copy() = BNode(x, y, ix, iy, ox, oy, type)
    fun hasIn() = ix != x || iy != y
    fun hasOut() = ox != x || oy != y
    fun translate(dx: Float, dy: Float) { x += dx; y += dy; ix += dx; iy += dy; ox += dx; oy += dy }

    /** Move one handle; the opposite handle follows according to [type]. */
    fun setHandle(out: Boolean, hx: Float, hy: Float) {
        if (out) { ox = hx; oy = hy } else { ix = hx; iy = hy }
        if (type == NodeType.CORNER) return
        val mx = (if (out) ox else ix) - x
        val my = (if (out) oy else iy) - y
        val ml = len(mx, my)
        if (ml < 1e-9f) {
            if (out) { ix = x; iy = y } else { ox = x; oy = y }
            return
        }
        val ex = (if (out) ix else ox) - x
        val ey = (if (out) iy else oy) - y
        val el = len(ex, ey)
        val k = if (type == NodeType.SYMMETRIC || el < 1e-9f) 1f else el / ml
        val nx = x - mx * k
        val ny = y - my * k
        if (out) { ix = nx; iy = ny } else { ox = nx; oy = ny }
    }
}

class BezierPath {
    val nodes = ArrayList<BNode>()
    var closed = true
    private val tmp = FloatArray(2)

    fun size() = nodes.size
    fun segCount() = if (nodes.size < 2) 0 else if (closed) nodes.size else nodes.size - 1

    /** Copy [o] into this path, reusing existing node objects (no allocation while dragging). */
    fun setFrom(o: BezierPath) {
        closed = o.closed
        while (nodes.size > o.nodes.size) nodes.removeAt(nodes.size - 1)
        for (i in 0 until o.nodes.size) {
            if (i < nodes.size) nodes[i].set(o.nodes[i]) else nodes.add(o.nodes[i].copy())
        }
    }

    fun copy(): BezierPath { val p = BezierPath(); p.setFrom(this); return p }

    /** Point on segment [i] (node i -> node i+1) at parameter t. */
    fun eval(i: Int, t: Float, out: FloatArray) {
        val a = nodes[i]; val b = nodes[(i + 1) % nodes.size]
        val u = 1f - t
        val w0 = u * u * u; val w1 = 3f * u * u * t; val w2 = 3f * u * t * t; val w3 = t * t * t
        out[0] = w0 * a.x + w1 * a.ox + w2 * b.ix + w3 * b.x
        out[1] = w0 * a.y + w1 * a.oy + w2 * b.iy + w3 * b.y
    }

    /** Split segment [seg] at t keeping the curve shape. Returns the new node's index. */
    fun insertAt(seg: Int, t: Float): Int {
        val a = nodes[seg]; val b = nodes[(seg + 1) % nodes.size]
        val straight = !a.hasOut() && !b.hasIn()
        val nn: BNode
        if (straight) {
            val px = a.x + (b.x - a.x) * t; val py = a.y + (b.y - a.y) * t
            nn = BNode(px, py)
        } else {
            val q0x = a.x + (a.ox - a.x) * t; val q0y = a.y + (a.oy - a.y) * t
            val q1x = a.ox + (b.ix - a.ox) * t; val q1y = a.oy + (b.iy - a.oy) * t
            val q2x = b.ix + (b.x - b.ix) * t; val q2y = b.iy + (b.y - b.iy) * t
            val r0x = q0x + (q1x - q0x) * t; val r0y = q0y + (q1y - q0y) * t
            val r1x = q1x + (q2x - q1x) * t; val r1y = q1y + (q2y - q1y) * t
            val sx = r0x + (r1x - r0x) * t; val sy = r0y + (r1y - r0y) * t
            nn = BNode(sx, sy, r0x, r0y, r1x, r1y, NodeType.SMOOTH)
            a.ox = q0x; a.oy = q0y
            b.ix = q2x; b.iy = q2y
        }
        nodes.add(seg + 1, nn)
        return seg + 1
    }

    fun canRemove() = nodes.size > (if (closed) 3 else 2)

    fun remove(i: Int): Boolean {
        if (i < 0 || i >= nodes.size || !canRemove()) return false
        nodes.removeAt(i); return true
    }

    fun close(): Boolean { if (nodes.size < 3) return false; closed = true; return true }

    private fun prevOf(i: Int): BNode? =
        if (i > 0) nodes[i - 1] else if (closed && nodes.size > 2) nodes[nodes.size - 1] else null
    private fun nextOf(i: Int): BNode? =
        if (i < nodes.size - 1) nodes[i + 1] else if (closed && nodes.size > 2) nodes[0] else null

    /** Generate smooth handles from the neighbouring nodes. */
    fun autoHandles(i: Int) {
        val n = nodes[i]; val p = prevOf(i); val q = nextOf(i)
        var tx: Float; var ty: Float
        if (p != null && q != null) { tx = q.x - p.x; ty = q.y - p.y }
        else if (q != null) { tx = q.x - n.x; ty = q.y - n.y }
        else if (p != null) { tx = n.x - p.x; ty = n.y - p.y }
        else return
        val tl = len(tx, ty); if (tl < 1e-9f) return
        tx /= tl; ty /= tl
        val lo = if (q != null) len(q.x - n.x, q.y - n.y) / 3f else if (p != null) len(n.x - p.x, n.y - p.y) / 3f else 0f
        val li = if (p != null) len(n.x - p.x, n.y - p.y) / 3f else lo
        n.ix = n.x - tx * li; n.iy = n.y - ty * li
        n.ox = n.x + tx * lo; n.oy = n.y + ty * lo
    }

    private fun makeCollinear(n: BNode, equal: Boolean) {
        val dx: Float; val dy: Float
        if (n.hasOut()) { dx = n.ox - n.x; dy = n.oy - n.y } else { dx = n.x - n.ix; dy = n.y - n.iy }
        val dl = len(dx, dy); if (dl < 1e-9f) return
        val ux = dx / dl; val uy = dy / dl
        var lo = len(n.ox - n.x, n.oy - n.y)
        var li = len(n.ix - n.x, n.iy - n.y)
        if (lo == 0f) lo = li
        if (li == 0f) li = lo
        if (equal) { val m = (lo + li) / 2f; lo = m; li = m }
        n.ox = n.x + ux * lo; n.oy = n.y + uy * lo
        n.ix = n.x - ux * li; n.iy = n.y - uy * li
    }

    fun convertNode(i: Int, kind: Int) {
        if (i < 0 || i >= nodes.size) return
        val n = nodes[i]
        val none = !n.hasIn() && !n.hasOut()
        when (kind) {
            ConvertKind.SHARP -> {
                n.type = NodeType.CORNER
                n.ix = n.x; n.iy = n.y; n.ox = n.x; n.oy = n.y
            }
            ConvertKind.INDEPENDENT -> {
                n.type = NodeType.CORNER
                if (none) autoHandles(i)
            }
            ConvertKind.SMOOTH -> {
                if (none) autoHandles(i) else makeCollinear(n, false)
                n.type = NodeType.SMOOTH
            }
            ConvertKind.SYMMETRIC -> {
                if (none) autoHandles(i)
                makeCollinear(n, true)
                n.type = NodeType.SYMMETRIC
            }
        }
    }

    // ---- transforms ----
    fun translate(dx: Float, dy: Float) { for (i in 0 until nodes.size) nodes[i].translate(dx, dy) }

    fun scale(fx: Float, fy: Float, ax: Float, ay: Float) {
        for (i in 0 until nodes.size) {
            val n = nodes[i]
            n.x = ax + (n.x - ax) * fx; n.y = ay + (n.y - ay) * fy
            n.ix = ax + (n.ix - ax) * fx; n.iy = ay + (n.iy - ay) * fy
            n.ox = ax + (n.ox - ax) * fx; n.oy = ay + (n.oy - ay) * fy
        }
    }

    private fun rp(x: Float, y: Float, cx: Float, cy: Float, ia: Float, c: Float, s: Float) {
        val dx = (x - cx) * ia; val dy = y - cy
        tmp[0] = cx + (dx * c - dy * s) / ia
        tmp[1] = cy + (dx * s + dy * c)
    }

    /** Rotate (radians) around (cx,cy) in physical space so the shape does not shear. */
    fun rotate(ang: Float, cx: Float, cy: Float, ia: Float) {
        val c = cos(ang); val s = sin(ang)
        for (i in 0 until nodes.size) {
            val n = nodes[i]
            rp(n.x, n.y, cx, cy, ia, c, s); n.x = tmp[0]; n.y = tmp[1]
            rp(n.ix, n.iy, cx, cy, ia, c, s); n.ix = tmp[0]; n.iy = tmp[1]
            rp(n.ox, n.oy, cx, cy, ia, c, s); n.ox = tmp[0]; n.oy = tmp[1]
        }
    }

    // ---- measurements ----
    /** Tight bounds of the curve: [minX, minY, maxX, maxY]. */
    fun bounds(o: FloatArray) {
        if (nodes.isEmpty()) { o[0] = .35f; o[1] = .35f; o[2] = .65f; o[3] = .65f; return }
        var x0 = Float.MAX_VALUE; var y0 = Float.MAX_VALUE
        var x1 = -Float.MAX_VALUE; var y1 = -Float.MAX_VALUE
        for (i in 0 until nodes.size) {
            val n = nodes[i]
            x0 = min(x0, n.x); y0 = min(y0, n.y); x1 = max(x1, n.x); y1 = max(y1, n.y)
        }
        for (s in 0 until segCount()) {
            val a = nodes[s]; val b = nodes[(s + 1) % nodes.size]
            if (!a.hasOut() && !b.hasIn()) continue
            for (k in 1 until 16) {
                eval(s, k / 16f, tmp)
                x0 = min(x0, tmp[0]); y0 = min(y0, tmp[1]); x1 = max(x1, tmp[0]); y1 = max(y1, tmp[1])
            }
        }
        o[0] = x0; o[1] = y0; o[2] = x1; o[3] = y1
    }

    /** Physical area (height = 1 unit); open paths are implicitly closed. */
    fun area(ia: Float): Float {
        if (nodes.size < 3) return 0f
        val steps = 16
        var sum = 0f
        var fx = 0f; var fy = 0f; var px = 0f; var py = 0f; var first = true
        val segs = segCount()
        val total = segs * steps + (if (closed) 0 else 1)
        for (j in 0 until total) {
            val s = j / steps; val k = j % steps
            if (s >= segs) eval(segs - 1, 1f, tmp) else eval(s, k / steps.toFloat(), tmp)
            val x = tmp[0] * ia; val y = tmp[1]
            if (first) { fx = x; fy = y; first = false } else sum += px * y - x * py
            px = x; py = y
        }
        sum += px * fy - fx * py
        return abs(sum) / 2f
    }
}

object ShapeTemplates {
    const val CIRCLE = 0
    const val ELLIPSE = 1
    const val RECT = 2
    const val ROUND_RECT = 3
    const val TRIANGLE = 4
    const val POLYGON = 5
    const val FREEFORM = 6
    val NAMES = arrayOf("Circle", "Ellipse", "Rectangle", "Rounded Rectangle", "Triangle", "Polygon (hexagon)", "Custom Freeform")

    private const val K = 0.5522847f

    private fun sym(x: Float, y: Float, ix: Float, iy: Float, ox: Float, oy: Float) =
        BNode(x, y, ix, iy, ox, oy, NodeType.SYMMETRIC)

    fun ellipse(cx: Float, cy: Float, rx: Float, ry: Float): BezierPath {
        val p = BezierPath()
        p.nodes.add(sym(cx + rx, cy, cx + rx, cy - K * ry, cx + rx, cy + K * ry))
        p.nodes.add(sym(cx, cy + ry, cx + K * rx, cy + ry, cx - K * rx, cy + ry))
        p.nodes.add(sym(cx - rx, cy, cx - rx, cy + K * ry, cx - rx, cy - K * ry))
        p.nodes.add(sym(cx, cy - ry, cx - K * rx, cy - ry, cx + K * rx, cy - ry))
        p.closed = true
        return p
    }

    fun rect(cx: Float, cy: Float, hw: Float, hh: Float): BezierPath {
        val p = BezierPath()
        p.nodes.add(BNode(cx - hw, cy - hh)); p.nodes.add(BNode(cx + hw, cy - hh))
        p.nodes.add(BNode(cx + hw, cy + hh)); p.nodes.add(BNode(cx - hw, cy + hh))
        p.closed = true
        return p
    }

    fun roundRect(cx: Float, cy: Float, hw: Float, hh: Float): BezierPath {
        val l = cx - hw; val r = cx + hw; val t = cy - hh; val b = cy + hh
        val rx = hw * 0.4f; val ry = hh * 0.4f
        val p = BezierPath()
        p.nodes.add(BNode(l + rx, t, l + rx - K * rx, t, l + rx, t))
        p.nodes.add(BNode(r - rx, t, r - rx, t, r - rx + K * rx, t))
        p.nodes.add(BNode(r, t + ry, r, t + ry - K * ry, r, t + ry))
        p.nodes.add(BNode(r, b - ry, r, b - ry, r, b - ry + K * ry))
        p.nodes.add(BNode(r - rx, b, r - rx + K * rx, b, r - rx, b))
        p.nodes.add(BNode(l + rx, b, l + rx, b, l + rx - K * rx, b))
        p.nodes.add(BNode(l, b - ry, l, b - ry + K * ry, l, b - ry))
        p.nodes.add(BNode(l, t + ry, l, t + ry, l, t + ry - K * ry))
        p.closed = true
        return p
    }

    fun polygon(cx: Float, cy: Float, radius: Float, n: Int, ia: Float): BezierPath {
        val p = BezierPath()
        for (i in 0 until n) {
            val a = (-Math.PI / 2 + 2 * Math.PI * i / n)
            p.nodes.add(BNode(cx + (radius * cos(a) / ia).toFloat(), cy + (radius * sin(a)).toFloat()))
        }
        p.closed = true
        return p
    }

    /** [r] is the physical radius (height units) of the equivalent circle. */
    fun create(kind: Int, cx: Float, cy: Float, r: Float, ia: Float): BezierPath = when (kind) {
        CIRCLE -> ellipse(cx, cy, r / ia, r)
        ELLIPSE -> ellipse(cx, cy, r * 1.35f / ia, r * 0.75f)
        RECT -> rect(cx, cy, r * 0.9f / ia, r * 0.9f)
        ROUND_RECT -> roundRect(cx, cy, r * 0.95f / ia, r * 0.85f)
        TRIANGLE -> polygon(cx, cy, r * 1.25f, 3, ia)
        POLYGON -> polygon(cx, cy, r, 6, ia)
        else -> BezierPath().also { it.closed = false }
    }
}
