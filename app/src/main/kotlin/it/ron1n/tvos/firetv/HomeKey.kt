package it.ron1n.tvos.firetv

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings as SystemSettings
import android.widget.Toast
import it.ron1n.tvos.R
import it.ron1n.tvos.core.device.DeviceProfile
import it.ron1n.tvos.ui.GlassDialog
import org.koin.core.context.GlobalContext

/** «Forza tasto Home» (ADR 0042, 0055): lo stato del servizio di accessibilità e come accenderlo, per configurazione guidata e Impostazioni. */
object HomeKey {

    fun component(context: Context) = ComponentName(context, HomeFixService::class.java)

    /** Il servizio è nell'elenco di quelli accesi in Accessibilità. */
    fun listed(context: Context): Boolean = ServiceList.has(
        SystemSettings.Secure.getString(context.contentResolver, SystemSettings.Secure.ENABLED_ACCESSIBILITY_SERVICES),
        component(context).flattenToString(),
    )

    /** Il servizio è acceso e il sistema lo ha davvero avviato. */
    fun working(context: Context): Boolean = HomeFixService.connected && listed(context)

    /** Accende il servizio da sola se l'app ha il permesso, altrimenti spiega come fare. [changed] quando lo stato può essere cambiato. */
    fun turnOn(activity: Activity, changed: () -> Unit) {
        if (!GlobalContext.get().get<HomeKeeper>().turnOn()) { showHowTo(activity); return }
        activity.window.decorView.postDelayed({ if (!activity.isFinishing && !activity.isDestroyed) changed() }, 2_500)
    }

    /** Il comando adb che dà il permesso una volta per tutte. La pagina Accessibilità si offre solo fuori da Fire TV, che lì non mostra il servizio. */
    fun showHowTo(activity: Activity) {
        val fire = GlobalContext.get().get<DeviceProfile>().isFireTv
        GlassDialog.Builder(activity)
            .setTitle(R.string.set_homefix)
            .setMessage(activity.getString(if (fire) R.string.homefix_how_fire else R.string.homefix_how, activity.packageName))
            .apply {
                if (!fire) setPositiveButton(R.string.open_accessibility) { _, _ ->
                    HomeFixService.allowStockHome(5_000)
                    runCatching { activity.startActivity(Intent(SystemSettings.ACTION_ACCESSIBILITY_SETTINGS)) }
                        .onFailure { Toast.makeText(activity, R.string.accessibility_missing, Toast.LENGTH_LONG).show() }
                }
            }
            .setNegativeButton(android.R.string.ok, null)
            .show()
    }
}
