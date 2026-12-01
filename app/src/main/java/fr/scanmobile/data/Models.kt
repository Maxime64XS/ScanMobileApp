package fr.scanmobile.data

/** Réglage de compression du PDF. */
enum class QualityMode(
    val label: String,
    val description: String,
    val longSide: Int,
    val jpegQuality: Int,
) {
    COULEUR("Couleur", "Pages telles qu'affichées", 1800, 65),
    GRIS("Gris", "Plus léger, papier blanchi", 1800, 60),
    NOIR_BLANC("Noir & blanc", "Le plus léger, idéal à l'encre", 2400, 0),
}

/** Rendu d'une page (comme les filtres d'un scanner). */
enum class PageFilter(val label: String) {
    ORIGINAL("Original"),
    AMELIORE("Amélioré"),
    GRIS("Gris"),
    NOIR_BLANC("Noir & blanc"),
}

/**
 * Une page du brouillon en cours.
 * [fileName] = image affichée et envoyée (avec le filtre) ; [sourceName] = la même sans filtre
 * (null si le filtre est « Original » : les deux sont alors le même fichier).
 * Les noms changent à chaque modification (rotation, recadrage, filtre).
 */
data class Page(
    val id: String,
    val fileName: String,
    val sourceName: String? = null,
    val filter: PageFilter = PageFilter.ORIGINAL,
) {
    val source: String get() = sourceName ?: fileName
}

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
