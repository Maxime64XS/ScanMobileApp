package fr.scanmobile.imaging

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.Closeable
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/** Lecture d'un PDF existant avec le moteur PDF intégré à Android (aperçu, miniatures, réouverture). */
class PdfPages(file: File) : Closeable {
    private val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer = try {
        PdfRenderer(fd)
    } catch (e: Exception) {
        fd.close()
        throw e
    }
    private var closed = false

    val pageCount: Int get() = renderer.pageCount

    /** Rapport largeur / hauteur de chaque page. */
    val aspectRatios: List<Float> = (0 until renderer.pageCount).map { i ->
        renderer.openPage(i).use { it.width.toFloat() / it.height }
    }

    /** Dessine la page [index] dans une image de [widthPx] pixels de large. */
    @Synchronized
    fun render(index: Int, widthPx: Int): Bitmap? {
        if (closed) return null
        return renderer.openPage(index).use { page ->
            val w = widthPx.coerceIn(16, 4000)
            val h = (w.toFloat() * page.height / page.width).roundToInt().coerceAtLeast(16)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.WHITE)
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            bmp
        }
    }

    /** Dessine la page pour que son grand côté fasse [longSidePx]. */
    fun renderLongSide(index: Int, longSidePx: Int): Bitmap? {
        val ratio = aspectRatios[index]
        val width = if (ratio >= 1f) longSidePx else (longSidePx * ratio).roundToInt()
        return render(index, max(16, width))
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        renderer.close()
        fd.close()
    }

    companion object {
        /** Reconstruit les pages d'un PDF en images (pour modifier un ancien PDF). */
        fun extractPages(
            pdf: File,
            longSidePx: Int,
            onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
            newFile: () -> File,
        ): List<File> = PdfPages(pdf).use { doc ->
            (0 until doc.pageCount).map { i ->
                onProgress(i, doc.pageCount)
                val bmp = requireNotNull(doc.renderLongSide(i, longSidePx))
                val f = newFile()
                BitmapUtils.saveJpeg(bmp, f, 92)
                bmp.recycle()
                f
            }
        }

        /** Crée la miniature de la 1re page. */
        fun thumbnail(pdf: File, target: File, longSidePx: Int = 360) = PdfPages(pdf).use { doc ->
            val bmp = requireNotNull(doc.renderLongSide(0, longSidePx))
            BitmapUtils.saveJpeg(bmp, target, 80)
            bmp.recycle()
        }
    }
}
