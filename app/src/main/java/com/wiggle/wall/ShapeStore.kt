package com.wiggle.wall

import android.content.Context
import android.content.SharedPreferences
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Path
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Draw the path into an android Path, mapping uv -> ox + u*sx, oy + v*sy. */
fun BezierPath.toAndroidPath(out: Path, ox: Float, oy: Float, sx: Float, sy: Float) {
    out.rewind()
    val n = nodes.size
    if (n == 0) return
    out.moveTo(ox + nodes[0].x * sx, oy + nodes[0].y * sy)
    for (s in 0 until segCount()) {
        val a = nodes[s]; val b = nodes[(s + 1) % n]
        if (!a.hasOut() && !b.hasIn()) out.lineTo(ox + b.x * sx, oy + b.y * sy)
        else out.cubicTo(ox + a.ox * sx, oy + a.oy * sy, ox + b.ix * sx, oy + b.iy * sy, ox + b.x * sx, oy + b.y * sy)
    }
    if (closed && n >= 2) out.close()
}

/**
 * Persistence. The shape is stored as JSON under "shape" in the "w" SharedPreferences.
 * Legacy keys cx, cy, r are still written so older code paths keep working, and are used to
 * migrate old installs into an editable circular path.
 */
object ShapeStore {
    const val PREFS = "w"
    const val KEY = "shape"

    fun toJson(p: BezierPath): String {
        val arr = JSONArray()
        for (i in 0 until p.nodes.size) {
            val n = p.nodes[i]
            arr.put(JSONObject()
                .put("x", n.x.toDouble()).put("y", n.y.toDouble())
                .put("ix", n.ix.toDouble()).put("iy", n.iy.toDouble())
                .put("ox", n.ox.toDouble()).put("oy", n.oy.toDouble())
                .put("t", n.type))
        }
        return JSONObject().put("v", 1).put("c", p.closed).put("n", arr).toString()
    }

    fun fromJson(s: String): BezierPath? = try {
        val o = JSONObject(s)
        val arr = o.getJSONArray("n")
        val bp = BezierPath()
        bp.closed = o.optBoolean("c", true)
        for (i in 0 until arr.length()) {
            val a = arr.getJSONObject(i)
            bp.nodes.add(BNode(
                a.getDouble("x").toFloat(), a.getDouble("y").toFloat(),
                a.getDouble("ix").toFloat(), a.getDouble("iy").toFloat(),
                a.getDouble("ox").toFloat(), a.getDouble("oy").toFloat(),
                a.optInt("t", 0)))
        }
        bp
    } catch (e: Exception) { null }

    fun imageAspect(ctx: Context): Float {
        val f = File(ctx.filesDir, "bg.jpg")
        if (!f.exists()) return 1f
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        return if (o.outWidth > 0 && o.outHeight > 0) o.outWidth.toFloat() / o.outHeight else 1f
    }

    fun load(ctx: Context, ia: Float = imageAspect(ctx)): BezierPath {
        val p = ctx.getSharedPreferences(PREFS, 0)
        val s = p.getString(KEY, null)
        if (s != null) {
            val sh = fromJson(s)
            if (sh != null && sh.nodes.size >= 3) return sh
        }
        // migration from the old circle (cx, cy, r; r is relative to image height)
        val r = p.getFloat("r", .15f)
        return ShapeTemplates.ellipse(p.getFloat("cx", .5f), p.getFloat("cy", .5f), r / ia, r)
    }

    /** Changes whenever the stored geometry changes; used to decide when to rebuild the mask. */
    fun signature(p: SharedPreferences): String =
        p.getString(KEY, null) ?: "L${p.getFloat("cx", .5f)}_${p.getFloat("cy", .5f)}_${p.getFloat("r", .15f)}"

    fun save(ctx: Context, p: BezierPath, ia: Float) {
        val bb = FloatArray(4); p.bounds(bb)
        val r = sqrt(p.area(ia) / PI.toFloat()).coerceIn(0.01f, 0.5f)
        ctx.getSharedPreferences(PREFS, 0).edit()
            .putString(KEY, toJson(p))
            .putFloat("cx", (bb[0] + bb[2]) / 2f).putFloat("cy", (bb[1] + bb[3]) / 2f).putFloat("r", r)
            .apply()
    }
}

/** Soft falloff mask covering the shape's bounds only (in uv: origin x0,y0, size sx,sy). */
class MaskData(val w: Int, val h: Int, val x0: Float, val y0: Float, val sx: Float, val sy: Float, val data: ByteArray)

/**
 * Rasterises the path to a small ALPHA mask. Value 0 at/outside the outline, ramping up towards the
 * inside. The blur width / remap were fitted numerically so that a circle reproduces the old
 * shader's falloff (1 - smoothstep(0.65 r, r)) to within ~0.035 RMS. Built only when geometry changes.
 */
object ShapeMask {
    private const val RES = 256
    private const val EDGE_PX = 3f

    fun build(path: BezierPath, ia: Float): MaskData? {
        if (path.nodes.size < 3) return null
        val bb = FloatArray(4); path.bounds(bb)
        val physW = (bb[2] - bb[0]) * ia; val physH = bb[3] - bb[1]
        if (physW < 1e-4f || physH < 1e-4f) return null
        val rEq = sqrt(path.area(ia) / PI.toFloat())
        if (rEq < 1e-4f) return null

        val k = (RES - 2f * EDGE_PX) / max(physW, physH)          // pixels per physical unit
        val pad = EDGE_PX / k
        val mw = max(4, Math.ceil(((physW + 2 * pad) * k).toDouble()).toInt())
        val mh = max(4, Math.ceil(((physH + 2 * pad) * k).toDouble()).toInt())
        val x0p = bb[0] * ia - pad; val y0p = bb[1] - pad

        val bmp = Bitmap.createBitmap(mw, mh, Bitmap.Config.ALPHA_8)
        val ap = Path()
        path.toAndroidPath(ap, -x0p * k, -y0p * k, ia * k, k)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = 0xFF000000.toInt() }
        Canvas(bmp).drawPath(ap, paint)
        val rowBytes = bmp.rowBytes
        val raw = ByteArray(rowBytes * mh)
        bmp.copyPixelsToBuffer(ByteBuffer.wrap(raw))
        bmp.recycle()

        var a = FloatArray(mw * mh)
        for (y in 0 until mh) for (x in 0 until mw) a[y * mw + x] = (raw[y * rowBytes + x].toInt() and 0xFF) / 255f
        var b = FloatArray(mw * mh)

        // blur half-width = 0.35 r (physical), capped for thin shapes
        val bw = min(0.6f * rEq, 0.5f * min(physW, physH)) * k
        val rb = max(1, Math.round(bw / 3f))
        for (pass in 0 until 3) {
            blur(a, b, mw, mh, rb, true)
            blur(b, a, mw, mh, rb, false)
        }
        val out = ByteArray(mw * mh)
        for (i in out.indices) {
            val t = ((a[i] - 0.5f) / 0.45f).coerceIn(0f, 1f)
            out[i] = (t * 255f + 0.5f).toInt().toByte()
        }
        return MaskData(mw, mh, x0p / ia, y0p, mw / k / ia, mh / k, out)
    }

    private fun blur(src: FloatArray, dst: FloatArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
        val lines = if (horizontal) h else w
        val len = if (horizontal) w else h
        val lineStride = if (horizontal) w else 1
        val step = if (horizontal) 1 else w
        val div = (2 * r + 1).toFloat()
        for (l in 0 until lines) {
            val base = l * lineStride
            var sum = 0f
            for (i in -r..r) if (i in 0 until len) sum += src[base + i * step]
            for (i in 0 until len) {
                dst[base + i * step] = sum / div
                val add = i + r + 1; val rem = i - r
                if (add < len) sum += src[base + add * step]
                if (rem >= 0) sum -= src[base + rem * step]
            }
        }
    }
}
