package fr.scanmobile.pdf

import java.io.BufferedOutputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Type d'image intégrée dans le PDF. */
enum class ImageKind(val code: Int) {
    /** JPEG couleur ou gris, copié tel quel dans le PDF (aucune ré-encodage). */
    JPEG(0),

    /** Noir et blanc 1 bit par pixel compressé en Deflate (très léger pour l'écriture manuscrite). */
    BITONAL(1);

    companion object {
        fun fromCode(code: Int) = entries.first { it.code == code }
    }
}

/**
 * Une page du PDF = une image pleine page.
 * [writeData] écrit exactement [dataLength] octets : le JPEG brut, ou les bits compressés.
 */
class PdfPageImage(
    val kind: ImageKind,
    val pixelWidth: Int,
    val pixelHeight: Int,
    val dataLength: Long,
    val writeData: (OutputStream) -> Unit,
)

/**
 * Générateur de PDF minimal, écrit à la main pour garder le contrôle sur la taille :
 * le PdfDocument d'Android ré-encode les images sans perte et produit des fichiers énormes.
 * Ici les JPEG sont copiés tels quels, donc PDF ≈ somme des images.
 */
object PdfWriter {
    private const val A4_WIDTH_PT = 595.28
    private const val A4_HEIGHT_PT = 841.89

    fun write(out: OutputStream, pages: List<PdfPageImage>, title: String, date: Date = Date()) {
        require(pages.isNotEmpty()) { "Aucune page" }
        val w = CountingStream(BufferedOutputStream(out, 64 * 1024))

        // Numérotation des objets : 1 catalogue, 2 arbre des pages,
        // puis 3 objets par page (page, contenu, image), puis les infos.
        val pageObj = { i: Int -> 3 + 3 * i }
        val contentObj = { i: Int -> 4 + 3 * i }
        val imageObj = { i: Int -> 5 + 3 * i }
        val infoObj = 3 + 3 * pages.size
        val offsets = LongArray(infoObj + 1)

        fun begin(n: Int) {
            offsets[n] = w.count
            w.ascii("$n 0 obj\n")
        }

        w.ascii("%PDF-1.4\n")
        w.write(byteArrayOf('%'.code.toByte(), 0xE2.toByte(), 0xE3.toByte(), 0xCF.toByte(), 0xD3.toByte(), '\n'.code.toByte()))

        begin(1)
        w.ascii("<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")

        begin(2)
        val kids = pages.indices.joinToString(" ") { "${pageObj(it)} 0 R" }
        w.ascii("<< /Type /Pages /Kids [$kids] /Count ${pages.size} >>\nendobj\n")

        pages.forEachIndexed { i, p ->
            val landscape = p.pixelWidth > p.pixelHeight
            val widthPt = if (landscape) A4_HEIGHT_PT else A4_WIDTH_PT
            val heightPt = widthPt * p.pixelHeight / p.pixelWidth
            val wStr = num(widthPt)
            val hStr = num(heightPt)

            begin(pageObj(i))
            w.ascii(
                "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $wStr $hStr] " +
                    "/Resources << /XObject << /Im0 ${imageObj(i)} 0 R >> >> " +
                    "/Contents ${contentObj(i)} 0 R >>\nendobj\n",
            )

            val content = "q $wStr 0 0 $hStr 0 0 cm /Im0 Do Q\n"
            begin(contentObj(i))
            w.ascii("<< /Length ${content.length} >>\nstream\n$content\nendstream\nendobj\n")

            begin(imageObj(i))
            val dict = when (p.kind) {
                ImageKind.JPEG -> "/ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode"
                ImageKind.BITONAL -> "/ColorSpace /DeviceGray /BitsPerComponent 1 /Filter /FlateDecode"
            }
            w.ascii(
                "<< /Type /XObject /Subtype /Image /Width ${p.pixelWidth} /Height ${p.pixelHeight} " +
                    "$dict /Length ${p.dataLength} >>\nstream\n",
            )
            val before = w.count
            p.writeData(w)
            val written = w.count - before
            check(written == p.dataLength) { "Page ${i + 1} : $written octets écrits au lieu de ${p.dataLength}" }
            w.ascii("\nendstream\nendobj\n")
        }

        begin(infoObj)
        val pdfDate = SimpleDateFormat("yyyyMMddHHmmss", Locale.US).format(date)
        w.ascii("<< /Title ${utf16Hex(title)} /Producer (ScanMobile) /CreationDate (D:$pdfDate) >>\nendobj\n")

        val xrefOffset = w.count
        w.ascii("xref\n0 ${infoObj + 1}\n")
        w.ascii("0000000000 65535 f \n")
        for (n in 1..infoObj) {
            w.ascii(String.format(Locale.US, "%010d 00000 n \n", offsets[n]))
        }
        w.ascii("trailer\n<< /Size ${infoObj + 1} /Root 1 0 R /Info $infoObj 0 R >>\nstartxref\n$xrefOffset\n%%EOF\n")
        w.flush()
    }

    private fun num(v: Double) = String.format(Locale.US, "%.2f", v)

    /** Chaîne PDF en UTF-16 (gère les accents du titre). */
    private fun utf16Hex(s: String): String {
        val sb = StringBuilder("<FEFF")
        for (b in s.toByteArray(Charsets.UTF_16BE)) sb.append(String.format(Locale.US, "%02X", b.toInt() and 0xFF))
        return sb.append('>').toString()
    }

    private class CountingStream(private val out: OutputStream) : OutputStream() {
        var count = 0L
            private set

        override fun write(b: Int) {
            out.write(b); count++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            out.write(b, off, len); count += len
        }

        override fun flush() = out.flush()
        override fun close() = out.close()

        fun ascii(s: String) = write(s.toByteArray(Charsets.ISO_8859_1))
    }
}
