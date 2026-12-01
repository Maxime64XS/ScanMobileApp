package fr.scanmobile

import fr.scanmobile.imaging.ImageOps
import fr.scanmobile.imaging.QuadMath
import fr.scanmobile.imaging.SheetDetector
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

    /** Feuille claire tournée sur un fond sombre, avec de l'écriture. */
    private fun sheetOnTable(w: Int, h: Int, quad: List<Pair<Float, Float>>): IntArray {
        fun inside(x: Float, y: Float): Boolean {
            var sign = 0
            for (i in 0 until 4) {
                val (x1, y1) = quad[i]
                val (x2, y2) = quad[(i + 1) % 4]
                val cross = (x2 - x1) * (y - y1) - (y2 - y1) * (x - x1)
                val s = if (cross > 0) 1 else -1
                if (sign == 0) sign = s else if (s != sign) return false
            }
            return true
        }
        return IntArray(w * h) { i ->
            val x = (i % w).toFloat()
            val y = (i / w).toFloat()
            val v = if (inside(x, y)) (if ((i / w) % 12 == 0 && (i % w) % 3 != 0) 60 else 228) else 70
            (0xFF shl 24) or (v shl 16) or (v shl 8) or (v - 10).coerceAtLeast(0)
        }
    }

    @Test
    fun detectsTiltedSheetOnTable() {
        val w = 240
        val h = 320
        val quad = listOf(40f to 30f, 210f to 50f, 195f to 290f, 25f to 270f)
        val c = SheetDetector.detect(sheetOnTable(w, h, quad), w, h)!!
        quad.forEachIndexed { i, (x, y) ->
            assertEquals("x coin $i", x / w, c[2 * i], 0.03f)
            assertEquals("y coin $i", y / h, c[2 * i + 1], 0.03f)
        }
    }

    @Test
    fun noDetectionWhenAlreadyCropped() {
        // Feuille qui remplit déjà toute l'image : rien à recadrer
        val w = 200
        val h = 280
        val c = SheetDetector.detect(sheetOnTable(w, h, listOf(0f to 0f, 199f to 0f, 199f to 279f, 0f to 279f)), w, h)
        assertEquals(null, c)
    }

    @Test
    fun rotatesCornersFromSensorToScreen() {
        // Point en haut à gauche de l'image capteur (paysage) → en haut à droite une fois tournée de 90°
        val sensor = floatArrayOf(0.1f, 0.2f, 0.9f, 0.2f, 0.9f, 0.8f, 0.1f, 0.8f)
        val up = QuadMath.rotate(sensor, 90)
        // Coins remis dans l'ordre haut-gauche, haut-droite, bas-droite, bas-gauche
        assertEquals(0.2f, up[0], 1e-4f); assertEquals(0.1f, up[1], 1e-4f)
        assertEquals(0.8f, up[2], 1e-4f); assertEquals(0.1f, up[3], 1e-4f)
        assertEquals(0.8f, up[4], 1e-4f); assertEquals(0.9f, up[5], 1e-4f)
        assertEquals(0.2f, up[6], 1e-4f); assertEquals(0.9f, up[7], 1e-4f)
        val back = QuadMath.rotate(QuadMath.rotate(up, 270), 90)
        assertTrue(QuadMath.maxShift(up, back) < 1e-4f)
    }

    @Test
    fun detectsSheetFromLuminanceWhenItFillsMostOfTheFrame() {
        val w = 200
        val h = 260
        val quad = listOf(3f to 2f, 196f to 4f, 197f to 257f, 2f to 256f)
        val lum = ImageOps.luminance(sheetOnTable(w, h, quad))
        val c = SheetDetector.detectLuminance(lum, w, h, maxArea = 0.98f)!!
        assertEquals(3f / w, c[0], 0.03f)
        assertEquals(257f / h, c[5], 0.03f)
    }

    /**
     * Scène réaliste : feuille (éventuellement à lignes, avec marge rouge) posée de travers
     * sur une table, avec du bruit (grain de la photo).
     */
    private fun scene(
        w: Int, h: Int, quad: List<Pair<Float, Float>>,
        paper: Triple<Int, Int, Int>, table: Triple<Int, Int, Int>,
        noise: Int, ruled: Boolean = false, seed: Long = 1,
    ): IntArray {
        val rnd = java.util.Random(seed)
        fun inside(x: Float, y: Float): Boolean {
            var sign = 0
            for (i in 0 until 4) {
                val (x1, y1) = quad[i]
                val (x2, y2) = quad[(i + 1) % 4]
                val s = if ((x2 - x1) * (y - y1) - (y2 - y1) * (x - x1) > 0) 1 else -1
                if (sign == 0) sign = s else if (s != sign) return false
            }
            return true
        }
        val (qx, qy) = quad[0]
        return IntArray(w * h) { i ->
            val x = (i % w).toFloat()
            val y = (i / w).toFloat()
            var (r, g, b) = if (inside(x, y)) paper else table
            if (ruled && inside(x, y)) {
                val ly = (y - qy).toInt()
                if (ly > 20 && ly % 14 in 0..1) { r = 90; g = 110; b = 190 }       // lignes du cahier
                if ((x - qx).toInt() in 28..29) { r = 220; g = 90; b = 90 }        // marge rouge
            }
            val n = if (noise > 0) rnd.nextInt(2 * noise + 1) - noise else 0
            (0xFF shl 24) or ((r + n).coerceIn(0, 255) shl 16) or ((g + n).coerceIn(0, 255) shl 8) or (b + n).coerceIn(0, 255)
        }
    }

    private fun assertCorners(expected: List<Pair<Float, Float>>, c: FloatArray?, w: Int, h: Int, tol: Float = 0.025f) {
        requireNotNull(c) { "feuille non détectée" }
        expected.forEachIndexed { i, (x, y) ->
            assertEquals("x coin $i", x / w, c[2 * i], tol)
            assertEquals("y coin $i", y / h, c[2 * i + 1], tol)
        }
    }

    private val tilted = listOf(52f to 40f, 268f to 58f, 252f to 380f, 34f to 362f)

    @Test
    fun detectsWhiteSheetOnLightBeigeTable() {
        // Écart de luminosité faible (l'ancienne méthode échouait), mais la couleur diffère
        val img = scene(320, 420, tilted, Triple(240, 238, 234), Triple(222, 208, 186), noise = 5)
        assertCorners(tilted, SheetDetector.detect(img, 320, 420), 320, 420)
    }

    @Test
    fun detectsWhiteSheetOnWhiteTable() {
        val img = scene(320, 420, tilted, Triple(246, 246, 244), Triple(230, 230, 229), noise = 3)
        assertCorners(tilted, SheetDetector.detect(img, 320, 420), 320, 420, tol = 0.03f)
    }

    @Test
    fun ignoresNotebookLinesAndFindsOuterEdge() {
        val img = scene(320, 420, tilted, Triple(244, 243, 238), Triple(214, 204, 190), noise = 4, ruled = true)
        val start = System.nanoTime()
        val c = SheetDetector.detect(img, 320, 420)
        println("Détection 320x420 : ${(System.nanoTime() - start) / 1_000_000} ms")
        assertCorners(tilted, c, 320, 420)
    }

    @Test
    fun noDetectionOnEmptyTable() {
        val img = scene(320, 420, listOf(0f to 0f, 0f to 0f, 0f to 0f, 0f to 0f), Triple(240, 240, 240), Triple(214, 204, 190), noise = 6)
        assertEquals(null, SheetDetector.detect(img, 320, 420))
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
    }
}
