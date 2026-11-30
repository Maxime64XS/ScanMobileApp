package fr.scanmobile.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Historique des PDF créés. Pour chaque PDF on garde :
 * - le PDF lui-même (à renvoyer sans rescanner),
 * - une miniature de la 1re page (aperçu dans la liste),
 * - les pages d'origine en pleine qualité (pour pouvoir le modifier plus tard).
 */
class OutboxStore(context: Context) {
    private val root = File(context.filesDir, "outbox").apply { mkdirs() }

    private fun dir(id: String) = File(root, id)
    fun pdfFile(item: OutboxItem) = File(dir(item.id), item.pdfFileName)
    fun thumbFile(item: OutboxItem) = File(dir(item.id), "thumb.jpg")
    private fun pagesDir(id: String) = File(dir(id), "pages")
    private fun orderFile(id: String) = File(pagesDir(id), "order.json")

    fun create(name: String, pageCount: Int): OutboxItem {
        val id = "${System.currentTimeMillis()}-${UUID.randomUUID().toString().take(8)}"
        dir(id).mkdirs()
        return OutboxItem(
            id = id,
            name = name,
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
            .put("pageCount", item.pageCount)
            .put("sizeBytes", item.sizeBytes)
            .put("createdAt", item.createdAt)
            .put("status", item.status.name)
            .put("sharedWith", item.sharedWith ?: JSONObject.NULL)
            .put("pdfFileName", item.pdfFileName)
        File(dir(item.id), "meta.json").writeText(o.toString())
    }

    /** Déplace les pages d'origine du brouillon dans l'historique (sans copie). */
    fun storePages(item: OutboxItem, files: List<File>) {
        val d = pagesDir(item.id).apply { mkdirs() }
        val names = JSONArray()
        files.forEachIndexed { i, f ->
            val target = File(d, "%03d.jpg".format(i + 1))
            if (!f.renameTo(target)) f.copyTo(target, overwrite = true)
            names.put(target.name)
        }
        orderFile(item.id).writeText(names.toString())
    }

    /** Pages d'origine du PDF dans l'ordre, ou null si elles n'ont pas été gardées. */
    fun pageFiles(item: OutboxItem): List<File>? = runCatching {
        val arr = JSONArray(orderFile(item.id).readText())
        val files = (0 until arr.length()).map { File(pagesDir(item.id), arr.getString(it)) }
        files.takeIf { it.isNotEmpty() && it.all(File::exists) }
    }.getOrNull()

    fun find(id: String): OutboxItem? = runCatching { read(File(dir(id), "meta.json")) }.getOrNull()

    fun list(): List<OutboxItem> = (root.listFiles() ?: emptyArray())
        .mapNotNull { d -> runCatching { read(File(d, "meta.json")) }.getOrNull() }
        .filter { pdfFile(it).exists() }
        .sortedByDescending { it.createdAt }

    private fun read(f: File): OutboxItem {
        val o = JSONObject(f.readText())
        val item = OutboxItem(
            id = o.getString("id"),
            name = o.getString("name"),
            pageCount = o.optInt("pageCount"),
            sizeBytes = o.optLong("sizeBytes"),
            createdAt = o.optLong("createdAt"),
            status = runCatching { SendStatus.valueOf(o.optString("status", "PENDING")) }.getOrDefault(SendStatus.PENDING),
            sharedWith = o.optString("sharedWith").takeIf { o.has("sharedWith") && !o.isNull("sharedWith") },
            pdfFileName = o.getString("pdfFileName"),
        )
        val thumb = thumbFile(item)
        return if (thumb.exists()) item.copy(thumbPath = thumb.path) else item
    }

    /** Note l'appli qui a reçu le PDF. */
    fun markSent(id: String, appLabel: String) {
        val item = find(id) ?: return
        save(item.copy(status = SendStatus.SENT, sharedWith = appLabel))
    }

    fun delete(item: OutboxItem) {
        dir(item.id).deleteRecursively()
    }

    /**
     * Garde les 40 derniers PDF ; les pages d'origine (plus lourdes) seulement pour les 15 derniers.
     * Les plus anciens restent modifiables : leurs pages sont alors reconstruites depuis le PDF.
     */
    fun prune(keep: Int = 40, keepPages: Int = 15) {
        val all = list()
        all.drop(keep).forEach { delete(it) }
        all.take(keep).drop(keepPages).forEach { pagesDir(it.id).deleteRecursively() }
        root.listFiles()?.forEach { d ->
            if (!File(d, "meta.json").exists() && System.currentTimeMillis() - d.lastModified() > 3_600_000) {
                d.deleteRecursively()
            }
        }
    }
}
