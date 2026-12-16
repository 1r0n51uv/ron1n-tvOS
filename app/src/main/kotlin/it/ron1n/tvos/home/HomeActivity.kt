package it.ron1n.tvos.home

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.window.OnBackInvokedDispatcher
import android.widget.TextView
import it.ron1n.tvos.AppLocale
import it.ron1n.tvos.BuildConfig
import it.ron1n.tvos.R
import it.ron1n.tvos.core.device.DeviceProfile
import it.ron1n.tvos.core.log.RotatingLog
import it.ron1n.tvos.update.AppUpdater
import it.ron1n.tvos.update.Release
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/** La home (ADR 0008). In Fase 0 è vuota: orologio, versione e TV su cui gira. */
class HomeActivity : Activity() {

    private val scope = MainScope()
    private val log: RotatingLog by inject()
    private val profile: DeviceProfile by inject()
    private val updater: AppUpdater by inject()
    private var updateChecked = false

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_home)
        findViewById<TextView>(R.id.device).text = getString(
            R.string.home_device, profile.type.label, profile.model, BuildConfig.VERSION_NAME,
        )
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { }
        }
        log.i(TAG, "home aperta")
    }

    override fun onResume() {
        super.onResume()
        if (!updateChecked) {
            updateChecked = true
            scope.launch { updater.check()?.let(::offerUpdate) }
        }
    }

    private fun offerUpdate(release: Release) {
        if (isFinishing) return
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.update_title, release.version))
            .setMessage(release.notes.ifBlank { getString(R.string.update_no_notes) })
            .setPositiveButton(R.string.update_install) { _, _ ->
                scope.launch {
                    runCatching { updater.downloadAndInstall(release) }
                        .onFailure { log.e(TAG, "aggiornamento fallito", it) }
                }
            }
            .setNegativeButton(R.string.update_later, null)
            .show()
    }

    // La home non si chiude col tasto Indietro.
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = Unit

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object { const val TAG = "Home" }
}
