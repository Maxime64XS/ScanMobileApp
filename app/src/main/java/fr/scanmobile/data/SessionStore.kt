package fr.scanmobile.data

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Brouillon enregistré : pages + nom saisi + PDF de l'historique en cours de modification. */
data class Draft(val pages: List<Page>, val name: String, val editingId: String?)

/**
 * Brouillon en cours : les pages sont des fichiers JPEG sur le disque (pas en mémoire),
 * donc 40 pages ne posent pas de problème et rien n'est perdu si l'appli est fermée.
 */
class SessionStore(private val context: Context) {
    private val root = File(context.filesDir, "session").apply { mkdirs() }
    val pagesDir = File(root, "pages").apply { mkdirs() }
    private val indexFile = File(root, "session.json")

    fun fileOf(page: Page) = File(pagesDir, page.fileName)

    /** Image sans filtre de la page. */
    fun sourceOf(page: Page) = File(pagesDir, page.source)

    fun newPageFile(): File = File(pagesDir, "${UUID.randomUUID()}.jpg")

    fun newPage(file: File) = Page(UUID.randomUUID().toString(), file.name)

    fun load(): Draft = runCatching {
        if (!indexFile.exists()) return Draft(emptyList(), "", null)
        val o = JSONObject(indexFile.readText())
        val arr = o.getJSONArray("pages")
        val pages = (0 until arr.length()).map {
            val p = arr.getJSONObject(it)
            Page(
                id = p.getString("id"),
                fileName = p.getString("file"),
                sourceName = p.optString("source").takeIf { p.has("source") && !p.isNull("source") && it.isNotEmpty() },
                filter = runCatching { PageFilter.valueOf(p.optString("filter", "ORIGINAL")) }.getOrDefault(PageFilter.ORIGINAL),
            ).let { if (it.sourceName != null && !File(pagesDir, it.sourceName).exists()) it.copy(sourceName = null, filter = PageFilter.ORIGINAL) else it }
        }.filter { fileOf(it).exists() }
        Draft(
            pages = pages,
            name = o.optString("name", ""),
            editingId = o.optString("editing").takeIf { o.has("editing") && !o.isNull("editing") && it.isNotEmpty() },
        )
    }.getOrDefault(Draft(emptyList(), "", null))

    fun save(pages: List<Page>, name: String, editingId: String?) {
        val arr = JSONArray()
        pages.forEach {
            arr.put(
                JSONObject().put("id", it.id).put("file", it.fileName)
                    .put("source", it.sourceName ?: JSONObject.NULL).put("filter", it.filter.name),
            )
        }
        val o = JSONObject().put("pages", arr).put("name", name).put("editing", editingId ?: JSONObject.NULL)
        val tmp = File(root, "session.json.tmp")
        tmp.writeText(o.toString())
        tmp.renameTo(indexFile)
    }

    /** Copie une image renvoyée par le scanner dans le brouillon. */
    fun import(uri: Uri): Page {
        val target = newPageFile()
        context.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "Image du scan illisible" }
            target.outputStream().use { input.copyTo(it) }
        }
        return newPage(target)
    }

    /** Supprime les fichiers qui ne sont plus utilisés par aucune page. */
    fun deleteOrphans(pages: List<Page>) {
        val used = pages.flatMap { listOfNotNull(it.fileName, it.sourceName) }.toSet()
        pagesDir.listFiles()?.forEach { if (it.name !in used) it.delete() }
    }

    fun clear() {
        pagesDir.listFiles()?.forEach { it.delete() }
        indexFile.delete()
    }
}
