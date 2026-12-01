package fr.scanmobile.imaging

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import java.io.File
import kotlin.math.hypot
import kotlin.math.max

/** Opérations de retouche qui produisent un nouveau fichier JPEG. */
object PageEdits {

    fun rotate(source: File, target: File, degrees: Int) {
        val src = BitmapUtils.decodeFull(source)
        val m = Matrix().apply { postRotate(degrees.toFloat()) }
        val out = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        BitmapUtils.saveJpeg(out, target)
        if (out !== src) out.recycle()
        src.recycle()
    }

    /**
     * Recadrage à 4 coins avec correction de perspective.
     * [corners] = 8 valeurs normalisées 0..1 : haut-gauche, haut-droite, bas-droite, bas-gauche (x, y).
     */
    fun cropQuad(source: File, target: File, corners: FloatArray) {
        val src = BitmapUtils.decodeFull(source)
        val out = warp(src, corners)
        BitmapUtils.saveJpeg(out, target)
        out.recycle()
        src.recycle()
    }

    /** Redresse la zone délimitée par [corners] (normalisés 0..1) en une image rectangulaire. */
    fun warp(src: Bitmap, corners: FloatArray): Bitmap {
        val pts = FloatArray(8) { i -> corners[i] * if (i % 2 == 0) src.width else src.height }
        fun dist(a: Int, b: Int) = hypot(pts[2 * a] - pts[2 * b], pts[2 * a + 1] - pts[2 * b + 1])
        val outW = max(dist(0, 1), dist(3, 2)).toInt().coerceAtLeast(16)
        val outH = max(dist(0, 3), dist(1, 2)).toInt().coerceAtLeast(16)
        val dst = floatArrayOf(0f, 0f, outW.toFloat(), 0f, outW.toFloat(), outH.toFloat(), 0f, outH.toFloat())

        val matrix = Matrix()
        check(matrix.setPolyToPoly(pts, 0, dst, 0, 4)) { "Recadrage impossible avec ces coins" }
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        Canvas(out).apply {
            drawColor(Color.WHITE)
            drawBitmap(src, matrix, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        }
        return out
    }
}
