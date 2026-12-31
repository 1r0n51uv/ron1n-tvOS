package it.ron1n.tvos.firetv

import android.Manifest
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings as SystemSettings
import it.ron1n.tvos.core.log.RotatingLog
import it.ron1n.tvos.settings.AppSettings
import org.koin.android.ext.android.inject

/**
 * Tiene acceso il servizio del tasto Home (ADR 0055): se sparisce dall'elenco di Accessibilità, o resta nell'elenco ma il
 * sistema non lo avvia, lo rimette. Serve WRITE_SECURE_SETTINGS, che si dà una volta sola via adb; senza, lo scrive solo nel log.
 */
class HomeKeeper(private val context: Context, private val settings: AppSettings, private val log: RotatingLog) {

    private val handler = Handler(Looper.getMainLooper())
    private val limit = RestoreLimit()
    private val check = Runnable { restore() }
    private var lastProblem = ""

    /** L'app può riaccendere il servizio da sola. */
    val allowed: Boolean
        get() = context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    fun start() {
        context.contentResolver.registerContentObserver(
            SystemSettings.Secure.getUriFor(SystemSettings.Secure.ENABLED_ACCESSIBILITY_SERVICES), false,
            object : ContentObserver(handler) {
                override fun onChange(selfChange: Boolean) = checkSoon()
            },
        )
        HomeKeeperJob.schedule(context)
        checkSoon()
    }

    /** Controlla tra poco: all'avvio il sistema ci mette qualche secondo a collegare il servizio. */
    fun checkSoon() {
        handler.removeCallbacks(check)
        handler.postDelayed(check, if (HomeKey.listed(context)) CONNECT_MS else LOST_MS)
    }

    /** Riaccende il servizio adesso, su richiesta dalle Impostazioni o dalla configurazione guidata. Falso se manca il permesso. */
    fun turnOn(): Boolean {
        if (!allowed) return false
        return HomeKey.working(context) || write("richiesto")
    }

    private fun restore() {
        if (!settings.current.forceHome || HomeKey.working(context)) { lastProblem = ""; return }
        val problem = if (HomeKey.listed(context)) "nell'elenco ma non avviato" else "non è nell'elenco di Accessibilità"
        if (!allowed) {
            if (problem != lastProblem) log.w(TAG, "servizio $problem, manca WRITE_SECURE_SETTINGS")
            lastProblem = problem
            return
        }
        // Un'altra app che riscrive l'elenco non deve far partire un tira e molla senza fine.
        if (!limit.tryAt(SystemClock.elapsedRealtime())) {
            log.w(TAG, "servizio $problem, troppi tentativi: riprovo tra dieci minuti")
            handler.postDelayed(check, RETRY_MS)
            return
        }
        write(problem)
    }

    /** Se il servizio è nell'elenco ma non lavora prima lo toglie, e lo rimette dopo un attimo: il sistema deve vedere due modifiche distinte. */
    private fun write(why: String): Boolean = runCatching {
        if (HomeKey.listed(context)) {
            put(ServiceList.without(current(), me))
            handler.removeCallbacks(putBack)
            handler.postDelayed(putBack, REBIND_MS)
        } else add()
        log.i(TAG, "servizio riacceso ($why)")
    }.onFailure { log.w(TAG, "servizio non riacceso ($why): ${it.message}") }.isSuccess

    private val me get() = HomeKey.component(context).flattenToString()
    private val putBack = Runnable { runCatching { add() }.onFailure { log.w(TAG, "servizio non rimesso: ${it.message}") } }

    private fun add() {
        put(ServiceList.with(current(), me))
        SystemSettings.Secure.putInt(context.contentResolver, SystemSettings.Secure.ACCESSIBILITY_ENABLED, 1)
    }

    private fun current(): String? = SystemSettings.Secure.getString(context.contentResolver, SystemSettings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
    private fun put(list: String) = SystemSettings.Secure.putString(context.contentResolver, SystemSettings.Secure.ENABLED_ACCESSIBILITY_SERVICES, list)

    private companion object {
        const val TAG = "TastoHome"
        const val CONNECT_MS = 10_000L
        /** Più lungo di [REBIND_MS]: il controllo non deve scattare mentre il servizio è tolto apposta. */
        const val LOST_MS = 1_500L
        const val REBIND_MS = 700L
        const val RETRY_MS = 10 * 60_000L
    }
}

/** L'elenco `enabled_accessibility_services`: componenti separati da «:». Gli altri servizi non si toccano. */
object ServiceList {
    fun without(list: String?, me: String): String = items(list).filterNot { same(it, me) }.joinToString(":")
    fun with(list: String?, me: String): String = (items(list).filterNot { same(it, me) } + me).joinToString(":")
    fun has(list: String?, me: String): Boolean = items(list).any { same(it, me) }

    private fun items(list: String?) = list.orEmpty().split(':').filter { it.isNotBlank() && it != "null" }

    /** Il sistema accetta anche la forma breve, `pacchetto/.Classe`. */
    private fun same(a: String, b: String) = full(a) == full(b)
    private fun full(s: String): String {
        val pkg = s.substringBefore('/')
        val cls = s.substringAfter('/', "")
        return if (cls.startsWith(".")) "$pkg/$pkg$cls" else s
    }
}

/** Al più [max] tentativi ogni [windowMs]. */
class RestoreLimit(private val max: Int = 4, private val windowMs: Long = 10 * 60_000L) {
    private val times = ArrayDeque<Long>()
    fun tryAt(now: Long): Boolean {
        while (times.isNotEmpty() && now - times.first() >= windowMs) times.removeFirst()
        if (times.size >= max) return false
        times.addLast(now)
        return true
    }
}

/** All'accensione della TV e dopo un aggiornamento l'app si avvia quel tanto che basta: il controllo parte da `Ron1nApp`. */
class HomeKeeperReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Unit
}

/**
 * L'elenco può essere svuotato mentre l'app è chiusa per poca memoria, e allora nessuno se ne accorge: questo lavoro la fa
 * ripartire quando l'elenco cambia. Vale per una modifica sola, quindi si rimette ogni volta.
 */
class HomeKeeperJob : JobService() {
    private val keeper: HomeKeeper by inject()
    private val handler = Handler(Looper.getMainLooper())

    override fun onStartJob(params: JobParameters): Boolean {
        schedule(this)
        keeper.checkSoon()
        // Il processo resta vivo il tempo del controllo.
        handler.postDelayed({ jobFinished(params, false) }, KEEP_MS)
        return true
    }

    override fun onStopJob(params: JobParameters) = false

    companion object {
        private const val ID = 5501
        private const val KEEP_MS = 15_000L

        fun schedule(context: Context) {
            val uri = SystemSettings.Secure.getUriFor(SystemSettings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            val job = JobInfo.Builder(ID, ComponentName(context, HomeKeeperJob::class.java))
                .addTriggerContentUri(JobInfo.TriggerContentUri(uri, 0))
                .setTriggerContentUpdateDelay(1_000)
                .setTriggerContentMaxDelay(5_000)
                .build()
            runCatching { context.getSystemService(JobScheduler::class.java)?.schedule(job) }
        }
    }
}
