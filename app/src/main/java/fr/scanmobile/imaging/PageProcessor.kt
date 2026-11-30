package fr.scanmobile.imaging

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import fr.scanmobile.data.QualityMode
import fr.scanmobile.pdf.ImageKind
import fr.scanmobile.pdf.PdfPageImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** Une page compressée prête à être mise dans le PDF (fichier en cache : en-tête + données). */
class ProcessedPage(val file: File, val kind: ImageKind, val width: Int, val height: Int) {
    val dataLength: Long get() = file.length() - HEADER_SIZE

    fun toPdfImage() = PdfPageImage(kind, width, height, dataLength) { out ->
        DataInputStream(file.inputStream().buffered()).use { input ->
            input.skipNBytesCompat(HEADER_SIZE)
            input.copyTo(out, 64 * 1024)
        }
    }

    companion object {
        const val HEADER_SIZE = 9 // type (1) + largeur (4) + hauteur (4)

        fun read(file: File): ProcessedPage = DataInputStream(file.inputStream()).use {
            val kind = ImageKind.fromCode(it.readByte().toInt())
            ProcessedPage(file, kind, it.readInt(), it.readInt())
        }

        private fun DataInputStream.skipNBytesCompat(n: Int) {
            val buf = ByteArray(n)
            readFully(buf)
        }
    }
}

/**
 * Compresse les pages en arrière-plan dès qu'elles sont scannées : quand on appuie
 * sur « Envoyer », le travail est déjà fait et le PDF s'assemble instantanément.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PageProcessor(private val cacheDir: File, private val scope: CoroutineScope) {
    private val dispatcher = Dispatchers.Default.limitedParallelism(3)
    private val jobs = ConcurrentHashMap<String, Deferred<ProcessedPage>>()

    init {
        cacheDir.mkdirs()
    }

    fun processAsync(source: File, mode: QualityMode): Deferred<ProcessedPage> {
        val key = "${source.nameWithoutExtension}-${mode.name}"
        jobs[key]?.let { return it }
        val job = scope.async(dispatcher, start = CoroutineStart.LAZY) {
            try {
                val cached = File(cacheDir, "$key.bin")
                if (cached.exists()) ProcessedPage.read(cached) else process(source, mode, cached)
            } catch (e: Throwable) {
                jobs.remove(key)
                throw e
            }
        }
        jobs.putIfAbsent(key, job)?.let { existing ->
            job.cancel()
            return existing
        }
        job.start()
        return job
    }

    /** Oublie les pages supprimées du brouillon. */
    fun forget(source: File) {
        val prefix = source.nameWithoutExtension + "-"
        jobs.keys.filter { it.startsWith(prefix) }.forEach { jobs.remove(it)?.cancel() }
        cacheDir.listFiles()?.forEach { if (it.name.startsWith(prefix)) it.delete() }
    }

    fun clear() {
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        cacheDir.listFiles()?.forEach { it.delete() }
    }

    private fun process(source: File, mode: QualityMode, target: File): ProcessedPage {
        val bitmap = BitmapUtils.decodeScaled(source, mode.longSide)
        val w = bitmap.width
        val h = bitmap.height
        val kind: ImageKind
        val data: ByteArray
        when (mode) {
            QualityMode.COULEUR -> {
                val px = IntArray(w * h)
                bitmap.getPixels(px, 0, w, 0, 0, w, h)
                val color = Bitmap.createBitmap(ImageOps.flattenColor(px, w, h), w, h, Bitmap.Config.ARGB_8888)
                kind = ImageKind.JPEG
                data = color.toJpeg(mode.jpegQuality)
                color.recycle()
            }
            QualityMode.GRIS -> {
                val lum = ImageOps.flattenBackground(bitmap.luminance(), w, h)
                val (black, white) = ImageOps.levels(lum)
                val gray = Bitmap.createBitmap(ImageOps.applyLevelsGray(lum, black, white), w, h, Bitmap.Config.ARGB_8888)
                kind = ImageKind.JPEG
                data = gray.toJpeg(mode.jpegQuality)
                gray.recycle()
            }
            QualityMode.NOIR_BLANC -> {
                val bits = ImageOps.bradleyBitonal(bitmap.luminance(), w, h)
                kind = ImageKind.BITONAL
                data = ImageOps.deflate(bits)
            }
        }
        bitmap.recycle()

        val tmp = File(target.path + ".tmp")
        DataOutputStream(tmp.outputStream().buffered()).use {
            it.writeByte(kind.code)
            it.writeInt(w)
            it.writeInt(h)
            it.write(data)
        }
        tmp.renameTo(target)
        return ProcessedPage(target, kind, w, h)
    }

    private fun Bitmap.luminance(): IntArray {
        val px = IntArray(width * height)
        getPixels(px, 0, width, 0, 0, width, height)
        return ImageOps.luminance(px)
    }

    private fun Bitmap.toJpeg(quality: Int): ByteArray {
        val bos = ByteArrayOutputStream(width * height / 6)
        compress(Bitmap.CompressFormat.JPEG, quality, bos)
        return bos.toByteArray()
    }
}

object BitmapUtils {
    /** Décode une image en la réduisant pour que son grand côté fasse au plus [maxLongSide]. */
    fun decodeScaled(file: File, maxLongSide: Int): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        val long = maxOf(bounds.outWidth, bounds.outHeight)
        require(long > 0) { "Image illisible : ${file.name}" }
        var sample = 1
        while (long / (sample * 2) >= maxLongSide) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = requireNotNull(BitmapFactory.decodeFile(file.path, opts)) { "Image illisible : ${file.name}" }
        val decodedLong = maxOf(decoded.width, decoded.height)
        if (decodedLong <= maxLongSide) return decoded
        val scale = maxLongSide.toFloat() / decodedLong
        val scaled = Bitmap.createScaledBitmap(
            decoded,
            (decoded.width * scale).toInt().coerceAtLeast(1),
            (decoded.height * scale).toInt().coerceAtLeast(1),
            true,
        )
        if (scaled !== decoded) decoded.recycle()
        return scaled
    }

    fun decodeFull(file: File): Bitmap = decodeScaled(file, 6000)

    fun saveJpeg(bitmap: Bitmap, target: File, quality: Int = 95) {
        target.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it) }
    }
}
