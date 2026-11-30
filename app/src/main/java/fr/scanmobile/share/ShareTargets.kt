package fr.scanmobile.share

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.os.Build
import fr.scanmobile.data.OutboxStore
import fr.scanmobile.data.SettingsStore

/** Une appli de partage mémorisée, ex. label « Envoyer vers l'ordinateur », appLabel « Lien avec Windows ». */
data class ShareTarget(val component: ComponentName, val label: String, val appLabel: String)

object ShareTargets {
    const val EXTRA_ITEM_ID = "fr.scanmobile.ITEM_ID"

    /** Nom de l'appli de partage, ou null si elle n'est plus installée. */
    fun describe(context: Context, component: ComponentName): ShareTarget? = runCatching {
        val pm = context.packageManager
        val info = pm.getActivityInfo(component, 0)
        val appLabel = info.applicationInfo.loadLabel(pm).toString()
        val label = info.loadLabel(pm).toString().ifBlank { appLabel }
        ShareTarget(component, label, appLabel)
    }.getOrNull()

    fun icon(context: Context, component: ComponentName): Drawable? =
        runCatching { context.packageManager.getActivityIcon(component) }.getOrNull()
}

/**
 * Android prévient ici quand on choisit une appli dans le menu de partage :
 * on la retient pour proposer ensuite « Envoyer » en un appui, et on note l'envoi dans l'historique.
 */
class ChosenTargetReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val component: ComponentName = (
            if (Build.VERSION.SDK_INT >= 33) {
                intent.getParcelableExtra(Intent.EXTRA_CHOSEN_COMPONENT, ComponentName::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_CHOSEN_COMPONENT)
            }
            ) ?: return
        if (component.packageName == context.packageName) return
        SettingsStore(context).lastTarget = component
        val label = ShareTargets.describe(context, component)?.appLabel ?: component.packageName
        intent.getStringExtra(ShareTargets.EXTRA_ITEM_ID)?.let { OutboxStore(context).markSent(it, label) }
    }
}
