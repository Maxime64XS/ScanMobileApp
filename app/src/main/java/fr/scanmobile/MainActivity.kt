package fr.scanmobile

import android.app.PendingIntent
import android.content.ClipData
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import fr.scanmobile.share.ChosenTargetReceiver
import fr.scanmobile.share.ShareTargets
import fr.scanmobile.ui.App
import fr.scanmobile.ui.MainViewModel
import fr.scanmobile.ui.ScanMobileTheme
import fr.scanmobile.ui.UiEvent
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    private val scanLauncher = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        if (res.resultCode == RESULT_OK) {
            val result = GmsDocumentScanningResult.fromActivityResultIntent(res.data)
            vm.onScanResult(result?.pages?.map { it.imageUri }.orEmpty())
        } else {
            vm.onScanCancelled()
        }
    }

    /** Choix de PDF ou de photos dans les fichiers du téléphone. */
    private val importLauncher = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        vm.importUris(uris)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handleIncoming(intent)
        enableEdgeToEdge()
        setContent {
            ScanMobileTheme {
                App(vm, onExit = { finish() })
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.events.collect { event ->
                    // Une erreur sur un événement ne doit pas bloquer les suivants
                    try {
                        when (event) {
                            is UiEvent.LaunchScanner -> launchScanner(event.pageLimit)
                            is UiEvent.SharePdf -> sharePdf(event.file, event.title, event.itemId, event.direct)
                        UiEvent.PickImport -> importLauncher.launch(arrayOf("application/pdf", "image/*"))
                        is UiEvent.OpenUrl -> startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(event.url)))
                        }
                    } catch (e: Exception) {
                        vm.notify("Action impossible : ${e.message ?: e.javaClass.simpleName}")
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncoming(intent)
    }

    /** PDF ou photos reçus via « Partager » ou « Ouvrir avec » depuis une autre appli. */
    fun handleIncoming(intent: Intent?) {
        if (intent == null) return
        val uris: List<Uri> = when (intent.action) {
            Intent.ACTION_VIEW -> listOfNotNull(intent.data)
            Intent.ACTION_SEND -> listOfNotNull(
                if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM),
            )
            Intent.ACTION_SEND_MULTIPLE -> (
                if (Build.VERSION.SDK_INT >= 33) intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                ).orEmpty()
            else -> emptyList()
        }
        if (uris.isNotEmpty()) vm.importUris(uris)
    }

    override fun onResume() {
        super.onResume()
        // Au retour du menu de partage : met à jour l'historique et l'appli mémorisée
        vm.refresh()
    }

    private fun launchScanner(pageLimit: Int?) {
        val options = GmsDocumentScannerOptions.Builder()
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .setGalleryImportAllowed(true)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            .apply { if (pageLimit != null) setPageLimit(pageLimit) }
            .build()
        GmsDocumentScanning.getClient(options)
            .getStartScanIntent(this)
            .addOnSuccessListener { sender -> scanLauncher.launch(IntentSenderRequest.Builder(sender).build()) }
            .addOnFailureListener { e ->
                vm.onScanCancelled()
                vm.notify("Scanner indisponible : ${e.message}")
            }
    }

    private fun sharePdf(file: File, title: String, itemId: String, direct: ComponentName?) {
        val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("application/pdf")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, title)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(title, uri)

        // Envoi en un appui vers l'appli utilisée la dernière fois (ex. Lien avec Windows)
        if (direct != null) {
            try {
                startActivity(Intent(send).setComponent(direct))
                vm.onSentDirect(itemId)
                return
            } catch (e: Exception) {
                vm.forgetLastTarget()
            }
        }

        // Menu de partage d'Android ; l'appli choisie est retenue par ChosenTargetReceiver
        val callback = PendingIntent.getBroadcast(
            this,
            itemId.hashCode(),
            Intent(this, ChosenTargetReceiver::class.java).putExtra(ShareTargets.EXTRA_ITEM_ID, itemId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        startActivity(Intent.createChooser(send, "Envoyer « $title »", callback.intentSender))
    }
}
