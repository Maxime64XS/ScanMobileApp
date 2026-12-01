package fr.scanmobile.ui

import android.app.Application
import android.content.ComponentName
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.scanmobile.data.OutboxItem
import fr.scanmobile.data.OutboxStore
import fr.scanmobile.data.Page
import fr.scanmobile.data.PageFilter
import fr.scanmobile.data.QualityMode
import fr.scanmobile.data.SessionStore
import fr.scanmobile.data.SettingsStore
import fr.scanmobile.imaging.BitmapUtils
import fr.scanmobile.imaging.CaptureProcessor
import fr.scanmobile.imaging.Filters
import fr.scanmobile.imaging.ImageImport
import fr.scanmobile.imaging.PageEdits
import fr.scanmobile.imaging.PageProcessor
import fr.scanmobile.imaging.PdfPages
import fr.scanmobile.imaging.ProcessedPage
import fr.scanmobile.pdf.PdfWriter
import fr.scanmobile.share.ShareTarget
import fr.scanmobile.share.ShareTargets
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

sealed interface Screen {
    data object Home : Screen
    data object Editor : Screen
    data class PageView(val index: Int) : Screen
    data class Crop(val pageId: String) : Screen
    data object Export : Screen
    data class Preview(val itemId: String) : Screen

    /** Scanner maison : caméra en continu. */
    data object Camera : Screen
}

sealed interface UiEvent {
    data class LaunchScanner(val pageLimit: Int?) : UiEvent

    /** Ouvre le partage : directement vers [direct] si connu, sinon le menu de partage d'Android. */
    data class SharePdf(val file: File, val title: String, val itemId: String, val direct: ComponentName?) : UiEvent

    /** Ouvre le sélecteur de fichiers pour importer un PDF ou des photos. */
    data object PickImport : UiEvent
    data class OpenUrl(val url: String) : UiEvent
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

class MainViewModel(private val app: Application) : AndroidViewModel(app) {
    private val session = SessionStore(app)
    private val settingsStore = SettingsStore(app)
    private val outbox = OutboxStore(app)
    private val processor = PageProcessor(File(app.cacheDir, "processed"), viewModelScope)

    private val draft = session.load()

    var screen by mutableStateOf<Screen>(Screen.Home)
        private set
    var pages by mutableStateOf(draft.pages)
        private set
    var mode by mutableStateOf(settingsStore.qualityMode)
        private set
    var history by mutableStateOf(emptyList<OutboxItem>())
        private set
    var busy by mutableStateOf<String?>(null)
        private set
    var estimate by mutableStateOf(Estimate(mode, 0, 0, 0))
        private set

    /** Préparation du PDF en cours : (pages prêtes, total). */
    var preparing by mutableStateOf<Pair<Int, Int>?>(null)
        private set

    /** Dernière appli de partage utilisée (ex. Lien avec Windows). */
    var lastTarget by mutableStateOf<ShareTarget?>(null)
        private set

    /** PDF de l'historique en cours de modification (il sera remplacé à l'envoi). */
    var editingItem by mutableStateOf(draft.editingId?.let { outbox.find(it) })
        private set

    /** PDF qu'on veut modifier alors qu'un brouillon existe déjà (demande de confirmation). */
    var confirmEdit by mutableStateOf<OutboxItem?>(null)
        private set

    var exportName by mutableStateOf(draft.name)

    private val messageChannel = Channel<UiMessage>(Channel.BUFFERED)
    val messages = messageChannel.receiveAsFlow()
    private val eventChannel = Channel<UiEvent>(Channel.BUFFERED)
    val events = eventChannel.receiveAsFlow()

    private var scanTarget: ScanTarget = ScanTarget.Append
    private var lastDeleted: List<Pair<Int, Page>> = emptyList()
    private var warmJob: Job? = null
    private var sendJob: Job? = null
    private var cameraReturn: Screen = Screen.Home
    private val captureMutex = Mutex()

    init {
        session.deleteOrphans(pages)
        viewModelScope.launch(Dispatchers.IO) { outbox.prune() }
        refresh()
        warmUp()
    }

    fun notify(text: String) {
        messageChannel.trySend(UiMessage(text))
    }

    /** Relit l'historique et l'appli de partage mémorisée (au retour dans l'appli). */
    fun refresh() {
        lastTarget = settingsStore.lastTarget?.let { ShareTargets.describe(app, it) }
        refreshHistory()
    }

    // ---------- Navigation ----------

    fun goTo(target: Screen) {
        screen = target
    }

    /** Retour arrière. Renvoie false si on est déjà à l'accueil (l'appli se ferme). */
    fun back(): Boolean {
        val current = screen
        screen = when (current) {
            Screen.Home -> return false
            Screen.Editor -> {
                if (selectionMode) {
                    endSelection()
                    return true
                }
                Screen.Home
            }
            is Screen.PageView -> Screen.Editor
            is Screen.Crop -> Screen.PageView(pages.indexOfFirst { it.id == current.pageId }.coerceAtLeast(0))
            Screen.Export -> {
                if (preparing != null) return true
                Screen.Editor
            }
            is Screen.Preview -> Screen.Home
            Screen.Camera -> {
                finishCamera()
                return true
            }
        }
        return true
    }

    // ---------- Scan ----------

    /** Nouveau scan (ou pages à ajouter à la fin du brouillon). */
    fun scanNew() = openCamera(ScanTarget.Append)

    /** Re-scanne une page ratée : la caméra se ferme après une photo. */
    fun replacePage(pageId: String) = openCamera(ScanTarget.Replace(pageId))

    /** Scanne des pages oubliées et les place juste après [pageId]. */
    fun insertAfter(pageId: String) = openCamera(ScanTarget.InsertAfter(pageId))

    private fun openCamera(target: ScanTarget) {
        scanTarget = target
        cameraReturn = screen
        capturedInSession = 0
        screen = Screen.Camera
    }

    /** La caméra est ouverte pour remplacer une seule page. */
    val isReplacing: Boolean get() = scanTarget is ScanTarget.Replace

    /** Passe au scanner de Google (recadrage page par page) pour la même opération. */
    fun scanWithGoogle() {
        val limit = if (scanTarget is ScanTarget.Replace) 1 else null
        if (screen == Screen.Camera) screen = cameraReturn
        eventChannel.trySend(UiEvent.LaunchScanner(limit))
    }

    /** Nombre de pages prises depuis l'ouverture de la caméra. */
    var capturedInSession by mutableStateOf(0)
        private set

    /** Photos en cours de recadrage. */
    var pendingCaptures by mutableStateOf(0)
        private set

    /** Dernière page prise (miniature dans la caméra). */
    var lastCapture by mutableStateOf<File?>(null)
        private set

    var autoCapture by mutableStateOf(settingsStore.autoCapture)
        private set

    fun toggleAutoCapture() {
        autoCapture = !autoCapture
        settingsStore.autoCapture = autoCapture
    }

    /**
     * Photo prise par le scanner maison : recadrée en arrière-plan, sans bloquer la caméra.
     * Les photos sont traitées dans l'ordre (verrou équitable), donc les pages restent dans l'ordre.
     */
    fun onPhotoCaptured(jpeg: ByteArray, rotationDegrees: Int, liveCorners: FloatArray?) {
        pendingCaptures++
        capturedInSession++
        val isReplace = scanTarget is ScanTarget.Replace
        viewModelScope.launch {
            captureMutex.withLock {
                try {
                    val file = session.newPageFile()
                    val page = withContext(Dispatchers.Default) {
                        CaptureProcessor.process(jpeg, rotationDegrees, liveCorners, file)
                        makePage(file, defaultFilter)
                    }
                    addCapturedPage(page)
                    lastCapture = session.fileOf(page)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    capturedInSession--
                    notify("Photo inutilisable : ${e.message}")
                } finally {
                    pendingCaptures--
                }
            }
        }
        if (isReplace) finishCamera()
    }

    private fun addCapturedPage(page: Page) {
        when (val t = scanTarget) {
            ScanTarget.Append -> updatePages(pages + page)
            is ScanTarget.InsertAfter -> {
                val idx = pages.indexOfFirst { it.id == t.pageId }
                if (idx < 0) {
                    updatePages(pages + page)
                } else {
                    updatePages(pages.take(idx + 1) + page + pages.drop(idx + 1))
                }
                // La page suivante ira après celle-ci
                scanTarget = ScanTarget.InsertAfter(page.id)
            }
            is ScanTarget.Replace -> {
                val idx = pages.indexOfFirst { it.id == t.pageId }
                if (idx < 0) {
                    updatePages(pages + page)
                } else {
                    val old = pages[idx]
                    updatePages(pages.take(idx) + page + pages.drop(idx + 1))
                    dropFile(old)
                    notify("Page ${idx + 1} remplacée")
                }
                scanTarget = ScanTarget.Append
            }
        }
    }

    /** « Terminer » : attend les derniers recadrages puis montre les pages pour vérifier. */
    fun finishCamera() {
        if (screen != Screen.Camera) return
        val back = cameraReturn
        viewModelScope.launch {
            if (pendingCaptures > 0) {
                busy = "Recadrage des dernières pages…"
                captureMutex.withLock { }
                busy = null
            }
            if (screen != Screen.Camera) return@launch
            screen = when {
                pages.isEmpty() -> Screen.Home
                back is Screen.PageView -> Screen.PageView(back.index.coerceIn(0, pages.lastIndex))
                else -> Screen.Editor
            }
            lastCapture = null
            val n = capturedInSession
            if (n > 1) notify("$n pages ajoutées")
        }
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

    // ---------- Import (PDF ou photos venant d'une autre appli) ----------

    /**
     * Ajoute au brouillon les pages d'un ou plusieurs PDF ou photos, comme si on venait de les scanner.
     * Un PDF importé seul dans un brouillon vide donne son nom au futur PDF.
     */
    fun importUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val resolver = app.contentResolver
        val wasEmpty = pages.isEmpty()
        viewModelScope.launch {
            busy = "Import…"
            var firstPdfName: String? = null
            var pdfCount = 0
            try {
                val imported = withContext(Dispatchers.IO) {
                    uris.flatMap { uri ->
                        val name = displayName(uri)
                        val type = resolver.getType(uri) ?: ""
                        val isPdf = type == "application/pdf" || name.endsWith(".pdf", ignoreCase = true)
                        if (isPdf) {
                            pdfCount++
                            if (firstPdfName == null) firstPdfName = name.removeSuffix(".pdf").removeSuffix(".PDF")
                            importPdf(uri, name)
                        } else {
                            val bytes = resolver.openInputStream(uri).use { requireNotNull(it) { "Fichier illisible" }.readBytes() }
                            val f = session.newPageFile()
                            ImageImport.toPage(bytes, f)
                            listOf(makePage(f, defaultFilter))
                        }
                    }
                }
                if (imported.isEmpty()) {
                    notify("Rien à importer")
                    return@launch
                }
                if (wasEmpty && pdfCount == 1 && exportName.isBlank()) exportName = cleanName(firstPdfName ?: "")
                updatePages(pages + imported)
                screen = Screen.Editor
                val n = imported.size
                notify(
                    if (wasEmpty) "$n page${if (n > 1) "s" else ""} importée${if (n > 1) "s" else ""}"
                    else "$n page${if (n > 1) "s" else ""} ajoutée${if (n > 1) "s" else ""} à la fin du brouillon",
                )
            } catch (e: SecurityException) {
                notify("Import impossible : PDF protégé par un mot de passe ?")
            } catch (e: Exception) {
                notify("Import impossible : ${e.message ?: e.javaClass.simpleName}")
            } finally {
                busy = null
            }
        }
    }

    /** Copie le PDF (le lecteur PDF d'Android a besoin d'un vrai fichier), puis le découpe en pages. */
    private fun importPdf(uri: Uri, name: String): List<Page> {
        val tmp = File(app.cacheDir, "import-${System.nanoTime()}.pdf")
        try {
            app.contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "PDF illisible" }
                tmp.outputStream().use { input.copyTo(it) }
            }
            val files = PdfPages.extractPages(tmp, 2200, onProgress = { done, total ->
                busy = "Import de « $name » : ${done + 1}/$total"
            }) { session.newPageFile() }
            return files.map { session.newPage(it) }
        } finally {
            tmp.delete()
        }
    }

    private fun displayName(uri: Uri): String = runCatching {
        app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "document"

    fun pickImport() {
        eventChannel.trySend(UiEvent.PickImport)
    }

    fun openReleasesPage() {
        eventChannel.trySend(UiEvent.OpenUrl(RELEASES_URL))
    }

    /** Version installée (affichée dans « Mise à jour »). */
    val appVersion: String by lazy {
        runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull() ?: "?"
    }

    // ---------- Édition des pages ----------

    private fun saveDraft() = session.save(pages, exportName, editingItem?.id)

    private fun updatePages(newPages: List<Page>, recompute: Boolean = true) {
        pages = newPages
        saveDraft()
        if (recompute) warmUp()
    }

    private fun dropFile(page: Page) {
        val f = session.fileOf(page)
        processor.forget(f)
        f.delete()
        page.sourceName?.let { java.io.File(session.pagesDir, it).delete() }
    }

    /** Filtre appliqué aux nouvelles pages (le dernier choisi). */
    var defaultFilter by mutableStateOf(settingsStore.defaultFilter)
        private set

    /** Crée une page à partir de son image sans filtre (à appeler hors du thread principal). */
    private fun makePage(source: File, filter: PageFilter, id: String = java.util.UUID.randomUUID().toString()): Page {
        if (filter == PageFilter.ORIGINAL) return Page(id, source.name)
        val display = session.newPageFile()
        Filters.render(source, filter, display)
        return Page(id, display.name, source.name, filter)
    }

    fun movePage(from: Int, to: Int) {
        if (from !in pages.indices || to !in pages.indices || from == to) return
        val list = pages.toMutableList()
        list.add(to, list.removeAt(from))
        updatePages(list, recompute = false)
    }

    fun deletePage(pageId: String) = deletePages(setOf(pageId))

    private fun deletePages(ids: Set<String>) {
        val removed = pages.withIndex().filter { it.value.id in ids }.map { it.index to it.value }
        if (removed.isEmpty()) return
        lastDeleted.forEach { dropFile(it.second) }
        lastDeleted = removed
        updatePages(pages.filterNot { it.id in ids })
        if (pages.isEmpty() && screen is Screen.PageView) screen = Screen.Editor
        val text = if (removed.size == 1) "Page ${removed[0].first + 1} supprimée" else "${removed.size} pages supprimées"
        messageChannel.trySend(UiMessage(text, "Annuler") { undoDelete() })
    }

    private fun undoDelete() {
        val restored = lastDeleted.filter { session.fileOf(it.second).exists() }
        lastDeleted = emptyList()
        if (restored.isEmpty()) return
        val list = pages.toMutableList()
        restored.sortedBy { it.first }.forEach { (idx, page) -> list.add(idx.coerceAtMost(list.size), page) }
        updatePages(list)
    }

    // ---------- Sélection de plusieurs pages ----------

    var selectionMode by mutableStateOf(false)
        private set
    var selected by mutableStateOf(emptySet<String>())
        private set

    fun startSelection() {
        selectionMode = true
        selected = emptySet()
    }

    fun endSelection() {
        selectionMode = false
        selected = emptySet()
    }

    fun toggleSelected(pageId: String) {
        selected = if (pageId in selected) selected - pageId else selected + pageId
    }

    fun selectAll() {
        selected = if (selected.size == pages.size) emptySet() else pages.map { it.id }.toSet()
    }

    fun rotateSelected(degrees: Int) = batchEdit(selected, "Rotation") { page ->
        val target = session.newPageFile()
        PageEdits.rotate(session.sourceOf(page), target, degrees)
        makePage(target, page.filter, page.id)
    }

    fun deleteSelected() {
        deletePages(selected)
        endSelection()
    }

    /** Change le filtre des pages données ; il devient aussi le filtre des prochains scans. */
    fun applyFilter(ids: Set<String>, filter: PageFilter) {
        defaultFilter = filter
        settingsStore.defaultFilter = filter
        val todo = pages.filter { it.id in ids && it.filter != filter }.map { it.id }.toSet()
        if (todo.isEmpty()) return
        batchEdit(todo, "Filtre « ${filter.label} »") { page ->
            makePage(session.sourceOf(page), filter, page.id)
        }
    }

    /**
     * Applique [op] à chaque page de [ids], une par une (mémoire limitée), avec la progression.
     * [op] renvoie la nouvelle version de la page ; les anciens fichiers inutiles sont supprimés.
     */
    private fun batchEdit(ids: Set<String>, label: String, op: (Page) -> Page) {
        val targets = pages.filter { it.id in ids }
        if (targets.isEmpty()) return
        viewModelScope.launch {
            try {
                targets.forEachIndexed { i, page ->
                    busy = if (targets.size > 1) "$label ${i + 1}/${targets.size}…" else "$label…"
                    val edited = withContext(Dispatchers.Default) { op(page) }
                    val idx = pages.indexOfFirst { it.id == page.id }
                    if (idx >= 0) {
                        val list = pages.toMutableList().also { it[idx] = edited }
                        updatePages(list)
                        // Garde l'original s'il sert encore (changement de filtre)
                        val keep = setOfNotNull(edited.fileName, edited.sourceName)
                        listOfNotNull(page.fileName, page.sourceName).filter { it !in keep }.forEach {
                            val f = java.io.File(session.pagesDir, it)
                            processor.forget(f)
                            f.delete()
                        }
                    } else {
                        dropFile(edited)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notify("Modification impossible : ${e.message}")
            } finally {
                busy = null
            }
        }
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
                val edited = withContext(Dispatchers.Default) {
                    op(session.sourceOf(page), target)
                    makePage(target, page.filter, page.id)
                }
                val idx = pages.indexOfFirst { it.id == pageId }
                if (idx >= 0) {
                    updatePages(pages.toMutableList().also { it[idx] = edited })
                    dropFile(page)
                } else {
                    dropFile(edited)
                }
            } catch (e: Exception) {
                notify("Modification impossible : ${e.message}")
            } finally {
                busy = null
            }
        }
    }

    /** Action de l'utilisateur : jette le brouillon (et annule une préparation en cours). */
    fun discardDraft() {
        sendJob?.cancel()
        clearDraft()
    }

    private fun clearDraft() {
        warmJob?.cancel()
        processor.clear()
        session.clear()
        lastDeleted = emptyList()
        selectionMode = false
        selected = emptySet()
        pages = emptyList()
        exportName = ""
        editingItem = null
        preparing = null
        estimate = Estimate(mode, 0, 0, 0)
    }

    fun pageFile(page: Page): File = session.fileOf(page)

    fun updateName(value: String) {
        exportName = value
        saveDraft()
    }

    // ---------- Compression en arrière-plan ----------

    private suspend fun <T> awaitOrNull(d: Deferred<T>): T? = try {
        d.await()
    } catch (e: CancellationException) {
        currentCoroutineContext().ensureActive()
        null
    } catch (e: Exception) {
        null
    }

    /** Prépare (compresse) toutes les pages dès maintenant pour une création instantanée du PDF. */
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

    fun selectMode(m: QualityMode) {
        if (m == mode) return
        mode = m
        settingsStore.qualityMode = m
        warmUp()
    }

    // ---------- Création et envoi du PDF ----------

    /**
     * Crée le PDF puis l'envoie : vers la dernière appli utilisée si [useLastTarget],
     * sinon via le menu de partage d'Android.
     */
    fun send(useLastTarget: Boolean) {
        if (preparing != null) return
        val name = cleanName(exportName)
        if (name.isEmpty()) {
            notify("Donne un nom au PDF")
            return
        }
        val snapshot = pages
        if (snapshot.isEmpty()) return
        val m = mode
        val replacing = editingItem
        val direct = if (useLastTarget) lastTarget?.component else null
        sendJob = viewModelScope.launch {
            try {
                preparing = 0 to snapshot.size
                val processed = ArrayList<ProcessedPage>(snapshot.size)
                snapshot.map { processor.processAsync(session.fileOf(it), m) }.forEachIndexed { i, d ->
                    processed += d.await()
                    preparing = (i + 1) to snapshot.size
                }
                var item = outbox.create(name, snapshot.size)
                val pdf = outbox.pdfFile(item)
                withContext(Dispatchers.IO) {
                    pdf.outputStream().use { out -> PdfWriter.write(out, processed.map { it.toPdfImage() }, name) }
                    runCatching {
                        val thumb = BitmapUtils.decodeScaled(session.fileOf(snapshot.first()), 360)
                        BitmapUtils.saveJpeg(thumb, outbox.thumbFile(item), 80)
                        thumb.recycle()
                    }
                }
                item = item.copy(sizeBytes = pdf.length())
                outbox.save(item)
                // Garde les pages d'origine pour pouvoir modifier ce PDF plus tard
                withContext(Dispatchers.IO) { outbox.storePages(item, snapshot.map { session.fileOf(it) }) }
                if (replacing != null && replacing.id != item.id) outbox.delete(replacing)

                eventChannel.send(UiEvent.SharePdf(pdf, name, item.id, direct))
                clearDraft()
                screen = Screen.Home
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notify("Création du PDF impossible : ${e.message}")
            } finally {
                preparing = null
                refreshHistory()
            }
        }
    }

    /** Renvoie un PDF déjà créé. */
    fun resend(item: OutboxItem, useLastTarget: Boolean) {
        val direct = if (useLastTarget) lastTarget?.component else null
        eventChannel.trySend(UiEvent.SharePdf(outbox.pdfFile(item), item.name, item.id, direct))
    }

    /** Appelé quand le PDF a été confié directement à la dernière appli utilisée. */
    fun onSentDirect(itemId: String) {
        val label = lastTarget?.appLabel ?: return
        outbox.markSent(itemId, label)
        refreshHistory()
    }

    /** La dernière appli n'est plus disponible : on repassera par le menu de partage. */
    fun forgetLastTarget() {
        settingsStore.lastTarget = null
        lastTarget = null
    }

    // ---------- Historique ----------

    /** Ouvre un PDF de l'historique dans l'éditeur (pages d'origine, ou reconstruites depuis le PDF). */
    fun editItem(item: OutboxItem, force: Boolean = false) {
        if (!force && pages.isNotEmpty() && editingItem?.id != item.id) {
            confirmEdit = item
            return
        }
        confirmEdit = null
        if (editingItem?.id == item.id && pages.isNotEmpty()) {
            screen = Screen.Editor
            return
        }
        sendJob?.cancel()
        clearDraft()
        viewModelScope.launch {
            busy = "Ouverture de « ${item.name} »…"
            try {
                val files = withContext(Dispatchers.IO) {
                    val stored = outbox.pageFiles(item)
                    stored?.map { src -> session.newPageFile().also { src.copyTo(it) } }
                        ?: PdfPages.extractPages(outbox.pdfFile(item), 2200) { session.newPageFile() }
                }
                editingItem = item
                exportName = item.name
                updatePages(files.map { session.newPage(it) })
                screen = Screen.Editor
            } catch (e: Exception) {
                notify("Impossible d'ouvrir ce PDF : ${e.message}")
            } finally {
                busy = null
            }
        }
    }

    fun cancelEdit() {
        confirmEdit = null
    }

    fun deleteItem(item: OutboxItem) {
        outbox.delete(item)
        if (editingItem?.id == item.id) {
            editingItem = null
            saveDraft()
        }
        if (screen == Screen.Preview(item.id)) screen = Screen.Home
        refreshHistory()
    }

    fun pdfFile(item: OutboxItem): File = outbox.pdfFile(item)

    private fun refreshHistory() {
        viewModelScope.launch {
            history = withContext(Dispatchers.IO) {
                val items = outbox.list()
                // Miniatures manquantes (PDF créés avec une ancienne version)
                var created = false
                items.filter { it.thumbPath == null }.forEach { item ->
                    runCatching { PdfPages.thumbnail(outbox.pdfFile(item), outbox.thumbFile(item)) }
                        .onSuccess { created = true }
                }
                if (created) outbox.list() else items
            }
        }
    }

    companion object {
        const val RELEASES_URL = "https://github.com/Maxime64XS/ScanMobileApp/releases/latest"

        private val forbidden = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")

        /** Nom de fichier valide pour Windows. */
        fun cleanName(raw: String): String = raw
            .replace(forbidden, "-")
            .trim()
            .removeSuffixIgnoreCase(".pdf")
            .trim()
            .trimEnd('.', ' ')
            .take(150)

        private fun String.removeSuffixIgnoreCase(suffix: String) =
            if (endsWith(suffix, ignoreCase = true)) dropLast(suffix.length) else this

        fun formatSize(bytes: Long): String = when {
            bytes >= 1_000_000 -> String.format(Locale.FRANCE, "%.1f Mo", bytes / 1_000_000.0)
            else -> String.format(Locale.FRANCE, "%d ko", (bytes / 1000).coerceAtLeast(1))
        }
    }
}
