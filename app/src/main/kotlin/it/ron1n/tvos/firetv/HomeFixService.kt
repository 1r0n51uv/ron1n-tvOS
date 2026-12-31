package it.ron1n.tvos.firetv

// Preso da tvOS-Launcher (1r0n51uv/tvOS-Launcher@3190b16, src/com/techgenius/tvoslauncher/PowerService.java:
// isStockHomeWindow, sendStockHomeBack, la finestra di Impostazioni Fire OS; e present/BootReceiver.java:
// launchHomeImmediately). Del servizio del launcher si tiene solo il fix del tasto Home.

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import it.ron1n.tvos.core.log.RotatingLog
import it.ron1n.tvos.home.HomeActivity
import it.ron1n.tvos.settings.AppSettings
import org.koin.android.ext.android.inject

/**
 * «Forza tasto Home»: quando il tasto Home apre la home di sistema (Amazon su Fire TV, Google TV, Android TV)
 * questo servizio di accessibilità vede aprirsi quella finestra e riporta subito alla nostra home
 * (ADR 0007, 0041, 0042). Lavora se il servizio è acceso in Accessibilità e l'opzione `forceHome` è accesa.
 */
class HomeFixService : AccessibilityService() {

    private val settings: AppSettings by inject()
    private val handler = Handler(Looper.getMainLooper())
    private val rules = HomeFixRules()
    private var pending: Runnable? = null
    private val log: RotatingLog by inject()
    private val watch = HomeWatch()
    private val watchTick = Runnable { lookFront() }

    /** Chi è davanti si chiede fuori dal thread principale: se quell'app è lenta la risposta può tardare secondi. */
    private var frontThread: HandlerThread? = null
    private var front: Handler? = null

    /** Android avvisa così di ogni pressione di Home, anche quando la home di sistema è già davanti. */
    private val homeKey = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.getStringExtra("reason") != "homekey") return
            log.i(TAG, "premuto Home")
            startWatch(byKey = true)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        connected = true
        rules.stockHomes = runCatching { stockHomes() }.getOrDefault(emptySet())
        if (frontThread != null) return
        frontThread = HandlerThread("ron1n-home").apply { start(); front = Handler(looper) }
        registerHomeKey()
        instance = this
        log.i(TAG, "servizio collegato")
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    private fun registerHomeKey() {
        @Suppress("DEPRECATION") val filter = IntentFilter(Intent.ACTION_CLOSE_SYSTEM_DIALOGS)
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(homeKey, filter, Context.RECEIVER_NOT_EXPORTED) else registerReceiver(homeKey, filter)
        }.onFailure { log.w(TAG, "pressioni di Home non disponibili: ${it.message}") }
    }

    private fun startWatch(byKey: Boolean) {
        if (!settings.current.forceHome || rules.allowed(SystemClock.uptimeMillis())) return
        watch.start(SystemClock.uptimeMillis(), byKey)
        handler.removeCallbacks(watchTick)
        handler.postDelayed(watchTick, HomeWatch.FIRST_MS)
    }

    private fun lookFront() {
        front?.post {
            val pkg = runCatching { rootInActiveWindow?.packageName?.toString() }.getOrNull()
            handler.post { onFront(pkg) }
        }
    }

    private fun onFront(pkg: String?) {
        val now = SystemClock.uptimeMillis()
        if (rules.allowed(now)) watch.stop()
        when (watch.step(frontOf(pkg), rules.onOtherScreen(pkg), now)) {
            HomeWatch.Step.STOP -> return
            HomeWatch.Step.WAIT -> Unit
            HomeWatch.Step.GO -> { log.i(TAG, "davanti c'è ancora $pkg: torno alla home"); goHome() }
        }
        handler.removeCallbacks(watchTick)
        handler.postDelayed(watchTick, HomeWatch.EVERY_MS)
    }

    private fun frontOf(pkg: String?): HomeWatch.Front = when {
        pkg == null -> HomeWatch.Front.UNKNOWN
        pkg == packageName -> HomeWatch.Front.OURS
        rules.isStockPackage(pkg) -> HomeWatch.Front.STOCK
        else -> HomeWatch.Front.OTHER
    }

    /** Le home di sistema installate (chi risponde a MAIN + HOME), tranne la nostra e la home di ripiego di Impostazioni. */
    private fun stockHomes(): Set<String> {
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return packageManager.queryIntentActivities(i, PackageManager.MATCH_DEFAULT_ONLY)
            .mapNotNull { it.activityInfo }
            .filter { HomeFixRules.isCandidateHome(it.packageName, packageName) }
            .map { "${it.packageName}/${it.name}" }
            .toSet()
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        if (e == null || e.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        if (!settings.current.forceHome) return
        val pkg = e.packageName?.toString() ?: return
        val cls = e.className?.toString().orEmpty()
        // Un pannello della stessa home di sistema non annulla il ritorno già deciso.
        if (HomeFixRules.isSettings(pkg, cls) || !rules.isStockPackage(pkg)) cancelPending()
        if (HomeFixRules.isSettings(pkg, cls)) watch.stop()
        val action = rules.onWindow(pkg, cls, SystemClock.uptimeMillis())
        if (rules.isStockPackage(pkg)) log.i(TAG, "finestra $pkg/$cls: $action")
        when (action) {
            HomeFixRules.Action.NONE -> Unit
            HomeFixRules.Action.NOW -> { watch.wentHome(SystemClock.uptimeMillis()); goHome() }
            HomeFixRules.Action.AFTER_SETTLE -> {
                val r = Runnable { pending = null; goHome() }
                cancelPending()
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
        }.onFailure { log.w(TAG, "home non aperta: ${it.message}") }
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        connected = false
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        connected = false
        if (instance === this) instance = null
        cancelPending()
        watch.stop()
        handler.removeCallbacks(watchTick)
        runCatching { unregisterReceiver(homeKey) }
        frontThread?.quitSafely()
        frontThread = null
        front = null
        super.onDestroy()
    }

    companion object {
        /** Il sistema ha avviato il servizio: essere nell'elenco di Accessibilità non basta (ADR 0055). */
        @Volatile var connected = false
            private set

        private const val TAG = "TastoHome"

        /** Il servizio acceso, nello stesso processo dell'app. Si azzera in onDestroy. */
        @SuppressLint("StaticFieldLeak")
        private var instance: HomeFixService? = null

        /** ron1n tvOS non ha più schermate davanti: se al suo posto compare la home di sistema, si torna qui. */
        fun appLeft() { instance?.startWatch(byKey = false) }

        /** Apre le Impostazioni di Fire OS senza che il fix le chiuda subito. */
        fun allowStockHome(ms: Long) = HomeFixRules.allowUntil(SystemClock.uptimeMillis() + ms)
    }
}

/**
 * Quando rimandare indietro la home di sistema. Fire OS apre le sue Impostazioni passando da una
 * finestra di `com.amazon.tv.settings`, poi HomeActivity, poi le Impostazioni vere ~300 ms dopo:
 * in quel caso si aspetta un attimo, e la finestra delle Impostazioni annulla l'attesa.
 */
class HomeFixRules {
    enum class Action { NONE, NOW, AFTER_SETTLE }

    private var lastPkg = ""
    private var lastCls = ""
    private var lastAt = 0L
    private var prevPkg = ""
    private var prevAt = 0L

    /** Le activity HOME di sistema trovate sul dispositivo, come `pacchetto/classe`. */
    var stockHomes: Set<String> = emptySet()

    /** Se la finestra è una home di sistema: quella di Amazon, una di [stockHomes] o la schermata principale di un launcher Google noto. */
    fun isStockHome(pkg: String, cls: String): Boolean =
        isStockHomeWindow(pkg, cls) || "$pkg/$cls" in stockHomes ||
            (pkg in GOOGLE_HOMES && (cls.endsWith("HomeActivity") || cls.endsWith("MainActivity")))

    /** Un'app che fa da home di sistema, qualunque schermata mostri. */
    fun isStockPackage(pkg: String): Boolean = pkg == AMAZON_HOME || pkg in GOOGLE_HOMES || stockHomes.any { it.substringBefore('/') == pkg }

    /** L'ultima finestra vista è di [pkg] e non è la sua home: per esempio le Impostazioni di Fire OS. */
    fun onOtherScreen(pkg: String?): Boolean = pkg != null && lastPkg == pkg && !isStockHome(pkg, lastCls)

    /** Si è chiesto di lasciar passare la home di sistema ([allowUntil]). */
    fun allowed(now: Long): Boolean = now < allowedUntil

    fun onWindow(pkg: String, cls: String, now: Long): Action {
        prevPkg = lastPkg
        prevAt = lastAt
        lastPkg = pkg
        lastCls = cls
        lastAt = now
        if (!isStockHome(pkg, cls)) return Action.NONE
        if (now < allowedUntil) return Action.NONE
        val openingSettings = prevPkg.startsWith("com.amazon.tv.") && "settings" in prevPkg &&
            now - prevAt < SETTINGS_TRAMPOLINE_MS
        return if (openingSettings) Action.AFTER_SETTLE else Action.NOW
    }

    companion object {
        const val AMAZON_HOME = "com.amazon.tv.launcher"
        const val SETTLE_MS = 500L
        const val SETTINGS_TRAMPOLINE_MS = 1500L

        /** Google TV (launcherx), Android TV (tvlauncher) e il vecchio leanback launcher. */
        val GOOGLE_HOMES = setOf(
            "com.google.android.apps.tv.launcherx",
            "com.google.android.tvlauncher",
            "com.google.android.leanbacklauncher",
        )

        /** Una home installata da rimandare indietro: non la nostra, non il selettore di Android, non la home di ripiego di Impostazioni. */
        fun isCandidateHome(pkg: String, self: String): Boolean =
            pkg != self && pkg != "android" && "settings" !in pkg

        @Volatile private var allowedUntil = 0L
        fun allowUntil(t: Long) { allowedUntil = t }

        fun isSettings(pkg: String, cls: String): Boolean = "settings" in pkg || "Settings" in cls

        /** Solo la finestra HomeActivity: nello stesso pacchetto Amazon tiene anche le Impostazioni. */
        fun isStockHomeWindow(pkg: String, cls: String): Boolean = pkg == AMAZON_HOME && "HomeActivity" in cls
    }
}
