package it.ron1n.tvos.firetv

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings as SystemSettings
import android.widget.Toast
import it.ron1n.tvos.R
import it.ron1n.tvos.ui.GlassDialog

/** «Forza tasto Home» (ADR 0042): lo stato del servizio di accessibilità e come accenderlo, per configurazione guidata e Impostazioni. */
object HomeKey {

    fun serviceEnabled(context: Context): Boolean {
        val enabled = SystemSettings.Secure.getString(context.contentResolver, SystemSettings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        val me = ComponentName(context, HomeFixService::class.java)
        return enabled.split(':').any { ComponentName.unflattenFromString(it) == me }
    }

    /** Spiega come accendere il servizio, con il comando adb per le TV che non mostrano la pagina Accessibilità. */
    fun showHowTo(activity: Activity) {
        GlassDialog.Builder(activity)
            .setTitle(R.string.set_homefix)
            .setMessage(activity.getString(R.string.homefix_how, "${activity.packageName}/${HomeFixService::class.java.name}"))
            .setPositiveButton(R.string.open_accessibility) { _, _ ->
                HomeFixService.allowStockHome(5_000)
                runCatching { activity.startActivity(Intent(SystemSettings.ACTION_ACCESSIBILITY_SETTINGS)) }
                    .onFailure { Toast.makeText(activity, R.string.accessibility_missing, Toast.LENGTH_LONG).show() }
            }
            .setNegativeButton(android.R.string.ok, null)
            .show()
    }
}
