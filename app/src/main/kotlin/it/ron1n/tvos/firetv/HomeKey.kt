package it.ron1n.tvos.firetv

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.widget.Toast
import it.ron1n.tvos.R
import it.ron1n.tvos.ui.GlassDialog

/**
 * Il tasto Home forzato sulla nostra home (Fire TV): il servizio di accessibilità [HomeFixService]. Fire OS spesso non lo mostra fra
 * i servizi di Accessibilità; con il permesso WRITE_SECURE_SETTINGS (si dà una volta via adb) l'app lo accende e lo spegne da sola.
 */
object HomeKey {
    private const val PERM = "android.permission.WRITE_SECURE_SETTINGS"

    private fun me(c: Context) = ComponentName(c, HomeFixService::class.java)

    fun enabled(c: Context): Boolean {
        val list = Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        return list.split(':').any { ComponentName.unflattenFromString(it) == me(c) }
    }

    fun canWrite(c: Context) = c.checkSelfPermission(PERM) == PackageManager.PERMISSION_GRANTED

    /** Accende o spegne il servizio scrivendo l'elenco dei servizi di accessibilità (lascia stare gli altri). */
    fun set(c: Context, on: Boolean): Boolean = runCatching {
        val cr = c.contentResolver
        val mine = me(c).flattenToString()
        val others = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            .split(':').filter { it.isNotBlank() && ComponentName.unflattenFromString(it) != me(c) }
        val list = if (on) others + mine else others
        Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, list.joinToString(":"))
        if (on) Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
        true
    }.getOrDefault(false)

    /**
     * OK sull'interruttore: col permesso lo inverte subito; senza, spiega come darlo (una riga adb, una volta sola) o come accenderlo
     * da Accessibilità. [onChanged] ridisegna chi lo mostra.
     */
    fun toggle(a: Activity, onChanged: () -> Unit) {
        if (canWrite(a)) {
            val on = !enabled(a)
            if (set(a, on)) Toast.makeText(a, if (on) R.string.homefix_now_on else R.string.homefix_now_off, Toast.LENGTH_SHORT).show()
            onChanged()
            return
        }
        GlassDialog.Builder(a)
            .setTitle(R.string.set_homefix)
            .setMessage(a.getString(R.string.homefix_grant, a.packageName, "${a.packageName}/${HomeFixService::class.java.name}"))
            .setPositiveButton(R.string.open_accessibility) { _, _ ->
                runCatching { a.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                    .onFailure { Toast.makeText(a, R.string.accessibility_missing, Toast.LENGTH_LONG).show() }
            }
            .setNegativeButton(android.R.string.ok, null)
            .show()
    }

    /** Sulle TV non Amazon: la scelta dell'app Home predefinita di Android. */
    fun openDefaultHome(a: Activity) {
        runCatching { a.startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }.onFailure { runCatching { a.startActivity(Intent(Settings.ACTION_SETTINGS)) } }
    }
}
