package com.wiggle.wall

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min

/**
 * Saved wallpapers: a copy of the photo (bg.jpg) plus its wiggle-area shape, kept in files/saved/.
 *   <id>.jpg    the photo
 *   <id>_t.jpg  small preview (cropped around the wiggle area, outline drawn on it)
 *   <id>.json   {"ts": ..., "shape": "<ShapeStore json>"}   written last, so an item only
 *               shows up in the list once everything else is safely on disk.
 * Applying one puts the photo back to bg.jpg and the shape back to ShapeStore, which is exactly what
 * the live wallpaper already reads, so the running wallpaper picks it up next time it is visible.
 */
object SavedStore {
    class Item(val id: String, val ts: Long)
    enum class SaveResult { SAVED, NO_PHOTO, BAD_SHAPE, DUPLICATE, FAILED }

    private fun dir(ctx: Context) = File(ctx.filesDir, "saved").apply { mkdirs() }

    private fun meta(d: File, id: String): JSONObject? = try {
        JSONObject(File(d, "$id.json").readText())
    } catch (e: Exception) { null }

    fun list(ctx: Context): List<Item> {
        val d = dir(ctx)
        val files = d.listFiles { f -> f.name.endsWith(".json") } ?: return emptyList()
        return files.mapNotNull { f ->
            val id = f.name.removeSuffix(".json")
            val o = meta(d, id) ?: return@mapNotNull null
            Item(id, o.optLong("ts", id.toLongOrNull() ?: 0L))
        }.sortedByDescending { it.ts }
    }

    fun thumb(ctx: Context, id: String): Bitmap? =
        BitmapFactory.decodeFile(File(dir(ctx), "${id}_t.jpg").path)

    fun saveCurrent(ctx: Context, shape: BezierPath): SaveResult {
        val bg = File(ctx.filesDir, "bg.jpg")
        if (!bg.exists()) return SaveResult.NO_PHOTO
        if (shape.size() < 3) return SaveResult.BAD_SHAPE
        val d = dir(ctx)
        val js = ShapeStore.toJson(shape)
        for (it in list(ctx)) {
            if (meta(d, it.id)?.optString("shape") == js && File(d, "${it.id}.jpg").length() == bg.length())
                return SaveResult.DUPLICATE
        }
        val id = System.currentTimeMillis().toString()
        return try {
            bg.copyTo(File(d, "$id.jpg"), overwrite = true)
            writeThumb(bg, shape, File(d, "${id}_t.jpg"))
            File(d, "$id.json").writeText(JSONObject().put("ts", id.toLong()).put("shape", js).toString())
            SaveResult.SAVED
        } catch (e: Throwable) {
            delete(ctx, id)
            SaveResult.FAILED
        }
    }

    /** Restore photo + shape as the current wallpaper setup. Returns false if the item is damaged. */
    fun apply(ctx: Context, id: String): Boolean {
        return try {
            val d = dir(ctx)
            val img = File(d, "$id.jpg")
            val shape = ShapeStore.fromJson(meta(d, id)?.getString("shape") ?: return false) ?: return false
            if (!img.exists() || shape.nodes.size < 3) return false
            val bg = File(ctx.filesDir, "bg.jpg")
            val tmp = File(ctx.filesDir, "bg.tmp")
            img.copyTo(tmp, overwrite = true)           // fresh modified time -> Monet colours refresh too
            if (!tmp.renameTo(bg)) { tmp.copyTo(bg, overwrite = true); tmp.delete() }
            ShapeStore.save(ctx, shape, ShapeStore.imageAspect(ctx))
            true
        } catch (e: Throwable) { false }
    }

    fun delete(ctx: Context, id: String) {
        val d = dir(ctx)
        File(d, "$id.json").delete(); File(d, "$id.jpg").delete(); File(d, "${id}_t.jpg").delete()
    }

    /** 9:16 preview centred on the wiggle area, with the outline drawn so the area is recognisable. */
    private fun writeThumb(bg: File, shape: BezierPath, out: File) {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(bg.path, o)
        var s = 1
        while (o.outWidth / s > 1600 || o.outHeight / s > 1600) s *= 2
        val src = BitmapFactory.decodeFile(bg.path, BitmapFactory.Options().apply { inSampleSize = s })
            ?: throw IllegalStateException("decode failed")
        val sw = src.width.toFloat(); val sh = src.height.toFloat()
        val ta = 9f / 16f
        val cw: Float; val ch: Float
        if (sw / sh > ta) { ch = sh; cw = sh * ta } else { cw = sw; ch = sw / ta }
        val bb = FloatArray(4); shape.bounds(bb)
        val left = ((bb[0] + bb[2]) / 2f * sw - cw / 2f).coerceIn(0f, sw - cw)
        val top = ((bb[1] + bb[3]) / 2f * sh - ch / 2f).coerceIn(0f, sh - ch)
        val tw = 216; val th = 384
        val k = tw / cw
        val bmp = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawBitmap(src, android.graphics.Rect(left.toInt(), top.toInt(), min((left + cw).toInt(), src.width), min((top + ch).toInt(), src.height)),
            RectF(0f, 0f, tw.toFloat(), th.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
        val p = Path()
        shape.toAndroidPath(p, -left * k, -top * k, sw * k, sh * k)
        c.drawPath(p, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = 0x30FFFFFF })
        c.drawPath(p, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 5f; color = 0x66000000; strokeJoin = Paint.Join.ROUND })
        c.drawPath(p, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.5f; color = 0xFFFFFFFF.toInt(); strokeJoin = Paint.Join.ROUND })
        FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.JPEG, 82, it) }
        src.recycle(); bmp.recycle()
    }
}
