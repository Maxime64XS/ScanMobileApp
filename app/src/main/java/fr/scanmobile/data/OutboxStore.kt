package fr.scanmobile.data

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Historique des PDF générés. Chaque PDF reste sur le téléphone : si le PC est
 * éteint, on peut le renvoyer plus tard sans rescanner.
 */
class OutboxStore(context: Context) {
    private val root = File(context.filesDir, "outbox").apply { mkdirs() }

    private fun dir(id: String) = File(root, id)
    fun pdfFile(item: OutboxItem) = File(dir(item.id), item.pdfFileName)

    fun create(name: String, folder: String, pageCount: Int): OutboxItem {
        val id = "${System.currentTimeMillis()}-${UUID.randomUUID().toString().take(8)}"
        dir(id).mkdirs()
        return OutboxItem(
            id = id,
            name = name,
            folder = folder,
            pageCount = pageCount,
            sizeBytes = 0,
            createdAt = System.currentTimeMillis(),
            status = SendStatus.PENDING,
            pdfFileName = "$name.pdf",
        )
    }

    fun save(item: OutboxItem) {
        val o = JSONObject()
            .put("id", item.id)
            .put("name", item.name)
            .put("folder", item.folder)
            .put("pageCount", item.pageCount)
            .put("sizeBytes", item.sizeBytes)
            .put("createdAt", item.createdAt)
            .put("status", item.status.name)
            .put("error", item.error)
            .put("remotePath", item.remotePath)
            .put("pdfFileName", item.pdfFileName)
        File(dir(item.id), "meta.json").writeText(o.toString())
    }

    /** Renomme le PDF (si l'utilisateur corrige le nom avant de renvoyer). */
    fun rename(item: OutboxItem, newName: String, newFolder: String): OutboxItem {
        if (newName == item.name && newFolder == item.folder) return item
        val newFile = File(dir(item.id), "$newName.pdf")
        pdfFile(item).renameTo(newFile)
        return item.copy(name = newName, folder = newFolder, pdfFileName = newFile.name).also { save(it) }
    }

    fun list(): List<OutboxItem> = (root.listFiles() ?: emptyArray())
        .mapNotNull { d -> runCatching { read(File(d, "meta.json")) }.getOrNull() }
        .filter { pdfFile(it).exists() }
        .sortedByDescending { it.createdAt }

    private fun read(f: File): OutboxItem {
        val o = JSONObject(f.readText())
        return OutboxItem(
            id = o.getString("id"),
            name = o.getString("name"),
            folder = o.optString("folder", ""),
            pageCount = o.optInt("pageCount"),
            sizeBytes = o.optLong("sizeBytes"),
            createdAt = o.optLong("createdAt"),
            status = SendStatus.valueOf(o.optString("status", "PENDING")),
            error = o.optString("error").takeIf { o.has("error") && !o.isNull("error") },
            remotePath = o.optString("remotePath").takeIf { o.has("remotePath") && !o.isNull("remotePath") },
            pdfFileName = o.getString("pdfFileName"),
        )
    }

    fun delete(item: OutboxItem) {
        dir(item.id).deleteRecursively()
    }

    /** Garde les 30 derniers PDF envoyés ; ceux en échec sont toujours gardés. */
    fun prune(keepSent: Int = 30) {
        list().filter { it.status == SendStatus.SENT || it.status == SendStatus.SHARED }
            .drop(keepSent)
            .forEach { delete(it) }
        // Dossiers incomplets (création interrompue)
        root.listFiles()?.forEach { d ->
            if (!File(d, "meta.json").exists() && System.currentTimeMillis() - d.lastModified() > 3_600_000) {
                d.deleteRecursively()
            }
        }
    }
}
