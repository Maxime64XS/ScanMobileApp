package fr.scanmobile.imaging

import android.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.File

/** Import d'une photo (galerie, autre appli) en page du brouillon, remise droite et recadrée. */
object ImageImport {
    fun toPage(bytes: ByteArray, target: File) {
        // Les photos de l'appareil photo sont souvent stockées couchées, avec une indication de rotation (EXIF)
        val rotation = runCatching {
            when (ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        }.getOrDefault(0)

        // Même traitement qu'une photo du scanner : remise droite + feuille détectée et recadrée
        // (une image déjà bien scannée, sans fond autour, est gardée telle quelle)
        CaptureProcessor.process(bytes, rotation, null, target)
    }
}
