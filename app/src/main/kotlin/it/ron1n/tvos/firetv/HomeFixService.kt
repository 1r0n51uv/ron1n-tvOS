package it.ron1n.tvos.firetv

// Preso da tvOS-Launcher (1r0n51uv/tvOS-Launcher@3190b16, src/com/techgenius/tvoslauncher/PowerService.java:
// isStockHomeWindow, sendStockHomeBack, la finestra di Impostazioni Fire OS; e present/BootReceiver.java:
// launchHomeImmediately). Del servizio del launcher si tiene solo il fix del tasto Home.

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import it.ron1n.tvos.core.device.DeviceProfile
import it.ron1n.tvos.home.HomeActivity
import it.ron1n.tvos.settings.AppSettings
import org.koin.android.ext.android.inject

/**
 * Su Fire TV il tasto Home apre sempre la home di Amazon. Questo servizio di accessibilità vede
 * aprirsi quella finestra e riporta subito alla nostra home (ADR 0007). Lavora solo su Fire OS e
 * solo se il fix è acceso nelle impostazioni.
 */
class HomeFixService : AccessibilityService() {

    private val profile: DeviceProfile by inject()
    private val settings: AppSettings by inject()
    private val handler = Handler(Looper.getMainLooper())
    private val rules = HomeFixRules()
    private var pending: Runnable? = null

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        if (e == null || e.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        if (!profile.isFireTv || !settings.current.homeFix) return
        val pkg = e.packageName?.toString() ?: return
        cancelPending()
        when (rules.onWindow(pkg, e.className?.toString().orEmpty(), SystemClock.uptimeMillis())) {
            HomeFixRules.Action.NONE -> Unit
            HomeFixRules.Action.NOW -> goHome()
            HomeFixRules.Action.AFTER_SETTLE -> {
                val r = Runnable { pending = null; goHome() }
                pending = r
                handler.postDelayed(r, HomeFixRules.SETTLE_MS)
            }
        }
    }

    private fun cancelPending() {
        pending?.let(handler::removeCallbacks)
        pending = null
    }

    private fun goHome() {
        val pm = getSystemService(PowerManager::class.java)
        if (pm != null && !pm.isInteractive) return
        runCatching {
            startActivity(
                Intent(this, HomeActivity::class.java)
                    .setAction(Intent.ACTION_MAIN)
                    .addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION or
                            Intent.FLAG_ACTIVITY_REORDER_TO_FRONT,
                    ),
            )
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        cancelPending()
        super.onDestroy()
    }

    companion object {
        /** Apre le Impostazioni di Fire OS senza che il fix le chiuda subito. */
        fun allowStockHome(ms: Long) = HomeFixRules.allowUntil(SystemClock.uptimeMillis() + ms)
    }
}

/**
 * Quando rimandare indietro la home di Amazon. Fire OS apre le sue Impostazioni passando da una
 * finestra di `com.amazon.tv.settings`, poi HomeActivity, poi le Impostazioni vere ~300 ms dopo:
 * in quel caso si aspetta un attimo, e la finestra delle Impostazioni annulla l'attesa.
 */
class HomeFixRules {
    enum class Action { NONE, NOW, AFTER_SETTLE }

    private var lastPkg = ""
    private var lastAt = 0L
    private var prevPkg = ""
    private var prevAt = 0L

    fun onWindow(pkg: String, cls: String, now: Long): Action {
        prevPkg = lastPkg
        prevAt = lastAt
        lastPkg = pkg
        lastAt = now
        if (!isStockHomeWindow(pkg, cls)) return Action.NONE
        if (now < allowedUntil) return Action.NONE
        val openingSettings = prevPkg.startsWith("com.amazon.tv.") && "settings" in prevPkg &&
            now - prevAt < SETTINGS_TRAMPOLINE_MS
        return if (openingSettings) Action.AFTER_SETTLE else Action.NOW
    }

    companion object {
        const val AMAZON_HOME = "com.amazon.tv.launcher"
        const val SETTLE_MS = 500L
        const val SETTINGS_TRAMPOLINE_MS = 1500L

        @Volatile private var allowedUntil = 0L
        fun allowUntil(t: Long) { allowedUntil = t }

        /** Solo la finestra HomeActivity: nello stesso pacchetto Amazon tiene anche le Impostazioni. */
        fun isStockHomeWindow(pkg: String, cls: String): Boolean = pkg == AMAZON_HOME && "HomeActivity" in cls
    }
}
