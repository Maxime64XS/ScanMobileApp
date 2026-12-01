package fr.scanmobile

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import fr.scanmobile.data.QualityMode
import fr.scanmobile.data.SendStatus
import androidx.lifecycle.ViewModelProvider
import fr.scanmobile.share.ChosenTargetReceiver
import fr.scanmobile.share.ShareTargets
import fr.scanmobile.ui.MainViewModel
import fr.scanmobile.ui.Screen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Parcours complet de l'appli exécuté sur PC avec Robolectric :
 * import de pages scannées → retouches → envoi via le menu de partage → appli mémorisée
 * → aperçu → modification d'un PDF récent → envoi en un appui → détection de la feuille.
 * Les captures d'écran sont écrites dans app/build/screenshots/.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w384dp-h832dp-xhdpi")
class AppFlowTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app: Application get() = compose.activity.application
    private val shotsDir = File("build/screenshots").apply { mkdirs() }

    private fun waitUntil(what: String, timeoutMs: Long = 60_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!cond()) {
            shadowOf(Looper.getMainLooper()).idle()
            if (System.currentTimeMillis() > end) throw AssertionError("Délai dépassé : $what")
            Thread.sleep(30)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        Thread.sleep(400) // laisse Coil charger les miniatures
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdle()
        compose.runOnUiThread {
            val view = compose.activity.window.decorView
            val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bmp))
            File(shotsDir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun resourceToFile(name: String): Uri {
        val f = File(app.cacheDir, "scan-$name-${System.nanoTime()}.jpg")
        javaClass.getResourceAsStream("/$name")!!.use { input -> f.outputStream().use { input.copyTo(it) } }
        return Uri.fromFile(f)
    }

    private fun warmUpGraphics() {
        // Robolectric : initialise le moteur graphique natif sur le thread principal
        // (sinon il plante s'il démarre depuis un thread d'arrière-plan).
        run {
            val b = BitmapFactory.decodeStream(javaClass.getResourceAsStream("/sheet.jpg"))
            val px = IntArray(b.width * b.height)
            b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
            val c = Bitmap.createBitmap(px, b.width, b.height, Bitmap.Config.ARGB_8888)
            val r = Bitmap.createBitmap(c, 0, 0, c.width, c.height, android.graphics.Matrix().apply { postRotate(90f) }, true)
            Bitmap.createScaledBitmap(r, 100, 100, true).compress(Bitmap.CompressFormat.JPEG, 50, java.io.ByteArrayOutputStream())
            Canvas(Bitmap.createBitmap(50, 50, Bitmap.Config.ARGB_8888)).drawBitmap(b, android.graphics.Matrix(), null)
        }

    }

    @Test
    fun fullFlow() {
        warmUpGraphics()
        val vm = ViewModelProvider(compose.activity)[MainViewModel::class.java]
        vm.discardDraft() // indépendant des autres tests
        shot("01-accueil-premier-lancement")

        // --- Résultat du scanner : 4 pages ---
        vm.onScanResult(
            listOf(
                resourceToFile("page_a4.jpg"),
                resourceToFile("sheet.jpg"),
                resourceToFile("page_a4.jpg"),
                resourceToFile("sheet.jpg"),
            ),
        )
        waitUntil("import") { vm.pages.size == 4 && vm.busy == null }
        assertEquals(Screen.Editor, vm.screen)
        shot("02-editeur")

        // --- Retouches ---
        val ids = vm.pages.map { it.id }
        vm.movePage(3, 0)
        assertEquals(ids[3], vm.pages[0].id)

        val before = vm.pages[1]
        val beforeBmp = BitmapFactory.decodeFile(vm.pageFile(before).path)
        vm.rotatePage(before.id, 90)
        waitUntil("rotation") { vm.busy == null && vm.pages[1].fileName != before.fileName }
        val rotated = BitmapFactory.decodeFile(vm.pageFile(vm.pages[1]).path)
        assertEquals(beforeBmp.width, rotated.height)
        assertEquals(beforeBmp.height, rotated.width)
        assertTrue("ancien fichier supprimé", !vm.pageFile(before).exists())

        vm.goTo(Screen.PageView(1))
        shot("03-page")

        vm.goTo(Screen.Crop(vm.pages[1].id))
        Thread.sleep(500)
        shot("04-rogner")
        val toCrop = vm.pages[1]
        // Recadre un trapèze (correction de perspective)
        vm.cropPage(toCrop.id, floatArrayOf(0.1f, 0.05f, 0.9f, 0.1f, 0.95f, 0.95f, 0.05f, 0.9f))
        waitUntil("recadrage") { vm.busy == null && vm.pages[1].fileName != toCrop.fileName }
        val cropped = BitmapFactory.decodeFile(vm.pageFile(vm.pages[1]).path)
        assertTrue(cropped.width < rotated.width && cropped.height < rotated.height)

        val deleted = vm.pages[2].id
        vm.deletePage(deleted)
        assertEquals(3, vm.pages.size)
        assertTrue(vm.pages.none { it.id == deleted })

        // --- Insertion de 2 pages oubliées après la page 1 ---
        val first = vm.pages[0].id
        val second = vm.pages[1].id
        vm.insertAfter(first)
        vm.onScanResult(listOf(resourceToFile("sheet.jpg"), resourceToFile("sheet.jpg")))
        waitUntil("insertion") { vm.pages.size == 5 && vm.busy == null }
        assertEquals(first, vm.pages[0].id)
        assertEquals(second, vm.pages[3].id)
        vm.goTo(Screen.PageView(1))
        shot("04b-page-inseree")
        vm.deletePage(vm.pages[1].id)
        vm.deletePage(vm.pages[1].id)
        assertEquals(3, vm.pages.size)

        // --- Écran d'envoi (1re fois : pas encore d'appli mémorisée) ---
        vm.goTo(Screen.Editor)
        compose.onNodeWithText("Terminer").performClick()
        compose.waitForIdle()
        assertEquals(Screen.Export, vm.screen)
        compose.onNodeWithText("Nom du PDF").performTextInput("Maths - TD3 suites")

        for (m in QualityMode.entries) {
            vm.selectMode(m)
            waitUntil("estimation $m") { vm.estimate.mode == m && vm.estimate.complete }
            println("Estimation ${m.label} pour 3 pages : ${MainViewModel.formatSize(vm.estimate.bytes)}")
        }
        vm.selectMode(QualityMode.COULEUR)
        waitUntil("estimation") { vm.estimate.complete }
        shot("05-envoi-premiere-fois")

        compose.onNodeWithText("Envoyer…").performClick()
        waitUntil("création du PDF") { vm.screen == Screen.Home && vm.history.isNotEmpty() && vm.preparing == null }
        val firstPdf = vm.history.first()
        assertEquals(SendStatus.PENDING, firstPdf.status)
        assertEquals(3, firstPdf.pageCount)
        assertTrue("miniature", firstPdf.thumbPath != null)
        assertTrue(vm.pages.isEmpty())
        val pdf = vm.pdfFile(firstPdf)
        assertEquals("Maths - TD3 suites.pdf", pdf.name)
        assertTrue(pdf.exists())
        pdf.copyTo(File(shotsDir, "resultat.pdf"), overwrite = true)

        // Le menu de partage d'Android a été ouvert avec le PDF
        waitUntil("ouverture du partage", 10_000) { shadowOf(app).peekNextStartedActivity() != null }
        val chooser = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        @Suppress("DEPRECATION")
        val inner = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals("application/pdf", inner.type)

        // L'utilisateur choisit « Lien avec Windows » : Android prévient l'appli
        val linkToWindows = fakeLinkToWindows()
        ChosenTargetReceiver().onReceive(
            app,
            Intent().putExtra(Intent.EXTRA_CHOSEN_COMPONENT, linkToWindows)
                .putExtra(ShareTargets.EXTRA_ITEM_ID, firstPdf.id),
        )
        vm.refresh()
        waitUntil("historique") { vm.history.firstOrNull()?.status == SendStatus.SENT }
        assertEquals("Lien avec Windows", vm.history.first().sharedWith)
        assertEquals("Envoyer vers l'ordinateur", vm.lastTarget?.label)
        shot("06-accueil-historique")

        // --- Aperçu puis modification d'un PDF récent ---
        vm.goTo(Screen.Preview(firstPdf.id))
        Thread.sleep(300)
        shot("07-apercu")
        vm.editItem(vm.history.first())
        waitUntil("réouverture") { vm.screen == Screen.Editor && vm.pages.size == 3 && vm.busy == null }
        assertEquals("Maths - TD3 suites", vm.exportName)
        assertEquals(firstPdf.id, vm.editingItem?.id)
        vm.deletePage(vm.pages[2].id)
        shot("08-modification")

        // --- 2e envoi : en un appui vers Lien avec Windows ---
        compose.onNodeWithText("Terminer").performClick()
        compose.waitForIdle()
        shot("09-envoi-un-appui")
        compose.onNodeWithText("Envoyer vers l'ordinateur").performClick()
        waitUntil("2e envoi") { vm.screen == Screen.Home && vm.preparing == null && vm.history.firstOrNull()?.id != firstPdf.id }
        waitUntil("envoi direct", 10_000) { shadowOf(app).peekNextStartedActivity() != null }
        val direct = shadowOf(app).nextStartedActivity
        assertEquals(linkToWindows, direct.component)
        waitUntil("historique mis à jour") { vm.history.size == 1 && vm.history.first().status == SendStatus.SENT }
        val secondPdf = vm.history.first()
        assertEquals(2, secondPdf.pageCount)
        assertEquals("Lien avec Windows", secondPdf.sharedWith)
        assertTrue("l'ancienne version est remplacée", !vm.pdfFile(firstPdf).exists())

        // --- Rogner : détection automatique d'une feuille posée de travers sur une table ---
        vm.onScanResult(listOf(resourceToFile("photo_table.jpg")))
        waitUntil("import photo") { vm.pages.size == 1 && vm.busy == null }
        vm.goTo(Screen.Crop(vm.pages[0].id))
        Thread.sleep(800)
        shot("10-rogner-detection")
        compose.onNodeWithText("Feuille détectée automatiquement : ajuste les coins si besoin").assertExists()
    }

    /** Simule l'appli « Lien avec Windows » installée sur le téléphone. */
    private fun fakeLinkToWindows(): ComponentName {
        val pkg = "com.microsoft.appmanager"
        val appInfo = ApplicationInfo().apply {
            packageName = pkg
            nonLocalizedLabel = "Lien avec Windows"
        }
        shadowOf(app.packageManager).installPackage(PackageInfo().apply { packageName = pkg; applicationInfo = appInfo })
        val component = ComponentName(pkg, "$pkg.ShareToPcActivity")
        shadowOf(app.packageManager).addOrUpdateActivity(
            ActivityInfo().apply {
                packageName = pkg
                name = component.className
                nonLocalizedLabel = "Envoyer vers l'ordinateur"
                applicationInfo = appInfo
            },
        )
        return component
    }
}
