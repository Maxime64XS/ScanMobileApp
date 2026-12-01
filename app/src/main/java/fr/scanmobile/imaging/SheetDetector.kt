package fr.scanmobile.imaging

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Détection automatique des 4 coins d'une feuille sur une photo. Travaille sur une petite image
 * (240 à 640 px) : quelques millisecondes.
 *
 * Deux méthodes proposent des quadrilatères candidats :
 * 1. « zone claire » : la feuille est la plus grande zone plus claire que le fond ;
 * 2. « lignes » : on mesure les variations de luminosité ET de couleur entre pixels voisins (bords),
 *    puis on cherche les droites les plus marquées (transformée de Hough) et on assemble des
 *    rectangles à partir de 2 droites plutôt verticales et 2 plutôt horizontales.
 * Chaque candidat est noté en vérifiant que ses 4 côtés suivent vraiment un bord de l'image :
 * ça marche aussi pour une feuille blanche sur une table claire.
 */
object SheetDetector {
    private const val MIN_SCORE = 0.5f

    /** Écart minimal (luminosité + couleur) entre les deux côtés d'un vrai bord de feuille. */
    private const val STEP_MIN = 10f

    /**
     * @return 8 valeurs normalisées 0..1 (haut-gauche, haut-droite, bas-droite, bas-gauche ; x puis y),
     * ou null si aucune feuille nette n'est trouvée, ou si la feuille occupe déjà toute l'image.
     */
    fun detect(argb: IntArray, width: Int, height: Int, maxArea: Float = 0.93f): FloatArray? {
        val y = IntArray(argb.size)
        val cb = IntArray(argb.size)
        val cr = IntArray(argb.size)
        for (i in argb.indices) {
            val c = argb[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            y[i] = (r * 77 + g * 150 + b * 29) shr 8
            cb[i] = (128 + (-43 * r - 85 * g + 128 * b) / 256).coerceIn(0, 255)
            cr[i] = (128 + (128 * r - 107 * g - 21 * b) / 256).coerceIn(0, 255)
        }
        return detectYuv(y, cb, cr, width, height, maxArea)
    }

    /** À partir de la seule luminance (0..255). */
    fun detectLuminance(luminance: IntArray, width: Int, height: Int, maxArea: Float = 0.93f): FloatArray? =
        detectYuv(luminance, null, null, width, height, maxArea)

    /** À partir des canaux Y (luminance) et, si disponibles, Cb/Cr (couleur) d'une image de la caméra. */
    fun detectYuv(y: IntArray, cb: IntArray?, cr: IntArray?, width: Int, height: Int, maxArea: Float = 0.93f): FloatArray? {
        if (width < 16 || height < 16) return null
        val edges = Edges.compute(y, cb, cr, width, height)
        val candidates = ArrayList<FloatArray>()
        regionCandidate(y, width, height)?.let { candidates += it }
        candidates += lineCandidates(edges, width, height)

        var best: FloatArray? = null
        var bestScore = 0f
        for (c in candidates) {
            val area = quadArea(c)
            if (area < 0.12f || area > maxArea || !isConvex(c)) continue
            val support = score(edges, c, width, height)
            // À qualité de bords égale, on préfère le plus grand (le bord de la feuille plutôt
            // qu'un cadre ou des lignes dessinées à l'intérieur)
            val total = support + 0.25f * area
            if (support >= MIN_SCORE && total > bestScore) {
                bestScore = total
                best = c
            }
        }
        return best
    }

    // ---------------------------------------------------------------- bords

    /** Force et direction des bords, en combinant luminosité et couleur. */
    private class Edges(
        val mag: FloatArray,
        val gx: FloatArray,
        val gy: FloatArray,
        val threshold: Float,
        /** Canaux lissés et leur poids, pour comparer les deux côtés d'un bord. */
        val channels: List<Pair<IntArray, Float>>,
    ) {
        companion object {
            fun compute(y: IntArray, cb: IntArray?, cr: IntArray?, w: Int, h: Int): Edges {
                val n = w * h
                val mag = FloatArray(n)
                val gx = FloatArray(n)
                val gy = FloatArray(n)
                // La couleur varie peu en valeur mais compte beaucoup (feuille blanche / table beige)
                val channels = listOfNotNull(y to 1f, cb?.let { it to 2.5f }, cr?.let { it to 2.5f })
                    .map { (ch, weight) -> blur(ch, w, h) to weight }
                for ((b, weight) in channels) {
                    for (yy in 1 until h - 1) {
                        for (xx in 1 until w - 1) {
                            val i = yy * w + xx
                            val sx = (b[i - w + 1] + 2 * b[i + 1] + b[i + w + 1]) - (b[i - w - 1] + 2 * b[i - 1] + b[i + w - 1])
                            val sy = (b[i + w - 1] + 2 * b[i + w] + b[i + w + 1]) - (b[i - w - 1] + 2 * b[i - w] + b[i - w + 1])
                            val m = sqrt((sx * sx + sy * sy).toFloat()) * weight
                            if (m > mag[i]) {
                                mag[i] = m
                                gx[i] = sx.toFloat()
                                gy[i] = sy.toFloat()
                            }
                        }
                    }
                }
                // Seuil : au moins une vraie marche de ~6 niveaux, et dans les 15 % de bords les plus forts
                val sorted = mag.copyOf().also { it.sort() }
                val p85 = sorted[(n * 0.85).toInt().coerceAtMost(n - 1)]
                // (plafonné : une page très écrite ou à lignes ne doit pas « cacher » le bord de la feuille)
                return Edges(mag, gx, gy, p85.coerceIn(24f, 48f), channels)
            }

            private fun blur(src: IntArray, w: Int, h: Int): IntArray {
                val out = IntArray(src.size)
                for (y in 0 until h) for (x in 0 until w) {
                    var s = 0
                    var c = 0
                    for (dy in -1..1) {
                        val yy = y + dy
                        if (yy < 0 || yy >= h) continue
                        for (dx in -1..1) {
                            val xx = x + dx
                            if (xx < 0 || xx >= w) continue
                            s += src[yy * w + xx]; c++
                        }
                    }
                    out[y * w + x] = s / c
                }
                return out
            }
        }
    }

    // ---------------------------------------------------------------- droites (Hough)

    private class Line(val theta: Double, val rho: Double, val border: Boolean = false) {
        val c = cos(theta)
        val s = sin(theta)

        /** Droite plutôt verticale (sa normale est plutôt horizontale). */
        val vertical get() = abs(c) > abs(s)
    }

    private fun lineCandidates(e: Edges, w: Int, h: Int): List<FloatArray> {
        val nTheta = 180
        val diag = hypot(w.toDouble(), h.toDouble()).toInt() + 1
        val nRho = 2 * diag + 1
        val acc = FloatArray(nTheta * nRho)
        val cosT = DoubleArray(nTheta) { cos(it * PI / nTheta) }
        val sinT = DoubleArray(nTheta) { sin(it * PI / nTheta) }
        val off = max(3f, min(w, h) / 60f)
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            val m = e.mag[i]
            if (m < e.threshold) continue
            // Ne garder que les « marches » (bord de feuille), pas les traits fins (lignes du cahier, écriture)
            val gl = hypot(e.gx[i], e.gy[i])
            if (gl <= 0f || stepContrast(e, x.toFloat(), y.toFloat(), e.gx[i] / gl, e.gy[i] / gl, off, w, h) < STEP_MIN) continue
            // La direction du bord donne l'angle de la droite : on ne vote qu'autour de cet angle
            var a = atan2(e.gy[i].toDouble(), e.gx[i].toDouble())
            if (a < 0) a += PI
            val t0 = (a / PI * nTheta).roundToInt()
            for (dt in -5..5) {
                val t = ((t0 + dt) % nTheta + nTheta) % nTheta
                val rho = (x * cosT[t] + y * sinT[t]).roundToInt() + diag
                acc[t * nRho + rho] += m
            }
        }
        // Pics du tableau = droites les plus marquées
        data class Peak(val t: Int, val r: Int, val v: Float)
        var maxV = 0f
        for (v in acc) if (v > maxV) maxV = v
        if (maxV <= 0f) return emptyList()
        val floor = maxV * 0.08f
        val peaks = ArrayList<Peak>()
        for (t in 0 until nTheta) for (r in 1 until nRho - 1) {
            val v = acc[t * nRho + r]
            if (v < floor) continue
            if (v < acc[t * nRho + r - 1] || v < acc[t * nRho + r + 1]) continue
            val tp = ((t - 1 + nTheta) % nTheta) * nRho + r
            val tn = ((t + 1) % nTheta) * nRho + r
            if (v < acc[tp] || v < acc[tn]) continue
            peaks += Peak(t, r, v)
        }
        peaks.sortByDescending { it.v }
        val kept = ArrayList<Peak>()
        for (p in peaks) {
            if (kept.size >= 20) break
            val close = kept.any { k ->
                val dt = min(abs(k.t - p.t), nTheta - abs(k.t - p.t))
                dt <= 3 && abs(k.r - p.r) <= 5 ||
                    dt <= 3 && (k.t - p.t).let { abs(it) > nTheta / 2 } && abs((k.r - diag) + (p.r - diag)) <= 5
            }
            if (!close) kept += p
        }
        val lines = kept.map { Line(it.t * PI / nTheta, (it.r - diag).toDouble()) }
        val verticals = lines.filter { it.vertical }.take(8) + listOf(Line(0.0, 0.0, true), Line(0.0, (w - 1).toDouble(), true))
        val horizontals = lines.filter { !it.vertical }.take(8) + listOf(Line(PI / 2, 0.0, true), Line(PI / 2, (h - 1).toDouble(), true))

        val out = ArrayList<FloatArray>()
        for (a in verticals.indices) for (b in a + 1 until verticals.size) {
            var left = verticals[a]
            var right = verticals[b]
            if (xAt(left, h / 2.0) > xAt(right, h / 2.0)) left = right.also { right = left }
            if (xAt(right, h / 2.0) - xAt(left, h / 2.0) < w * 0.2) continue
            for (c in horizontals.indices) for (d in c + 1 until horizontals.size) {
                var top = horizontals[c]
                var bottom = horizontals[d]
                if (yAt(top, w / 2.0) > yAt(bottom, w / 2.0)) top = bottom.also { bottom = top }
                if (yAt(bottom, w / 2.0) - yAt(top, w / 2.0) < h * 0.2) continue
                if (listOf(left, right, top, bottom).count { it.border } > 1) continue
                val pts = listOf(cross(top, left), cross(top, right), cross(bottom, right), cross(bottom, left))
                if (pts.any { it == null }) continue
                val q = FloatArray(8)
                var inside = true
                pts.forEachIndexed { i, p ->
                    val (px, py) = p!!
                    if (px < -0.03 * w || px > 1.03 * w || py < -0.03 * h || py > 1.03 * h) inside = false
                    q[2 * i] = (((px + 0.5) / w).coerceIn(0.0, 1.0)).toFloat()
                    q[2 * i + 1] = (((py + 0.5) / h).coerceIn(0.0, 1.0)).toFloat()
                }
                if (inside) out += q
            }
        }
        return out
    }

    private fun xAt(l: Line, y: Double) = if (abs(l.c) < 1e-6) Double.MAX_VALUE else (l.rho - y * l.s) / l.c
    private fun yAt(l: Line, x: Double) = if (abs(l.s) < 1e-6) Double.MAX_VALUE else (l.rho - x * l.c) / l.s

    private fun cross(a: Line, b: Line): Pair<Double, Double>? {
        val det = a.c * b.s - a.s * b.c
        if (abs(det) < 1e-6) return null
        return ((a.rho * b.s - a.s * b.rho) / det) to ((a.c * b.rho - a.rho * b.c) / det)
    }

    // ---------------------------------------------------------------- note d'un candidat

    /** Part des côtés qui suivent un vrai bord (0..1), le côté le plus faible comptant beaucoup. */
    private fun score(e: Edges, q: FloatArray, w: Int, h: Int): Float {
        val sides = FloatArray(4)
        for (i in 0 until 4) {
            val j = (i + 1) % 4
            sides[i] = sideSupport(e, q[2 * i] * w - 0.5f, q[2 * i + 1] * h - 0.5f, q[2 * j] * w - 0.5f, q[2 * j + 1] * h - 0.5f, w, h)
        }
        return 0.6f * sides.min() + 0.4f * sides.average().toFloat()
    }

    private fun sideSupport(e: Edges, x0: Float, y0: Float, x1: Float, y1: Float, w: Int, h: Int): Float {
        val len = hypot(x1 - x0, y1 - y0)
        if (len < 8f) return 0f
        // Côté collé au bord de la photo (feuille coupée par le cadre) : ni preuve ni contre-preuve
        val m = 2.5f
        if ((x0 < m && x1 < m) || (x0 > w - 1 - m && x1 > w - 1 - m) || (y0 < m && y1 < m) || (y0 > h - 1 - m && y1 > h - 1 - m)) {
            return 0.55f
        }
        val nx = -(y1 - y0) / len
        val ny = (x1 - x0) / len
        val n = max(16, (len / 1.5f).toInt())
        var ok = 0
        var total = 0
        var contrast = 0f
        var contrastN = 0
        val off = max(3f, min(w, h) / 60f) // distance de part et d'autre du bord
        for (k in 0 until n) {
            val t = 0.06f + 0.88f * k / (n - 1)
            val px = x0 + t * (x1 - x0)
            val py = y0 + t * (y1 - y0)
            if (px < 1 || py < 1 || px > w - 2 || py > h - 2) continue
            total++
            // Vrai bord de feuille = « marche » : papier d'un côté, fond de l'autre.
            // Une ligne dessinée (cahier, marge) a le même papier des deux côtés.
            val d = stepContrast(e, px, py, nx, ny, off, w, h)
            if (d >= 0f) {
                contrast += d
                contrastN++
            }
            for (d in -2..2) {
                val sx = (px + nx * d).roundToInt()
                val sy = (py + ny * d).roundToInt()
                if (sx < 1 || sy < 1 || sx > w - 2 || sy > h - 2) continue
                val i = sy * w + sx
                val mg = e.mag[i]
                if (mg < e.threshold) continue
                val gl = hypot(e.gx[i], e.gy[i])
                if (gl > 0f && abs(e.gx[i] * nx + e.gy[i] * ny) / gl > 0.8f) {
                    ok++
                    break
                }
            }
        }
        if (total < n / 3) return 0f
        val support = ok.toFloat() / total
        val step = if (contrastN > 0) contrast / contrastN else 0f
        return if (step < STEP_MIN) support * 0.3f else support
    }

    /**
     * Différence (luminosité + couleur) entre les deux côtés d'un point, à [off] pixels
     * dans la direction (dx, dy). -1 si hors de l'image.
     */
    private fun stepContrast(e: Edges, px: Float, py: Float, dx: Float, dy: Float, off: Float, w: Int, h: Int): Float {
        val ax = (px + dx * off).roundToInt()
        val ay = (py + dy * off).roundToInt()
        val bx = (px - dx * off).roundToInt()
        val by = (py - dy * off).roundToInt()
        if (ax !in 0 until w || bx !in 0 until w || ay !in 0 until h || by !in 0 until h) return -1f
        var d = 0f
        for ((ch, weight) in e.channels) d += abs(ch[ay * w + ax] - ch[by * w + bx]) * weight
        return d
    }

    private fun isConvex(q: FloatArray): Boolean {
        var sign = 0
        for (i in 0 until 4) {
            val ax = q[2 * ((i + 1) % 4)] - q[2 * i]
            val ay = q[2 * ((i + 1) % 4) + 1] - q[2 * i + 1]
            val bx = q[2 * ((i + 2) % 4)] - q[2 * ((i + 1) % 4)]
            val by = q[2 * ((i + 2) % 4) + 1] - q[2 * ((i + 1) % 4) + 1]
            val z = ax * by - ay * bx
            val s = if (z > 0) 1 else if (z < 0) -1 else 0
            if (s == 0) return false
            if (sign == 0) sign = s else if (s != sign) return false
        }
        return true
    }

    // ---------------------------------------------------------------- zone claire

    /** Ancienne méthode : la plus grande zone plus claire que le fond (feuille sur fond sombre). */
    private fun regionCandidate(luminance: IntArray, width: Int, height: Int): FloatArray? {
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
        if (meanBright - meanDark < 25) return null // pas assez de contraste feuille / fond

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
