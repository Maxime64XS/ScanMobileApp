package fr.scanmobile

import fr.scanmobile.data.SmbSettings
import fr.scanmobile.net.SendException
import fr.scanmobile.net.SmbUploader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Test d'intégration contre un vrai serveur SMB (Samba).
 * Ignoré sauf si SMB_TEST_HOST est défini, ex. :
 * SMB_TEST_HOST=127.0.0.1 SMB_TEST_SHARE=Scans SMB_TEST_USER=test SMB_TEST_PASSWORD=... SMB_TEST_DIR=/srv/scans
 */
class SmbUploaderTest {
    private val host = System.getenv("SMB_TEST_HOST")
    private val dir = System.getenv("SMB_TEST_DIR")?.let { File(it) }
    private val port = System.getenv("SMB_TEST_PORT")?.toInt() ?: 445

    private fun settings(password: String = System.getenv("SMB_TEST_PASSWORD") ?: "") = SmbSettings(
        host = host ?: "",
        share = System.getenv("SMB_TEST_SHARE") ?: "Scans",
        folder = "Cours",
        user = System.getenv("SMB_TEST_USER") ?: "",
        password = password,
    )

    @Test
    fun uploadsIntoSubfolderAndAvoidsOverwrite() {
        assumeTrue(host != null)
        val up = SmbUploader(port)
        val pdf = File.createTempFile("scan", ".pdf").apply { writeBytes(ByteArray(3_000_000) { (it % 251).toByte() }) }

        println("test: " + up.test(settings()))

        val start = System.nanoTime()
        val p1 = up.upload(settings(), pdf, "Maths/TD", "Suites – é")
        println("upload 3 Mo : ${(System.nanoTime() - start) / 1_000_000} ms → $p1")
        val p2 = up.upload(settings(), pdf, "Maths/TD", "Suites – é")
        assertEquals("Cours\\Maths\\TD\\Suites – é.pdf", p1)
        assertEquals("Cours\\Maths\\TD\\Suites – é (2).pdf", p2)

        if (dir != null) {
            // (recherche par préfixe : la JVM de test peut ne pas être en UTF-8 pour les noms de fichiers)
            val files = File(dir, "Cours/Maths/TD").listFiles()!!
            assertEquals(2, files.size)
            val f = files.first { it.name.startsWith("Suites") && !it.name.contains("(2)") }
            assertTrue(pdf.readBytes().contentEquals(f.readBytes()))
            assertTrue(files.none { it.name.endsWith(".envoi") })
        }

        val folders = up.listFolders(settings())
        assertEquals(listOf("Maths"), folders)
    }

    @Test
    fun wrongPasswordGivesClearMessage() {
        assumeTrue(host != null)
        try {
            SmbUploader(port).test(settings(password = "mauvais"))
            throw AssertionError("aurait dû échouer")
        } catch (e: SendException) {
            println(e.message)
            assertTrue(e.message!!.contains("mot de passe"))
        }
    }

    @Test
    fun unreachablePcFailsFast() {
        assumeTrue(host != null)
        val start = System.currentTimeMillis()
        try {
            // Port fermé : refus immédiat
            SmbUploader(1).test(settings())
            throw AssertionError("aurait dû échouer")
        } catch (e: SendException) {
            println(e.message)
            assertTrue(e.message!!.contains("injoignable"))
        }
        assertTrue(System.currentTimeMillis() - start < 6000)
    }
}
