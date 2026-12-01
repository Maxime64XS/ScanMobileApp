package fr.scanmobile.imaging

import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream

/**
 * Traitements d'image sur des tableaux de pixels (sans dépendance Android,
 * donc testables sur PC).
 */
object ImageOps {

    /** Luminance 0..255 de chaque pixel ARGB. */
    fun luminance(argb: IntArray): IntArray = IntArray(argb.size) { i ->
        val c = argb[i]
        val r = (c shr 16) and 0xFF
        val g = (c shr 8) and 0xFF
        val b = c and 0xFF
        (r * 77 + g * 150 + b * 29) shr 8
    }

    /**
     * Supprime les ombres : estime la luminosité du papier zone par zone (carrés de ~1/48 de page,
     * en prenant le plus clair de chaque zone, puis lissé), et divise chaque pixel par ce fond.
     * Renvoie la luminosité estimée du papier pour chaque pixel.
     */
    fun backgroundMap(lum: IntArray, width: Int, height: Int): FloatArray {
        val block = maxOf(16, maxOf(width, height) / 48)
        val gw = (width + block - 1) / block
        val gh = (height + block - 1) / block
        var grid = IntArray(gw * gh)
        for (gy in 0 until gh) {
            for (gx in 0 until gw) {
                // 2e valeur la plus claire de la zone (évite un pixel parasite isolé)
                var m1 = 0
                var m2 = 0
                val y0 = gy * block
                val x0 = gx * block
                for (y in y0 until minOf(height, y0 + block) step 2) {
                    val off = y * width
                    for (x in x0 until minOf(width, x0 + block) step 2) {
                        val v = lum[off + x]
                        if (v > m1) {
                            m2 = m1; m1 = v
                        } else if (v > m2) {
                            m2 = v
                        }
                    }
                }
                grid[gy * gw + gx] = maxOf(m2, 1)
            }
        }
        // Une zone pleine d'encre (gros trait, schéma) paraît sombre : on la remplace par ses voisines
        // plus claires (dilatation), puis on lisse.
        grid = dilate(grid, gw, gh)
        repeat(2) { grid = boxBlur(grid, gw, gh) }

        val out = FloatArray(lum.size)
        for (y in 0 until height) {
            val fy = ((y + 0.5f) / block - 0.5f).coerceIn(0f, (gh - 1).toFloat())
            val y1 = fy.toInt()
            val y2 = minOf(y1 + 1, gh - 1)
            val wy = fy - y1
            for (x in 0 until width) {
                val fx = ((x + 0.5f) / block - 0.5f).coerceIn(0f, (gw - 1).toFloat())
                val x1 = fx.toInt()
                val x2 = minOf(x1 + 1, gw - 1)
                val wx = fx - x1
                val top = grid[y1 * gw + x1] * (1 - wx) + grid[y1 * gw + x2] * wx
                val bottom = grid[y2 * gw + x1] * (1 - wx) + grid[y2 * gw + x2] * wx
                out[y * width + x] = top * (1 - wy) + bottom * wy
            }
        }
        return out
    }

    /** Version gris : luminance divisée par le fond du papier. */
    fun flattenBackground(lum: IntArray, width: Int, height: Int): IntArray {
        val bg = backgroundMap(lum, width, height)
        return IntArray(lum.size) { i -> (lum[i] * 255f / bg[i]).toInt().coerceIn(0, 255) }
    }

    /**
     * Version couleur : chaque canal est divisé par le fond du papier (ombres supprimées,
     * papier blanc), puis le contraste est légèrement renforcé. Les couleurs des stylos restent.
     */
    fun flattenColor(argb: IntArray, width: Int, height: Int): IntArray {
        val lum = luminance(argb)
        val bg = backgroundMap(lum, width, height)
        val flatLum = IntArray(lum.size) { i -> (lum[i] * 255f / bg[i]).toInt().coerceIn(0, 255) }
        val (black, white) = levels(flatLum)
        val scale = 255f / (white - black)
        return IntArray(argb.size) { i ->
            val c = argb[i]
            val k = 255f / bg[i]
            fun ch(v: Int) = (((v * k) - black) * scale).toInt().coerceIn(0, 255)
            (0xFF shl 24) or (ch((c shr 16) and 0xFF) shl 16) or (ch((c shr 8) and 0xFF) shl 8) or ch(c and 0xFF)
        }
    }

    private fun dilate(g: IntArray, w: Int, h: Int) = IntArray(g.size) { i ->
        val x = i % w
        val y = i / w
        var m = 0
        for (dy in -1..1) for (dx in -1..1) {
            val xx = x + dx
            val yy = y + dy
            if (xx in 0 until w && yy in 0 until h) m = maxOf(m, g[yy * w + xx])
        }
        m
    }

    private fun boxBlur(g: IntArray, w: Int, h: Int) = IntArray(g.size) { i ->
        val x = i % w
        val y = i / w
        var sum = 0
        var n = 0
        for (dy in -1..1) for (dx in -1..1) {
            val xx = x + dx
            val yy = y + dy
            if (xx in 0 until w && yy in 0 until h) {
                sum += g[yy * w + xx]; n++
            }
        }
        sum / n
    }

    /**
     * Calcule les niveaux noir/blanc d'une feuille scannée : le papier (majoritaire)
     * devient blanc pur, ce qui améliore la lisibilité et réduit beaucoup le poids du JPEG.
     */
    fun levels(lum: IntArray): Pair<Int, Int> {
        val hist = IntArray(256)
        for (v in lum) hist[v]++
        fun percentile(p: Double): Int {
            val target = (lum.size * p).toLong()
            var acc = 0L
            for (v in 0..255) {
                acc += hist[v]
                if (acc > target) return v
            }
            return 255
        }
        val median = percentile(0.5)
        // Page surtout claire (cas normal) : le papier = la médiane.
        // Sinon (schéma très chargé, page sombre) on reste prudent.
        var white = if (median >= 150) median - 4 else percentile(0.98)
        var black = percentile(0.005)
        if (white - black < 60) {
            black = 0
            white = 255
        }
        white = white.coerceIn(1, 255)
        black = black.coerceIn(0, white - 1)
        return black to white
    }

    /** Applique les niveaux et produit des pixels ARGB gris. */
    fun applyLevelsGray(lum: IntArray, black: Int, white: Int): IntArray {
        val lut = IntArray(256) { v ->
            val g = ((v - black) * 255 / (white - black)).coerceIn(0, 255)
            (0xFF shl 24) or (g shl 16) or (g shl 8) or g
        }
        return IntArray(lum.size) { lut[lum[it]] }
    }

    /**
     * Seuillage adaptatif (méthode de Bradley) : chaque pixel est comparé à la moyenne
     * de son voisinage, ce qui résiste aux ombres et aux variations d'éclairage.
     * Résultat empaqueté en 1 bit/pixel (1 = blanc, 0 = noir), lignes alignées sur l'octet,
     * comme attendu par un PDF /DeviceGray /BitsPerComponent 1.
     */
    fun bradleyBitonal(lum: IntArray, width: Int, height: Int, sensitivity: Double = 0.22): ByteArray {
        val iw = width + 1
        val integral = IntArray(iw * (height + 1))
        for (y in 0 until height) {
            var rowSum = 0
            val rowOff = y * width
            for (x in 0 until width) {
                rowSum += lum[rowOff + x]
                integral[(y + 1) * iw + x + 1] = integral[y * iw + x + 1] + rowSum
            }
        }
        val half = maxOf(8, width / 16)
        val rowBytes = (width + 7) / 8
        val out = ByteArray(rowBytes * height)
        val factor = 1.0 - sensitivity
        for (y in 0 until height) {
            val y1 = maxOf(0, y - half)
            val y2 = minOf(height - 1, y + half)
            for (x in 0 until width) {
                val x1 = maxOf(0, x - half)
                val x2 = minOf(width - 1, x + half)
                val count = (x2 - x1 + 1) * (y2 - y1 + 1)
                val sum = integral[(y2 + 1) * iw + x2 + 1] - integral[y1 * iw + x2 + 1] -
                    integral[(y2 + 1) * iw + x1] + integral[y1 * iw + x1]
                val v = lum[y * width + x]
                val black = v < 60 || (v < 235 && v.toLong() * count <= (sum * factor).toLong())
                if (!black) {
                    val idx = y * rowBytes + (x shr 3)
                    out[idx] = (out[idx].toInt() or (0x80 ushr (x and 7))).toByte()
                }
            }
        }
        return out
    }

    /** Filtre « Gris » : ombres supprimées, papier blanc, en niveaux de gris. */
    fun grayEnhanced(argb: IntArray, width: Int, height: Int): IntArray {
        val lum = flattenBackground(luminance(argb), width, height)
        val (black, white) = levels(lum)
        return applyLevelsGray(lum, black, white)
    }

    /** Filtre « Noir & blanc » : chaque pixel devient noir ou blanc (seuil adaptatif). */
    fun bitonal(argb: IntArray, width: Int, height: Int): IntArray {
        val bits = bradleyBitonal(luminance(argb), width, height)
        val rowBytes = (width + 7) / 8
        return IntArray(width * height) { i ->
            val x = i % width
            val y = i / width
            val white = (bits[y * rowBytes + (x shr 3)].toInt() and (0x80 ushr (x and 7))) != 0
            if (white) -1 else (0xFF shl 24)
        }
    }

    fun deflate(data: ByteArray): ByteArray {
        val bos = ByteArrayOutputStream(data.size / 8 + 1024)
        DeflaterOutputStream(bos, Deflater(Deflater.BEST_COMPRESSION)).use { it.write(data) }
        return bos.toByteArray()
    }
}
