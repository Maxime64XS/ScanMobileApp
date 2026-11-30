package fr.scanmobile.data

/** Réglage de compression du PDF. */
enum class QualityMode(
    val label: String,
    val description: String,
    val longSide: Int,
    val jpegQuality: Int,
) {
    COULEUR("Couleur", "Stylos de couleur gardés, papier blanchi", 1800, 65),
    GRIS("Gris", "Plus léger, papier bien blanc", 1800, 60),
    NOIR_BLANC("Noir & blanc", "Le plus léger, idéal à l'encre", 2400, 0),
}

/** Une page du brouillon en cours. [fileName] change à chaque modification (rotation, recadrage). */
data class Page(val id: String, val fileName: String)

/** PENDING = PDF créé mais pas (encore) envoyé ; SENT = confié à une appli de partage. */
enum class SendStatus { PENDING, SENT, FAILED, SHARED }

data class OutboxItem(
    val id: String,
    val name: String,
    val pageCount: Int,
    val sizeBytes: Long,
    val createdAt: Long,
    val status: SendStatus,
    /** Appli qui a reçu le PDF (ex. « Lien avec Windows »). */
    val sharedWith: String? = null,
    val pdfFileName: String,
    /** Miniature de la 1re page (non stockée dans meta.json, calculée à la lecture). */
    val thumbPath: String? = null,
) {
    val wasSent get() = status == SendStatus.SENT || status == SendStatus.SHARED
}
