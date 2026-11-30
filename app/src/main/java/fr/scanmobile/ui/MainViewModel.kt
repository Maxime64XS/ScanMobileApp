package fr.scanmobile.ui

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.scanmobile.data.OutboxItem
import fr.scanmobile.data.OutboxStore
import fr.scanmobile.data.Page
import fr.scanmobile.data.QualityMode
import fr.scanmobile.data.SendStatus
import fr.scanmobile.data.SessionStore
import fr.scanmobile.data.SettingsStore
import fr.scanmobile.data.SmbSettings
import fr.scanmobile.imaging.PageEdits
import fr.scanmobile.imaging.PageProcessor
import fr.scanmobile.imaging.ProcessedPage
import fr.scanmobile.net.SendException
import fr.scanmobile.net.SmbUploader
import fr.scanmobile.pdf.PdfWriter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

sealed interface Screen {
    data object Home : Screen
    data object Editor : Screen
    data class PageView(val index: Int) : Screen
    data class Crop(val pageId: String) : Screen
    data object Export : Screen
    data object Settings : Screen
}

sealed interface UiEvent {
    data class LaunchScanner(val pageLimit: Int?) : UiEvent
    data class SharePdf(val file: File, val title: String) : UiEvent
}

sealed interface SendState {
    data object Idle : SendState
    data class Preparing(val done: Int, val total: Int) : SendState
    data class Uploading(val sent: Long, val total: Long) : SendState
    data class Failed(val message: String, val itemId: String) : SendState
}

/** Taille estimée du PDF pour le mode choisi (calculée en arrière-plan). */
data class Estimate(val mode: QualityMode, val done: Int, val total: Int, val bytes: Long) {
    val complete get() = done >= total
}

data class UiMessage(val text: String, val actionLabel: String? = null, val action: (() -> Unit)? = null)

private sealed interface ScanTarget {
    data object Append : ScanTarget
    data class Replace(val pageId: String) : ScanTarget
    data class InsertAfter(val pageId: String) : ScanTarget
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val session = SessionStore(app)
    private val settingsStore = SettingsStore(app)
    private val outbox = OutboxStore(app)
    private val uploader = SmbUploader()
    private val processor = PageProcessor(File(app.cacheDir, "processed"), viewModelScope)

    var screen by mutableStateOf<Screen>(Screen.Home)
        private set
    var pages by mutableStateOf(session.load())
        private set
    var smb by mutableStateOf(settingsStore.loadSmb())
        private set
    var mode by mutableStateOf(settingsStore.qualityMode)
        private set
    var history by mutableStateOf(emptyList<OutboxItem>())
        private set
    var busy by mutableStateOf<String?>(null)
        private set
    var sendState by mutableStateOf<SendState>(SendState.Idle)
        private set
    var estimate by mutableStateOf(Estimate(mode, 0, 0, 0))
        private set
    var remoteFolders by mutableStateOf(emptyList<String>())
        private set
    var recentFolders by mutableStateOf(settingsStore.recentFolders)
        private set
    var settingsTestResult by mutableStateOf<Pair<Boolean, String>?>(null)
        private set

    // Champs du formulaire d'envoi (gardés si on revient à l'éditeur)
    var exportName by mutableStateOf("")
    var exportFolder by mutableStateOf("")

    private val messageChannel = Channel<UiMessage>(Channel.BUFFERED)
    val messages = messageChannel.receiveAsFlow()
    private val eventChannel = Channel<UiEvent>(Channel.BUFFERED)
    val events = eventChannel.receiveAsFlow()

    private var scanTarget: ScanTarget = ScanTarget.Append
    private var lastDeleted: Pair<Int, Page>? = null
    private var warmJob: Job? = null
    private var sendJob: Job? = null
    private var settingsReturn: Screen = Screen.Home

    init {
        session.deleteOrphans(pages)
        viewModelScope.launch(Dispatchers.IO) { outbox.prune() }
        refreshHistory()
        warmUp()
    }

    fun notify(text: String) {
        messageChannel.trySend(UiMessage(text))
    }

    // ---------- Navigation ----------

    fun goTo(target: Screen) {
        if (target == Screen.Settings) {
            settingsReturn = screen
            settingsTestResult = null
        }
        if (target == Screen.Export) openExport()
        screen = target
    }

    /** Retour arrière. Renvoie false si on est déjà à l'accueil (l'appli se ferme). */
    fun back(): Boolean {
        val current = screen
        screen = when (current) {
            Screen.Home -> return false
            Screen.Editor -> Screen.Home
            is Screen.PageView -> Screen.Editor
            is Screen.Crop -> Screen.PageView(pages.indexOfFirst { it.id == current.pageId }.coerceAtLeast(0))
            Screen.Export -> {
                if (sendState is SendState.Preparing || sendState is SendState.Uploading) return true
                sendState = SendState.Idle
                Screen.Editor
            }
            Screen.Settings -> settingsReturn
        }
        return true
    }

    // ---------- Scan ----------

    fun scanNew() {
        scanTarget = ScanTarget.Append
        eventChannel.trySend(UiEvent.LaunchScanner(null))
    }

    fun replacePage(pageId: String) {
        scanTarget = ScanTarget.Replace(pageId)
        eventChannel.trySend(UiEvent.LaunchScanner(1))
    }

    /** Scanne des pages oubliées et les place juste après [pageId]. */
    fun insertAfter(pageId: String) {
        scanTarget = ScanTarget.InsertAfter(pageId)
        eventChannel.trySend(UiEvent.LaunchScanner(null))
    }

    fun onScanResult(uris: List<Uri>) {
        val target = scanTarget
        scanTarget = ScanTarget.Append
        if (uris.isEmpty()) return
        viewModelScope.launch {
            busy = "Import des pages…"
            try {
                val imported = withContext(Dispatchers.IO) { uris.map { session.import(it) } }
                when (target) {
                    ScanTarget.Append -> {
                        updatePages(pages + imported)
                        if (screen == Screen.Home) screen = Screen.Editor
                    }
                    is ScanTarget.Replace -> {
                        val idx = pages.indexOfFirst { it.id == target.pageId }
                        if (idx < 0) {
                            updatePages(pages + imported)
                        } else {
                            val old = pages[idx]
                            updatePages(pages.take(idx) + imported + pages.drop(idx + 1))
                            dropFile(old)
                            notify("Page ${idx + 1} remplacée")
                        }
                    }
                    is ScanTarget.InsertAfter -> {
                        val idx = pages.indexOfFirst { it.id == target.pageId }
                        if (idx < 0) {
                            updatePages(pages + imported)
                        } else {
                            updatePages(pages.take(idx + 1) + imported + pages.drop(idx + 1))
                            val n = imported.size
                            notify(
                                if (n == 1) "1 page insérée après la page ${idx + 1}"
                                else "$n pages insérées après la page ${idx + 1}",
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                notify("Import impossible : ${e.message}")
            } finally {
                busy = null
            }
        }
    }

    fun onScanCancelled() {
        scanTarget = ScanTarget.Append
    }

    // ---------- Édition des pages ----------

    private fun updatePages(newPages: List<Page>, recompute: Boolean = true) {
        pages = newPages
        session.save(newPages)
        if (recompute) warmUp()
    }

    private fun dropFile(page: Page) {
        val f = session.fileOf(page)
        processor.forget(f)
        f.delete()
    }

    fun movePage(from: Int, to: Int) {
        if (from !in pages.indices || to !in pages.indices || from == to) return
        val list = pages.toMutableList()
        list.add(to, list.removeAt(from))
        updatePages(list, recompute = false)
    }

    fun deletePage(pageId: String) {
        val idx = pages.indexOfFirst { it.id == pageId }
        if (idx < 0) return
        lastDeleted?.let { dropFile(it.second) }
        val page = pages[idx]
        lastDeleted = idx to page
        updatePages(pages.filterNot { it.id == pageId })
        if (pages.isEmpty() && screen is Screen.PageView) screen = Screen.Editor
        messageChannel.trySend(UiMessage("Page ${idx + 1} supprimée", "Annuler") { undoDelete() })
    }

    private fun undoDelete() {
        val (idx, page) = lastDeleted ?: return
        lastDeleted = null
        if (!session.fileOf(page).exists()) return
        val list = pages.toMutableList()
        list.add(idx.coerceAtMost(list.size), page)
        updatePages(list)
    }

    fun rotatePage(pageId: String, degrees: Int) = editPage(pageId, "Rotation…") { src, dst ->
        PageEdits.rotate(src, dst, degrees)
    }

    fun cropPage(pageId: String, corners: FloatArray) {
        editPage(pageId, "Recadrage…") { src, dst -> PageEdits.cropQuad(src, dst, corners) }
        screen = Screen.PageView(pages.indexOfFirst { it.id == pageId }.coerceAtLeast(0))
    }

    private fun editPage(pageId: String, label: String, op: (File, File) -> Unit) {
        val page = pages.firstOrNull { it.id == pageId } ?: return
        viewModelScope.launch {
            busy = label
            try {
                val target = session.newPageFile()
                withContext(Dispatchers.Default) { op(session.fileOf(page), target) }
                val idx = pages.indexOfFirst { it.id == pageId }
                if (idx >= 0) {
                    updatePages(pages.toMutableList().also { it[idx] = page.copy(fileName = target.name) })
                    dropFile(page)
                } else {
                    target.delete()
                }
            } catch (e: Exception) {
                notify("Modification impossible : ${e.message}")
            } finally {
                busy = null
            }
        }
    }

    /** Action de l'utilisateur : jette le brouillon (et annule un envoi en cours). */
    fun discardDraft() {
        sendJob?.cancel()
        clearDraft()
    }

    private fun clearDraft() {
        warmJob?.cancel()
        processor.clear()
        session.clear()
        lastDeleted = null
        pages = emptyList()
        exportName = ""
        exportFolder = ""
        sendState = SendState.Idle
        estimate = Estimate(mode, 0, 0, 0)
    }

    fun pageFile(page: Page): File = session.fileOf(page)

    // ---------- Compression en arrière-plan ----------

    private suspend fun <T> awaitOrNull(d: Deferred<T>): T? = try {
        d.await()
    } catch (e: CancellationException) {
        currentCoroutineContext().ensureActive()
        null
    } catch (e: Exception) {
        null
    }

    /** Prépare (compresse) toutes les pages dès maintenant pour un envoi instantané. */
    private fun warmUp() {
        warmJob?.cancel()
        val snapshot = pages
        val m = mode
        estimate = Estimate(m, 0, snapshot.size, 0)
        if (snapshot.isEmpty()) return
        warmJob = viewModelScope.launch {
            var done = 0
            var bytes = 0L
            snapshot.map { processor.processAsync(session.fileOf(it), m) }.forEach { d ->
                bytes += awaitOrNull(d)?.dataLength ?: 0
                done++
                estimate = Estimate(m, done, snapshot.size, bytes)
            }
        }
    }

    // ---------- Envoi ----------

    private fun openExport() {
        sendState = SendState.Idle
        recentFolders = settingsStore.recentFolders
        if (!smb.isComplete) return
        viewModelScope.launch {
            remoteFolders = withContext(Dispatchers.IO) {
                runCatching { uploader.listFolders(smb) }.getOrDefault(remoteFolders)
            }
        }
    }

    fun selectMode(m: QualityMode) {
        if (m == mode) return
        mode = m
        settingsStore.qualityMode = m
        warmUp()
    }

    fun send(shareInstead: Boolean = false) {
        if (sendState is SendState.Preparing || sendState is SendState.Uploading) return
        val name = cleanName(exportName)
        if (name.isEmpty()) {
            notify("Donne un nom au PDF")
            return
        }
        val folder = cleanFolder(exportFolder)
        if (!shareInstead && !smb.isComplete) {
            notify("Configure d'abord ton PC dans les réglages")
            return
        }
        val snapshot = pages
        if (snapshot.isEmpty()) return
        val m = mode
        sendJob = viewModelScope.launch {
            try {
                sendState = SendState.Preparing(0, snapshot.size)
                val processed = ArrayList<ProcessedPage>(snapshot.size)
                snapshot.map { processor.processAsync(session.fileOf(it), m) }.forEachIndexed { i, d ->
                    processed += d.await()
                    sendState = SendState.Preparing(i + 1, snapshot.size)
                }
                var item = outbox.create(name, folder, snapshot.size)
                val pdf = outbox.pdfFile(item)
                withContext(Dispatchers.IO) {
                    pdf.outputStream().use { out -> PdfWriter.write(out, processed.map { it.toPdfImage() }, name) }
                }
                item = item.copy(sizeBytes = pdf.length())
                outbox.save(item)

                if (shareInstead) {
                    item = item.copy(status = SendStatus.SHARED)
                    outbox.save(item)
                    eventChannel.send(UiEvent.SharePdf(pdf, name))
                    finishDraft()
                    refreshHistory()
                } else {
                    uploadItem(item, fromExport = true)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                sendState = SendState.Idle
                notify("Création du PDF impossible : ${e.message}")
            }
        }
    }

    /** Après un échec : réessaie avec le nom/dossier actuellement saisis. */
    fun retrySend() {
        val failed = sendState as? SendState.Failed ?: return
        val item = history.firstOrNull { it.id == failed.itemId } ?: outbox.list().firstOrNull { it.id == failed.itemId } ?: return
        val name = cleanName(exportName).ifEmpty { item.name }
        val renamed = outbox.rename(item, name, cleanFolder(exportFolder))
        sendJob = viewModelScope.launch { uploadItem(renamed, fromExport = true) }
    }

    /** Après un échec : garde le PDF dans l'historique et libère le brouillon. */
    fun keepForLater() {
        finishDraft()
        notify("PDF gardé : renvoie-le depuis l'accueil quand le PC sera dispo")
    }

    fun resend(item: OutboxItem) {
        if (!smb.isComplete) {
            notify("Configure d'abord ton PC dans les réglages")
            return
        }
        viewModelScope.launch {
            busy = "Envoi de « ${item.name} »…"
            try {
                uploadItem(item, fromExport = false)
            } finally {
                busy = null
            }
        }
    }

    fun share(item: OutboxItem) {
        eventChannel.trySend(UiEvent.SharePdf(outbox.pdfFile(item), item.name))
    }

    fun deleteItem(item: OutboxItem) {
        outbox.delete(item)
        refreshHistory()
    }

    private suspend fun uploadItem(item: OutboxItem, fromExport: Boolean) {
        val file = outbox.pdfFile(item)
        if (fromExport) sendState = SendState.Uploading(0, file.length())
        val start = SystemClock.elapsedRealtime()
        try {
            val settings = smb
            val remote = withContext(Dispatchers.IO) {
                uploader.upload(settings, file, item.folder, item.name) { sent, total ->
                    if (fromExport) sendState = SendState.Uploading(sent, total)
                }
            }
            outbox.save(item.copy(status = SendStatus.SENT, remotePath = remote, error = null))
            settingsStore.rememberFolder(item.folder)
            recentFolders = settingsStore.recentFolders
            if (fromExport) finishDraft()
            val secs = (SystemClock.elapsedRealtime() - start) / 1000.0
            notify(
                "Envoyé ✓ ${remote.substringAfterLast('\\')} · ${formatSize(file.length())} · " +
                    String.format(Locale.FRANCE, "%.1f s", secs),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val msg = SmbUploader.explain(e)
            outbox.save(item.copy(status = SendStatus.FAILED, error = msg))
            if (fromExport) sendState = SendState.Failed(msg, item.id) else notify("Échec : $msg")
        } finally {
            refreshHistory()
        }
    }

    /** Fin normale (PDF envoyé, partagé ou gardé pour plus tard) : libère le brouillon. */
    private fun finishDraft() {
        clearDraft()
        screen = Screen.Home
    }

    private fun refreshHistory() {
        viewModelScope.launch {
            history = withContext(Dispatchers.IO) { outbox.list() }
        }
    }

    // ---------- Réglages ----------

    fun saveSettings(s: SmbSettings) {
        settingsStore.saveSmb(s)
        smb = s
        remoteFolders = emptyList()
    }

    fun testSettings(s: SmbSettings) {
        viewModelScope.launch {
            busy = "Connexion au PC…"
            settingsTestResult = try {
                val start = SystemClock.elapsedRealtime()
                val path = withContext(Dispatchers.IO) { uploader.test(s) }
                true to "Connexion OK en ${SystemClock.elapsedRealtime() - start} ms\nDossier : $path"
            } catch (e: Exception) {
                false to SmbUploader.explain(e)
            } finally {
                busy = null
            }
        }
    }

    companion object {
        private val forbidden = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")

        /** Nom de fichier valide pour Windows. */
        fun cleanName(raw: String): String = raw
            .replace(forbidden, "-")
            .trim()
            .removeSuffixIgnoreCase(".pdf")
            .trim()
            .trimEnd('.', ' ')
            .take(150)

        /** Sous-dossier « Cours/Maths » → « Cours\Maths » avec chaque morceau nettoyé. */
        fun cleanFolder(raw: String): String = raw
            .replace('\\', '/')
            .split('/')
            .map { it.replace(forbidden, "-").trim().trimEnd('.', ' ') }
            .filter { it.isNotEmpty() && it != "." && it != ".." }
            .joinToString("\\")

        private fun String.removeSuffixIgnoreCase(suffix: String) =
            if (endsWith(suffix, ignoreCase = true)) dropLast(suffix.length) else this

        fun formatSize(bytes: Long): String = when {
            bytes >= 1_000_000 -> String.format(Locale.FRANCE, "%.1f Mo", bytes / 1_000_000.0)
            else -> String.format(Locale.FRANCE, "%d ko", (bytes / 1000).coerceAtLeast(1))
        }
    }
}
