package fr.scanmobile.data

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Brouillon en cours : les pages sont des fichiers JPEG sur le disque (pas en mémoire),
 * donc 40 pages ne posent pas de problème et rien n'est perdu si l'appli est fermée.
 */
class SessionStore(private val context: Context) {
    private val root = File(context.filesDir, "session").apply { mkdirs() }
    val pagesDir = File(root, "pages").apply { mkdirs() }
    private val indexFile = File(root, "session.json")

    fun fileOf(page: Page) = File(pagesDir, page.fileName)

    fun newPageFile(): File = File(pagesDir, "${UUID.randomUUID()}.jpg")

    fun load(): List<Page> = runCatching {
        if (!indexFile.exists()) return emptyList()
        val arr = JSONObject(indexFile.readText()).getJSONArray("pages")
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Page(o.getString("id"), o.getString("file"))
        }.filter { fileOf(it).exists() }
    }.getOrDefault(emptyList())

    fun save(pages: List<Page>) {
        val arr = JSONArray()
        pages.forEach { arr.put(JSONObject().put("id", it.id).put("file", it.fileName)) }
        val tmp = File(root, "session.json.tmp")
        tmp.writeText(JSONObject().put("pages", arr).toString())
        tmp.renameTo(indexFile)
    }

    /** Copie une image renvoyée par le scanner dans le brouillon. */
    fun import(uri: Uri): Page {
        val target = newPageFile()
        context.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "Image du scan illisible" }
            target.outputStream().use { input.copyTo(it) }
        }
        return Page(UUID.randomUUID().toString(), target.name)
    }

    /** Supprime les fichiers qui ne sont plus utilisés par aucune page. */
    fun deleteOrphans(pages: List<Page>) {
        val used = pages.map { it.fileName }.toSet()
        pagesDir.listFiles()?.forEach { if (it.name !in used) it.delete() }
    }

    fun clear() {
        pagesDir.listFiles()?.forEach { it.delete() }
        indexFile.delete()
    }
}
