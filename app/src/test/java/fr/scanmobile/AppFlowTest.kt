package fr.scanmobile

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.net.Uri
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.MutableState
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import fr.scanmobile.data.QualityMode
import fr.scanmobile.data.SendStatus
import fr.scanmobile.data.SmbSettings
import fr.scanmobile.ui.App
import fr.scanmobile.ui.MainViewModel
import fr.scanmobile.ui.ScanMobileTheme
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
 * import de pages scannées → retouches → envoi (ou partage) → historique.
 * Les captures d'écran sont écrites dans app/build/screenshots/.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w384dp-h832dp-xhdpi")
class AppFlowTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val app: Application get() = ApplicationProvider.getApplicationContext()
    private val shotsDir = File("build/screenshots").apply { mkdirs() }
    private val smbHost: String? = System.getenv("SMB_TEST_HOST")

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

    @Suppress("UNCHECKED_CAST")
    private fun forceSettings(vm: MainViewModel, s: SmbSettings) {
        // Le Keystore Android n'existe pas dans Robolectric : on injecte les réglages directement.
        val f = MainViewModel::class.java.getDeclaredField("smb\$delegate").apply { isAccessible = true }
        (f.get(vm) as MutableState<SmbSettings>).value = s
    }

    @Test
    fun fullFlow() {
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

        val vm = MainViewModel(app)
        compose.setContent { ScanMobileTheme { App(vm, onExit = {}) } }
        shot("01-accueil-premier-lancement")

        forceSettings(
            vm,
            SmbSettings(
                host = smbHost ?: "192.168.1.20",
                share = System.getenv("SMB_TEST_SHARE") ?: "Scans",
                folder = "",
                user = System.getenv("SMB_TEST_USER") ?: "maxime",
                password = System.getenv("SMB_TEST_PASSWORD") ?: "x",
            ),
        )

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

        // --- Écran d'envoi ---
        vm.goTo(Screen.Editor)
        compose.onNodeWithText("Terminer").performClick()
        compose.waitForIdle()
        assertEquals(Screen.Export, vm.screen)
        compose.onNodeWithText("Nom du PDF").performTextInput("Maths - TD3 suites")
        vm.exportFolder = "Cours/Maths"

        for (m in QualityMode.entries) {
            vm.selectMode(m)
            waitUntil("estimation $m") { vm.estimate.mode == m && vm.estimate.complete }
            println("Estimation ${m.label} pour 3 pages : ${MainViewModel.formatSize(vm.estimate.bytes)}")
        }
        vm.selectMode(QualityMode.COULEUR)
        waitUntil("estimation") { vm.estimate.complete }
        shot("05-envoi")

        if (smbHost != null) {
            compose.onNodeWithText("Envoyer au PC").performClick()
            waitUntil("envoi") { vm.screen == Screen.Home && vm.history.isNotEmpty() }
            val item = vm.history.first()
            assertEquals(SendStatus.SENT, item.status)
            assertEquals("Cours\\Maths\\Maths - TD3 suites.pdf", item.remotePath)
            assertTrue(vm.pages.isEmpty())
            println("Envoyé : ${item.remotePath} (${item.sizeBytes} octets)")
        } else {
            vm.send(shareInstead = true)
            waitUntil("partage") { vm.screen == Screen.Home && vm.history.isNotEmpty() }
            assertEquals(SendStatus.SHARED, vm.history.first().status)
        }
        val pdf = File(app.filesDir, "outbox/${vm.history.first().id}/Maths - TD3 suites.pdf")
        assertTrue(pdf.exists())
        pdf.copyTo(File(shotsDir, "resultat.pdf"), overwrite = true)
        shot("06-accueil-historique")

        // --- Échec d'envoi (PC éteint) : le PDF est gardé ---
        forceSettings(vm, vm.smb.copy(host = "127.0.0.1", share = "Inexistant", password = "faux"))
        vm.resend(vm.history.first())
        waitUntil("échec") { vm.busy == null && vm.history.first().status == SendStatus.FAILED }
        println("Message d'échec : ${vm.history.first().error}")
        shot("07-accueil-echec")

        vm.goTo(Screen.Settings)
        shot("08-reglages")
    }
}
