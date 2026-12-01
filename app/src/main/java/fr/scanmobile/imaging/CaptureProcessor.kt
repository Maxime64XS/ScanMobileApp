package fr.scanmobile.imaging

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import java.io.File

/** Transforme une photo du scanner maison en page recadrée, prête pour le brouillon. */
object CaptureProcessor {
    /** Grand côté des pages enregistrées : largement assez pour le PDF (1800 à 2400 px). */
    private const val MAX_LONG_SIDE = 2800

    /**
     * @param jpeg photo brute de la caméra
     * @param rotationDegrees rotation à appliquer pour la remettre droite
     * @param liveCorners contour vu en direct au moment de la photo (secours si la photo n'est pas détectée)
     * @return true si la feuille a été recadrée, false si la photo entière a été gardée
     */
    fun process(jpeg: ByteArray, rotationDegrees: Int, liveCorners: FloatArray?, target: File): Boolean {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, bounds)
        val long = maxOf(bounds.outWidth, bounds.outHeight)
        require(long > 0) { "Photo illisible" }
        var sample = 1
        while (long / (sample * 2) >= MAX_LONG_SIDE) sample *= 2
        val decoded = requireNotNull(
            BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, BitmapFactory.Options().apply { inSampleSize = sample }),
        ) { "Photo illisible" }

        val upright = if (rotationDegrees % 360 != 0) {
            val m = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, m, true).also {
                if (it !== decoded) decoded.recycle()
            }
        } else {
            decoded
        }

        // Détection sur la photo elle-même (plus précise que l'aperçu), sinon le contour vu en direct
        val corners = detect(upright) ?: liveCorners
        val page = if (corners != null) PageEdits.warp(upright, corners) else upright
        BitmapUtils.saveJpeg(page, target, 92)
        if (page !== upright) page.recycle()
        upright.recycle()
        return corners != null
    }

    private fun detect(bmp: Bitmap): FloatArray? {
        // 640 px : assez fin pour placer les coins précisément, et rapide
        val scale = 640f / maxOf(bmp.width, bmp.height)
        val w = (bmp.width * scale).toInt().coerceAtLeast(16)
        val h = (bmp.height * scale).toInt().coerceAtLeast(16)
        val small = Bitmap.createScaledBitmap(bmp, w, h, true)
        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        if (small !== bmp) small.recycle()
        return SheetDetector.detect(px, w, h, maxArea = 0.98f)
    }
}
