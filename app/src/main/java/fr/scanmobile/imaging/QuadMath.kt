package fr.scanmobile.imaging

import kotlin.math.abs
import kotlin.math.max

/**
 * Calculs sur les 4 coins d'une feuille, en coordonnées normalisées 0..1
 * (haut-gauche, haut-droite, bas-droite, bas-gauche ; x puis y).
 */
object QuadMath {

    /**
     * Passe des coordonnées de l'image du capteur (souvent en paysage) à l'image affichée droite,
     * en la tournant de [degrees] dans le sens horaire, puis remet les coins dans l'ordre.
     */
    fun rotate(c: FloatArray, degrees: Int): FloatArray {
        val out = FloatArray(8)
        for (i in 0 until 4) {
            val x = c[2 * i]
            val y = c[2 * i + 1]
            val (nx, ny) = when (((degrees % 360) + 360) % 360) {
                90 -> (1 - y) to x
                180 -> (1 - x) to (1 - y)
                270 -> y to (1 - x)
                else -> x to y
            }
            out[2 * i] = nx
            out[2 * i + 1] = ny
        }
        return order(out)
    }

    /** Range 4 points dans l'ordre haut-gauche, haut-droite, bas-droite, bas-gauche. */
    fun order(c: FloatArray): FloatArray {
        val pts = (0 until 4).map { c[2 * it] to c[2 * it + 1] }
        val tl = pts.minBy { it.first + it.second }
        val br = pts.maxBy { it.first + it.second }
        val tr = pts.maxBy { it.first - it.second }
        val bl = pts.minBy { it.first - it.second }
        return floatArrayOf(tl.first, tl.second, tr.first, tr.second, br.first, br.second, bl.first, bl.second)
    }

    /** Plus grand déplacement d'un coin entre deux détections. */
    fun maxShift(a: FloatArray, b: FloatArray): Float {
        var m = 0f
        for (i in 0 until 4) m = max(m, max(abs(a[2 * i] - b[2 * i]), abs(a[2 * i + 1] - b[2 * i + 1])))
        return m
    }

    /** Lissage entre deux détections successives (le contour ne tremble pas). */
    fun smooth(previous: FloatArray?, next: FloatArray, keep: Float = 0.6f): FloatArray {
        if (previous == null || maxShift(previous, next) > 0.12f) return next
        return FloatArray(8) { previous[it] * keep + next[it] * (1 - keep) }
    }
}
