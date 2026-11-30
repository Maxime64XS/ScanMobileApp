package fr.scanmobile.net

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mserref.NtStatus
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2CreateOptions
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.protocol.commons.EnumWithValue
import com.hierynomus.security.bc.BCSecurityProvider
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.share.DiskShare
import fr.scanmobile.data.SmbSettings
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.NoRouteToHostException
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.EnumSet
import java.util.concurrent.TimeUnit

/** Erreur avec un message lisible pour l'utilisateur. */
class SendException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Envoi direct dans le dossier partagé du PC Windows (SMB 2/3), sans passer par le cloud :
 * le fichier apparaît dans l'Explorateur dès la fin du transfert.
 * Toutes les fonctions sont bloquantes : à appeler hors du thread principal.
 */
class SmbUploader(private val port: Int = 445) {

    /** Envoie [pdf] et renvoie le chemin final sur le PC (ex. « Cours\Maths\TD 3.pdf »). */
    fun upload(
        s: SmbSettings,
        pdf: File,
        subFolder: String,
        baseName: String,
        onProgress: (sent: Long, total: Long) -> Unit = { _, _ -> },
    ): String = withShare(s) { share ->
        val dir = joinPath(s.folder, subFolder)
        ensureDirs(share, dir)

        var name = "$baseName.pdf"
        var n = 2
        while (share.fileExists(joinPath(dir, name))) name = "$baseName ($n).pdf".also { n++ }
        val target = joinPath(dir, name)
        val temp = "$target.envoi"

        // On écrit dans un fichier temporaire puis on renomme : le PDF n'apparaît
        // sous son vrai nom qu'une fois complet.
        try {
            share.openFile(
                temp,
                EnumSet.of(AccessMask.GENERIC_WRITE, AccessMask.DELETE),
                EnumSet.of(FileAttributes.FILE_ATTRIBUTE_NORMAL),
                SMB2ShareAccess.ALL,
                SMB2CreateDisposition.FILE_OVERWRITE_IF,
                EnumSet.of(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE),
            ).use { remote ->
                val total = pdf.length()
                remote.outputStream.use { out ->
                    pdf.inputStream().use { input ->
                        val buf = ByteArray(256 * 1024)
                        var sent = 0L
                        while (true) {
                            val r = input.read(buf)
                            if (r < 0) break
                            out.write(buf, 0, r)
                            sent += r
                            onProgress(sent, total)
                        }
                    }
                }
                remote.rename(target)
            }
        } catch (e: Exception) {
            runCatching { if (share.fileExists(temp)) share.rm(temp) }
            throw e
        }
        target
    }

    /** Liste les sous-dossiers existants (pour proposer un rangement). */
    fun listFolders(s: SmbSettings, subFolder: String = ""): List<String> = withShare(s) { share ->
        val dir = joinPath(s.folder, subFolder)
        if (dir.isNotEmpty() && !share.folderExists(dir)) return@withShare emptyList()
        share.list(dir)
            .filter {
                it.fileName != "." && it.fileName != ".." && !it.fileName.startsWith(".") &&
                    EnumWithValue.EnumUtils.isSet(it.fileAttributes, FileAttributes.FILE_ATTRIBUTE_DIRECTORY) &&
                    !EnumWithValue.EnumUtils.isSet(it.fileAttributes, FileAttributes.FILE_ATTRIBUTE_HIDDEN)
            }
            .map { it.fileName }
            .sortedBy { it.lowercase() }
    }

    /** Vérifie la connexion ET le droit d'écriture (crée puis supprime un petit fichier). */
    fun test(s: SmbSettings): String = withShare(s) { share ->
        val dir = joinPath(s.folder, "")
        ensureDirs(share, dir)
        val probe = joinPath(dir, ".scanmobile-test")
        share.openFile(
            probe,
            EnumSet.of(AccessMask.GENERIC_WRITE, AccessMask.DELETE),
            EnumSet.of(FileAttributes.FILE_ATTRIBUTE_NORMAL),
            SMB2ShareAccess.ALL,
            SMB2CreateDisposition.FILE_OVERWRITE_IF,
            EnumSet.of(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE),
        ).use { it.outputStream.use { o -> o.write("ok".toByteArray()) } }
        share.rm(probe)
        "\\\\${s.host.trim()}\\${s.share.trim()}" + if (dir.isEmpty()) "" else "\\$dir"
    }

    private fun <T> withShare(s: SmbSettings, block: (DiskShare) -> T): T {
        val host = s.host.trim()
        if (host.isEmpty()) throw SendException("Adresse du PC non configurée (Réglages).")
        try {
            // Test rapide : si le PC est éteint ou ailleurs, on le sait en 4 s au lieu d'attendre longtemps.
            Socket().use { it.connect(InetSocketAddress(host, port), 4000) }

            val config = SmbConfig.builder()
                .withSecurityProvider(BCSecurityProvider())
                // Chiffre les échanges (SMB 3) dès que le PC le permet : Windows 10/11 le gère
                .withEncryptData(true)
                .withTimeout(30, TimeUnit.SECONDS)
                .withSoTimeout(30, TimeUnit.SECONDS)
                .build()
            SMBClient(config).use { client ->
                client.connect(host, port).use { connection ->
                    val (domain, user) = splitUser(s.user.trim(), s.domain.trim())
                    val session = connection.authenticate(AuthenticationContext(user, s.password.toCharArray(), domain))
                    try {
                        val share = session.connectShare(s.share.trim()) as? DiskShare
                            ?: throw SendException("« ${s.share} » n'est pas un dossier partagé.")
                        return share.use(block)
                    } finally {
                        runCatching { session.close() }
                    }
                }
            }
        } catch (e: SendException) {
            throw e
        } catch (e: Exception) {
            throw SendException(explain(e), e)
        }
    }

    companion object {
        /** Assemble un chemin Windows en nettoyant les / et \ superflus. */
        fun joinPath(vararg parts: String): String = parts
            .flatMap { it.replace('/', '\\').split('\\') }
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "." && it != ".." }
            .joinToString("\\")

        /** « PC\Maxime » ou « Maxime » + domaine optionnel. */
        fun splitUser(user: String, domain: String): Pair<String?, String> {
            val i = user.indexOf('\\')
            return if (i > 0) user.substring(0, i) to user.substring(i + 1)
            else domain.ifBlank { null } to user
        }

        private fun ensureDirs(share: DiskShare, path: String) {
            if (path.isEmpty()) return
            var current = ""
            for (part in path.split('\\')) {
                current = if (current.isEmpty()) part else "$current\\$part"
                if (!share.folderExists(current)) share.mkdir(current)
            }
        }

        fun explain(e: Throwable): String {
            var t: Throwable? = e
            while (t != null) {
                when (t) {
                    is SendException -> return t.message ?: "Erreur"
                    is UnknownHostException -> return "Adresse du PC introuvable. Mets plutôt son adresse IP (ex. 192.168.1.20)."
                    is SocketTimeoutException, is ConnectException, is NoRouteToHostException ->
                        return "PC injoignable. Vérifie qu'il est allumé, sur le même Wi-Fi, et que le partage de fichiers est activé (réseau « Privé »)."
                    is SMBApiException -> return when (t.status) {
                        NtStatus.STATUS_LOGON_FAILURE -> "Identifiant ou mot de passe refusé par le PC."
                        NtStatus.STATUS_ACCOUNT_DISABLED, NtStatus.STATUS_LOGON_TYPE_NOT_GRANTED ->
                            "Compte refusé par le PC : il faut un compte Windows activé, AVEC mot de passe."
                        NtStatus.STATUS_PASSWORD_EXPIRED -> "Mot de passe Windows expiré."
                        NtStatus.STATUS_BAD_NETWORK_NAME -> "Partage introuvable : vérifie le nom du dossier partagé."
                        NtStatus.STATUS_ACCESS_DENIED -> "Accès refusé : donne le droit « Modifier » à ton compte sur le partage."
                        NtStatus.STATUS_OBJECT_PATH_NOT_FOUND, NtStatus.STATUS_OBJECT_NAME_NOT_FOUND -> "Dossier introuvable sur le PC."
                        NtStatus.STATUS_OBJECT_NAME_INVALID -> "Nom de fichier ou de dossier invalide."
                        NtStatus.STATUS_DISK_FULL -> "Disque du PC plein."
                        else -> "Erreur du PC : ${t.status}"
                    }
                    is IOException -> if (t.cause == null) return "Connexion interrompue : ${t.message}"
                }
                t = t.cause
            }
            return e.message ?: e.javaClass.simpleName
        }
    }
}
