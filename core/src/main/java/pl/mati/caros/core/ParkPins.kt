package pl.mati.caros.core

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF

/** Pinezki parkingów na mapę: numer jak na liście, zielona – darmowy, wybrany większy. */
object ParkPins {
    fun key(n: Int, free: Boolean, sel: Boolean) = "park_${n}_${if (free) "g" else "b"}${if (sel) "s" else ""}"

    fun bitmap(n: Int, free: Boolean, sel: Boolean, density: Float): Bitmap {
        val w = (if (sel) 50f else 38f) * density
        val h = w * 1.24f
        val b = Bitmap.createBitmap(w.toInt(), h.toInt(), Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val m = w * 0.06f
        val box = RectF(m, m, w - m, w - m)
        val r = w * 0.26f
        fun shape(grow: Float) = Path().apply {
            addRoundRect(RectF(box.left - grow, box.top - grow, box.right + grow, box.bottom + grow), r + grow, r + grow, Path.Direction.CW)
            val t = Path().apply { moveTo(w * 0.34f - grow, w * 0.9f); lineTo(w * 0.66f + grow, w * 0.9f); lineTo(w / 2, h - m + grow); close() }
            op(t, Path.Op.UNION)
        }
        p.color = android.graphics.Color.WHITE
        c.drawPath(shape(m * 0.9f), p)
        p.color = if (sel) android.graphics.Color.rgb(232, 110, 20) else if (free) android.graphics.Color.rgb(30, 158, 85) else android.graphics.Color.rgb(31, 111, 224)
        c.drawPath(shape(0f), p)
        p.color = android.graphics.Color.WHITE
        p.textAlign = Paint.Align.CENTER
        p.isFakeBoldText = true
        p.textSize = w * 0.52f
        c.drawText("$n", w / 2, box.centerY() - (p.ascent() + p.descent()) / 2, p)
        return b
    }
}
