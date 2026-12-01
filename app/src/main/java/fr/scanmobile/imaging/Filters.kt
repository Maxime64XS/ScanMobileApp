package fr.scanmobile.imaging

import android.graphics.Bitmap
import fr.scanmobile.data.PageFilter
import java.io.File

/** Applique un filtre à l'image sans filtre d'une page. */
object Filters {
    fun render(source: File, filter: PageFilter, target: File) {
        require(filter != PageFilter.ORIGINAL) { "« Original » n'a pas besoin de rendu" }
        val bmp = BitmapUtils.decodeScaled(source, 2800)
        val w = bmp.width
        val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        bmp.recycle()
        val out = when (filter) {
            PageFilter.AMELIORE -> ImageOps.flattenColor(px, w, h)
            PageFilter.GRIS -> ImageOps.grayEnhanced(px, w, h)
            PageFilter.NOIR_BLANC -> ImageOps.bitonal(px, w, h)
            PageFilter.ORIGINAL -> px
        }
        val result = Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
        BitmapUtils.saveJpeg(result, target, 92)
        result.recycle()
    }
}
