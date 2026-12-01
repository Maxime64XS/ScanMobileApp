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

/** Import de PDF ou de photos venant d'autres applis (« Partager » / « Ouvrir avec »). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w384dp-h832dp-xhdpi")
class ImportFlowTest {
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

    private fun size(f: File) = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        .also { BitmapFactory.decodeFile(f.path, it) }.let { it.outWidth to it.outHeight }

    private fun copyToCache(name: String): Uri {
        val f = File(app.cacheDir, name)
        javaClass.getResourceAsStream("/$name")!!.use { i -> f.outputStream().use { i.copyTo(it) } }
        return Uri.fromFile(f)
    }

    @Test
    fun importsSharedPhotos() {
        warmUpGraphics()
        val vm = ViewModelProvider(compose.activity)[MainViewModel::class.java]
        vm.discardDraft()
        shot("13-accueil-import")

        // « Partager » une photo vers ScanMobile : stockée couchée, elle doit arriver droite
        compose.activity.handleIncoming(
            Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, copyToCache("photo_exif.jpg")),
        )
        waitUntil("import 1 photo") { vm.pages.size == 1 && vm.busy == null }
        assertEquals(Screen.Editor, vm.screen)
        assertEquals(600 to 840, size(vm.pageFile(vm.pages[0])))

        // « Partager » plusieurs photos : ajoutées à la fin du brouillon, dans l'ordre
        compose.activity.handleIncoming(
            Intent(Intent.ACTION_SEND_MULTIPLE).setType("image/*").putParcelableArrayListExtra(
                Intent.EXTRA_STREAM,
                arrayListOf(copyToCache("photo_table.jpg"), copyToCache("sheet.jpg")),
            ),
        )
        waitUntil("import 2 photos") { vm.pages.size == 3 && vm.busy == null }
        // La feuille posée sur la table est recadrée automatiquement
        val (w, h) = size(vm.pageFile(vm.pages[1]))
        assertTrue("recadrée : ${w}x$h", w < 1500 * 0.85 && h < 2000 * 0.9 && h > w)
        assertEquals(600 to 840, size(vm.pageFile(vm.pages[2])))
        shot("14-editeur-import")

        // Un fichier illisible ne casse rien
        compose.activity.handleIncoming(Intent(Intent.ACTION_VIEW, Uri.fromFile(File(app.cacheDir, "absent.pdf"))))
        waitUntil("échec propre") { vm.busy == null }
        assertEquals(3, vm.pages.size)
    }
}
