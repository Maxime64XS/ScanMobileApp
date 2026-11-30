package fr.scanmobile.data

/** Réglage de compression du PDF. */
enum class QualityMode(
    val label: String,
    val description: String,
    val longSide: Int,
    val jpegQuality: Int,
) {
    COULEUR("Couleur", "Stylos de couleur gardés, papier blanchi", 1800, 65),
    GRIS("Gris", "Bon compromis, papier bien blanc", 1800, 60),
    NOIR_BLANC("Noir & blanc", "Le plus léger, idéal à l'encre", 2400, 0),
}

/** Une page du brouillon en cours. [fileName] change à chaque modification (rotation, recadrage). */
data class Page(val id: String, val fileName: String)

data class SmbSettings(
    val host: String = "",
    val share: String = "",
    val folder: String = "",
    val user: String = "",
    val password: String = "",
    val domain: String = "",
) {
    val isComplete: Boolean
        get() = host.isNotBlank() && share.isNotBlank() && user.isNotBlank()
}

enum class SendStatus { PENDING, SENT, FAILED, SHARED }

data class OutboxItem(
    val id: String,
    val name: String,
    val folder: String,
    val pageCount: Int,
    val sizeBytes: Long,
    val createdAt: Long,
    val status: SendStatus,
    val error: String? = null,
    val remotePath: String? = null,
    val pdfFileName: String,
)
