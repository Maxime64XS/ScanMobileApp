package fr.scanmobile

import fr.scanmobile.imaging.ImageOps
import fr.scanmobile.pdf.ImageKind
import fr.scanmobile.pdf.PdfPageImage
import fr.scanmobile.pdf.PdfWriter
import fr.scanmobile.ui.MainViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PdfAndImageTest {

    /** Fausse feuille manuscrite (ARGB) : papier gris clair avec une ombre, et des traits d'encre. */
    private fun fakeSheet(w: Int, h: Int): IntArray {
        val px = IntArray(w * h) { i ->
            val s = 225 - ((i % w) * 50 / w)
            (0xFF shl 24) or (s shl 16) or (s shl 8) or (s - 5)
        }
        for (line in 1..20) {
            val y0 = line * h / 22
            for (x in w / 10 until w * 8 / 10) {
                val y = y0 + (x - w / 10) * (line % 3) * 5 / (w * 7 / 10)
                for (dy in -2..1) px[(y + dy) * w + x] = 0xFF1E2878.toInt()
            }
        }
        return px
    }

    @Test
    fun bitonalKeepsInkAndRemovesShadow() {
        val argb = fakeSheet(400, 560)
        val bits = ImageOps.bradleyBitonal(ImageOps.luminance(argb), 400, 560)
        val rowBytes = 50
        assertEquals(rowBytes * 560, bits.size)
        fun isBlack(x: Int, y: Int) = (bits[y * rowBytes + x / 8].toInt() and (0x80 ushr (x % 8))) == 0
        // L'encre est noire
        val y = 1 * 560 / 22
        assertTrue(isBlack(200, y))
        // Le papier, même dans l'ombre (à droite), est blanc
        assertTrue(!isBlack(390, 300))
        assertTrue(!isBlack(5, 300))
        val blackCount = (0 until 560).sumOf { yy -> (0 until 400).count { xx -> isBlack(xx, yy) } }
        assertTrue("trop de noir : $blackCount", blackCount < 400 * 560 / 8)
    }

    @Test
    fun flattenRemovesShadowButKeepsInk() {
        val w = 400
        val h = 560
        val lum = ImageOps.luminance(fakeSheet(w, h))
        val flat = ImageOps.flattenBackground(lum, w, h)
        // Papier à gauche (clair) et à droite (ombre) : tous deux quasi blancs après correction
        assertTrue("papier clair : ${flat[300 * w + 5]}", flat[300 * w + 5] > 240)
        assertTrue("papier dans l'ombre : ${flat[300 * w + 395]} (avant ${lum[300 * w + 395]})", flat[300 * w + 395] > 240)
        // L'encre reste sombre
        val inkY = 560 / 22
        assertTrue("encre : ${flat[inkY * w + 200]}", flat[inkY * w + 200] < 120)
    }

    @Test
    fun colorFlattenKeepsBlueInkAndWhitensPaper() {
        val w = 400
        val h = 560
        val out = ImageOps.flattenColor(fakeSheet(w, h), w, h)
        fun rgb(i: Int) = Triple((out[i] shr 16) and 0xFF, (out[i] shr 8) and 0xFF, out[i] and 0xFF)
        // Papier dans l'ombre → blanc
        val (pr, pg, pb) = rgb(300 * w + 395)
        assertTrue("papier : $pr,$pg,$pb", pr > 235 && pg > 235 && pb > 235)
        // Encre bleue → reste bleue (bleu nettement au-dessus du rouge)
        val (ir, _, ib) = rgb((560 / 22) * w + 200)
        assertTrue("encre : $ir,$ib", ib > ir + 40)
    }

    @Test
    fun levelsWhitenPaper() {
        val lum = ImageOps.luminance(fakeSheet(200, 280))
        val (black, white) = ImageOps.levels(lum)
        assertTrue(white in 150..230)
        assertTrue(black < 80)
        val gray = ImageOps.applyLevelsGray(lum, black, white)
        // Papier clair → blanc pur
        assertEquals(255, gray[100 * 200 + 5] and 0xFF)
    }

    @Test
    fun writesValidPdf() {
        val pages = mutableListOf<PdfPageImage>()
        // Page JPEG portrait
        val jpeg = javaClass.getResourceAsStream("/sheet.jpg")!!.readBytes()
        pages += PdfPageImage(ImageKind.JPEG, 600, 840, jpeg.size.toLong()) { it.write(jpeg) }
        // Page noir et blanc paysage
        val bits = ImageOps.bradleyBitonal(ImageOps.luminance(fakeSheet(900, 640)), 900, 640)
        val deflated = ImageOps.deflate(bits)
        pages += PdfPageImage(ImageKind.BITONAL, 900, 640, deflated.size.toLong()) { it.write(deflated) }

        val out = File(System.getProperty("java.io.tmpdir"), "scanmobile-test.pdf")
        out.outputStream().use { PdfWriter.write(it, pages, "Maths – TD n°3 éàü") }
        val text = out.readBytes().toString(Charsets.ISO_8859_1)
        assertTrue(text.startsWith("%PDF-1.4"))
        assertTrue(text.trimEnd().endsWith("%%EOF"))
        assertTrue(text.contains("/Count 2"))
        println("PDF de test : ${out.path} (${out.length()} octets)")
    }

    @Test
    fun cleansNames() {
        assertEquals("Maths - TD3", MainViewModel.cleanName("  Maths - TD3.PDF "))
        assertEquals("a-b-c", MainViewModel.cleanName("a/b:c"))
        assertEquals("Cours\\Maths", MainViewModel.cleanFolder("/Cours//Maths/"))
        assertEquals("Cours\\Maths", MainViewModel.cleanFolder("Cours\\Maths"))
        assertEquals("Admin", MainViewModel.cleanFolder("../Admin"))
    }
}
