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
import fr.scanmobile.data.PageFilter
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

/** Scanner maison : photos à la suite, recadrage automatique, insertion, remplacement. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w384dp-h832dp-xhdpi")
class CameraFlowTest {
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

    private fun bytes(name: String) = javaClass.getResourceAsStream("/$name")!!.readBytes()

    private fun size(f: File) = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        .also { BitmapFactory.decodeFile(f.path, it) }.let { it.outWidth to it.outHeight }

    @Test
    fun cameraFlow() {
        warmUpGraphics()
        shadowOf(app).grantPermissions(android.Manifest.permission.CAMERA)
        val vm = ViewModelProvider(compose.activity)[MainViewModel::class.java]
        vm.discardDraft() // indépendant des autres tests

        // --- Ouverture de la caméra depuis l'accueil ---
        vm.scanNew()
        assertEquals(Screen.Camera, vm.screen)
        Thread.sleep(300)
        shot("11-camera")

        // 3 photos à la suite, comme le capteur les donne (en paysage, à tourner de 90°)
        val photo = bytes("photo_capteur.jpg")
        val plain = bytes("sheet.jpg")
        vm.onPhotoCaptured(photo, 90, null)
        vm.onPhotoCaptured(plain, 0, null)
        vm.onPhotoCaptured(photo, 90, null)
        assertEquals(3, vm.capturedInSession)
        waitUntil("recadrage des 3 photos") { vm.pages.size == 3 && vm.pendingCaptures == 0 }
        assertEquals(Screen.Camera, vm.screen) // la caméra reste ouverte
        shot("12-camera-3-pages")

        // La feuille de la photo a été détectée et recadrée : page droite, sans la table
        val (w1, h1) = size(vm.pageFile(vm.pages[0]))
        println("Page recadrée : ${w1}x$h1 (photo ${1500}x${2000})")
        assertTrue("portrait", h1 > w1)
        assertTrue("table retirée", w1 < 1500 * 0.85 && h1 < 2000 * 0.9)
        assertEquals(600 to 840, size(vm.pageFile(vm.pages[1]))) // l'ordre est respecté
        // Pas de fond sombre aux bords de la page recadrée
        val p0 = BitmapFactory.decodeFile(vm.pageFile(vm.pages[0]).path)
        val corner = p0.getPixel(w1 / 20, h1 / 20)
        assertTrue("coin clair : ${Integer.toHexString(corner)}", (corner shr 8 and 0xFF) > 150)

        vm.finishCamera()
        waitUntil("retour à l'éditeur") { vm.screen == Screen.Editor }

        // --- Insérer 2 pages après la page 1 : elles arrivent dans l'ordre ---
        val firstId = vm.pages[0].id
        val secondId = vm.pages[1].id
        vm.insertAfter(firstId)
        vm.onPhotoCaptured(plain, 0, null)
        vm.onPhotoCaptured(photo, 90, null)
        vm.finishCamera()
        waitUntil("insertion") { vm.screen == Screen.Editor && vm.pages.size == 5 }
        assertEquals(firstId, vm.pages[0].id)
        assertEquals(600 to 840, size(vm.pageFile(vm.pages[1])))
        assertTrue(size(vm.pageFile(vm.pages[2])).let { it.second > it.first && it.first != 600 })
        assertEquals(secondId, vm.pages[3].id)

        // --- Feuille blanche sur une table claire : les bords sont trouvés grâce aux lignes ---
        vm.goTo(Screen.Editor)
        vm.scanNew()
        vm.onPhotoCaptured(bytes("photo_table_claire_capteur.jpg"), 90, null)
        vm.finishCamera()
        waitUntil("photo table claire") { vm.screen == Screen.Editor && vm.pages.size == 6 }
        val light = vm.pages[5]
        val (lw, lh) = size(vm.pageFile(light))
        println("Table claire : page ${lw}x$lh (photo 1500x2000, feuille ~1080x1490)")
        assertTrue("recadrée sur la feuille : ${lw}x$lh", lw in 950..1200 && lh in 1350..1600)

        // --- Filtres : « Amélioré » par défaut, l'original est gardé ---
        assertEquals(PageFilter.AMELIORE, light.filter)
        assertTrue(File(vm.pageFile(light).parentFile, light.sourceName!!).exists())

        // --- Sélection multiple : 2 pages tournées, puis passées en noir et blanc, puis en original ---
        vm.startSelection()
        vm.toggleSelected(vm.pages[0].id)
        vm.toggleSelected(vm.pages[5].id)
        val before0 = size(vm.pageFile(vm.pages[0]))
        val before5 = size(vm.pageFile(vm.pages[5]))
        val ids = vm.selected
        vm.rotateSelected(90)
        waitUntil("rotation de la sélection") { vm.busy == null && size(vm.pageFile(vm.pages[0])) != before0 }
        assertEquals(before0.second to before0.first, size(vm.pageFile(vm.pages[0])))
        assertEquals(before5.second to before5.first, size(vm.pageFile(vm.pages[5])))
        assertEquals(PageFilter.AMELIORE, vm.pages[5].filter) // le filtre suit la rotation
        shot("15-selection")

        vm.applyFilter(ids, PageFilter.NOIR_BLANC)
        waitUntil("filtre noir et blanc") { vm.busy == null && vm.pages.filter { it.id in ids }.all { it.filter == PageFilter.NOIR_BLANC } }
        val bw = BitmapFactory.decodeFile(vm.pageFile(vm.pages[5]).path)
        val grays = (0 until 200).map { k -> bw.getPixel((k * 37) % bw.width, (k * 53) % bw.height) and 0xFF }
        assertTrue("noir et blanc : ${grays.distinct().take(10)}", grays.all { it < 60 || it > 195 })
        assertEquals(PageFilter.NOIR_BLANC, vm.defaultFilter) // devient le filtre des prochains scans

        vm.applyFilter(ids, PageFilter.ORIGINAL)
        waitUntil("retour à l'original") { vm.busy == null && vm.pages.filter { it.id in ids }.all { it.filter == PageFilter.ORIGINAL } }
        assertEquals(null, vm.pages[5].sourceName)
        val leftovers = vm.pageFile(vm.pages[0]).parentFile!!.listFiles()!!.size
        val expected = vm.pages.sumOf { if (it.sourceName != null) 2L else 1L }.toInt()
        assertEquals("pas de fichiers oubliés", expected, leftovers)

        vm.deleteSelected()
        assertEquals(4, vm.pages.size)
        assertTrue(!vm.selectionMode)
        vm.applyFilter(emptySet(), PageFilter.AMELIORE) // remet le filtre par défaut

        // --- Remplacer la page 4 : la caméra se ferme après une photo ---
        vm.goTo(Screen.PageView(3))
        val old = vm.pages[3]
        vm.replacePage(old.id)
        assertTrue(vm.isReplacing)
        vm.onPhotoCaptured(photo, 90, null)
        waitUntil("remplacement") { vm.screen == Screen.PageView(3) && vm.pages[3].id != old.id }
        assertEquals(4, vm.pages.size)
        assertTrue(!vm.pageFile(old).exists())
    }
}
