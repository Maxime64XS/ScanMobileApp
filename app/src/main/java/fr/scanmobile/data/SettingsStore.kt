package fr.scanmobile.data

import android.content.ComponentName
import android.content.Context
import androidx.core.content.edit

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var qualityMode: QualityMode
        get() = prefs.getString("mode", null)
            ?.let { name -> QualityMode.entries.firstOrNull { it.name == name } }
            ?: QualityMode.COULEUR
        set(value) = prefs.edit { putString("mode", value.name) }

    /** Filtre appliqué aux nouvelles pages scannées (le dernier choisi). */
    var defaultFilter: PageFilter
        get() = prefs.getString("filter", null)
            ?.let { name -> PageFilter.entries.firstOrNull { it.name == name } }
            ?: PageFilter.AMELIORE
        set(value) = prefs.edit { putString("filter", value.name) }

    /** Scanner maison : photo prise toute seule quand la feuille est stable. */
    var autoCapture: Boolean
        get() = prefs.getBoolean("autoCapture", false)
        set(value) = prefs.edit { putBoolean("autoCapture", value) }

    /** Dernière appli choisie dans le menu de partage (proposée ensuite en un appui). */
    var lastTarget: ComponentName?
        get() = prefs.getString("lastTarget", null)?.let { ComponentName.unflattenFromString(it) }
        set(value) = prefs.edit { putString("lastTarget", value?.flattenToString()) }
}
