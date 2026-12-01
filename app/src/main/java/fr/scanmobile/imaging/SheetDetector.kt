package fr.scanmobile.imaging

import kotlin.math.abs

/**
 * Détection automatique des 4 coins d'une feuille sur une photo (feuille claire sur fond plus sombre).
 * Travaille sur une petite image (~300 px) : instantané.
 */
object SheetDetector {

    /**
     * @return 8 valeurs normalisées 0..1 (haut-gauche, haut-droite, bas-droite, bas-gauche ; x puis y),
     * ou null si aucune feuille nette n'est trouvée, ou si la feuille occupe déjà toute l'image.
     */
    fun detect(argb: IntArray, width: Int, height: Int, maxArea: Float = 0.93f): FloatArray? =
        detectLuminance(ImageOps.luminance(argb), width, height, maxArea)

    /** Même chose à partir de la luminance (0..255), ex. le canal Y d'une image de la caméra. */
    fun detectLuminance(luminance: IntArray, width: Int, height: Int, maxArea: Float = 0.93f): FloatArray? {
        if (width < 16 || height < 16) return null
        val lum = smooth(luminance, width, height)

        // Seuil d'Otsu : sépare « clair » (papier) et « sombre » (fond)
        val hist = IntArray(256)
        for (v in lum) hist[v]++
        val total = lum.size
        var sumAll = 0L
        for (v in 0..255) sumAll += v.toLong() * hist[v]
        var wB = 0L
        var sumB = 0L
        var best = -1.0
        var threshold = 128
        var meanDark = 0.0
        var meanBright = 0.0
        for (t in 0..254) {
            wB += hist[t]
            if (wB == 0L) continue
            val wF = total - wB
            if (wF == 0L) break
            sumB += t.toLong() * hist[t]
            val mB = sumB.toDouble() / wB
            val mF = (sumAll - sumB).toDouble() / wF
            val between = wB.toDouble() * wF * (mB - mF) * (mB - mF)
            if (between > best) {
                best = between; threshold = t; meanDark = mB; meanBright = mF
            }
        }
        if (meanBright - meanDark < 35) return null // pas assez de contraste feuille / fond

        // Plus grande zone claire connexe = la feuille
        val label = IntArray(total) { -1 }
        val queue = IntArray(total)
        var bestLabel = -1
        var bestSize = 0
        var current = 0
        for (start in 0 until total) {
            if (lum[start] <= threshold || label[start] != -1) continue
            var head = 0
            var tail = 0
            queue[tail++] = start
            label[start] = current
            while (head < tail) {
                val p = queue[head++]
                val x = p % width
                val y = p / width
                if (x > 0) tail = visit(p - 1, lum, threshold, label, current, queue, tail)
                if (x < width - 1) tail = visit(p + 1, lum, threshold, label, current, queue, tail)
                if (y > 0) tail = visit(p - width, lum, threshold, label, current, queue, tail)
                if (y < height - 1) tail = visit(p + width, lum, threshold, label, current, queue, tail)
            }
            if (tail > bestSize) {
                bestSize = tail; bestLabel = current
            }
            current++
        }
        if (bestLabel < 0 || bestSize < total * 0.1) return null

        // Coins = points extrêmes de la zone (fonctionne pour une feuille tournée de moins de 45°)
        var tl = 0; var tr = 0; var br = 0; var bl = 0
        var minSum = Int.MAX_VALUE; var maxSum = Int.MIN_VALUE
        var maxDiff = Int.MIN_VALUE; var minDiff = Int.MAX_VALUE
        for (p in 0 until total) {
            if (label[p] != bestLabel) continue
            val x = p % width
            val y = p / width
            val s = x + y
            val d = x - y
            if (s < minSum) { minSum = s; tl = p }
            if (s > maxSum) { maxSum = s; br = p }
            if (d > maxDiff) { maxDiff = d; tr = p }
            if (d < minDiff) { minDiff = d; bl = p }
        }
        val corners = intArrayOf(tl, tr, br, bl)
        val out = FloatArray(8)
        corners.forEachIndexed { i, p ->
            out[2 * i] = ((p % width) + 0.5f) / width
            out[2 * i + 1] = ((p / width) + 0.5f) / height
        }
        val area = quadArea(out)
        // Trop petit = pas une feuille ; presque toute l'image = déjà bien recadré
        if (area < 0.15f || area > maxArea) return null
        return out
    }

    private fun visit(q: Int, lum: IntArray, threshold: Int, label: IntArray, current: Int, queue: IntArray, tail: Int): Int {
        if (lum[q] > threshold && label[q] == -1) {
            label[q] = current
            queue[tail] = q
            return tail + 1
        }
        return tail
    }

    /** Flou 3x3 : efface l'écriture fine pour que la feuille soit une zone claire continue. */
    private fun smooth(lum: IntArray, w: Int, h: Int) = IntArray(lum.size) { i ->
        val x = i % w
        val y = i / w
        var s = 0
        var n = 0
        for (dy in -1..1) for (dx in -1..1) {
            val xx = x + dx
            val yy = y + dy
            if (xx in 0 until w && yy in 0 until h) {
                s += lum[yy * w + xx]; n++
            }
        }
        s / n
    }

    /** Aire d'un quadrilatère (coordonnées normalisées) par la formule du lacet. */
    fun quadArea(c: FloatArray): Float {
        var a = 0f
        for (i in 0 until 4) {
            val j = (i + 1) % 4
            a += c[2 * i] * c[2 * j + 1] - c[2 * j] * c[2 * i + 1]
        }
        return abs(a) / 2
    }
}
