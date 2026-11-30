package fr.scanmobile.data

import android.content.Context
import androidx.core.content.edit

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun loadSmb(): SmbSettings = SmbSettings(
        host = prefs.getString("host", "") ?: "",
        share = prefs.getString("share", "") ?: "",
        folder = prefs.getString("folder", "") ?: "",
        user = prefs.getString("user", "") ?: "",
        password = prefs.getString("password", null)?.let { SecretBox.decrypt(it) } ?: "",
        domain = prefs.getString("domain", "") ?: "",
    )

    fun saveSmb(s: SmbSettings) = prefs.edit {
        putString("host", s.host.trim())
        putString("share", s.share.trim())
        putString("folder", s.folder.trim())
        putString("user", s.user.trim())
        putString("domain", s.domain.trim())
        putString("password", if (s.password.isEmpty()) null else SecretBox.encrypt(s.password))
    }

    var qualityMode: QualityMode
        get() = prefs.getString("mode", null)
            ?.let { name -> QualityMode.entries.firstOrNull { it.name == name } }
            ?: QualityMode.COULEUR
        set(value) = prefs.edit { putString("mode", value.name) }

    /** Sous-dossiers utilisés récemment (le plus récent en premier). */
    var recentFolders: List<String>
        get() = (prefs.getString("recentFolders", "") ?: "").split('\n').filter { it.isNotBlank() }
        set(value) = prefs.edit { putString("recentFolders", value.take(8).joinToString("\n")) }

    fun rememberFolder(folder: String) {
        if (folder.isBlank()) return
        recentFolders = listOf(folder) + recentFolders.filterNot { it.equals(folder, ignoreCase = true) }
    }
}
