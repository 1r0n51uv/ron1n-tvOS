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
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings as SystemSettings
import it.ron1n.tvos.core.device.DeviceProfile
import it.ron1n.tvos.core.log.RotatingLog
import it.ron1n.tvos.homepanel.HomePanelLink
import it.ron1n.tvos.settings.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.inject
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Tiene acceso il Debug ADB (ADR 0057), con cui Home Assistant vede la TV e le manda un titolo. Solo con il pannello di casa
 * collegato e l'opzione accesa; serve WRITE_SECURE_SETTINGS, come per [HomeKeeper].
 */
class AdbKeeper(
    private val context: Context,
    private val settings: AppSettings,
    private val panel: HomePanelLink,
    private val profile: DeviceProfile,
    private val log: RotatingLog,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val limit = RestoreLimit()
    private var check: Job? = null
    private var warned = false

    val allowed: Boolean
        get() = context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    private val wanted get() = settings.current.keepAdb && panel.address != null

    fun start() {
        context.contentResolver.registerContentObserver(
            SystemSettings.Global.getUriFor(SystemSettings.Global.ADB_ENABLED), false,
            object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) = checkSoon()
            },
        )
        // Accesa la TV, in primo piano può esserci un HDMI e non la nostra home.
        context.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) = checkSoon()
        }, IntentFilter(Intent.ACTION_SCREEN_ON))
        AdbKeeperJob.schedule(context)
        checkSoon()
    }

    /** Controlla tra un attimo; più richieste vicine valgono per una. */
    fun checkSoon() {
        if (!wanted) return
        check?.cancel()
        check = scope.launch { delay(SETTLE_MS); restore() }
    }

    private suspend fun restore() {
        if (!wanted) return
        // Solo sulla Fire TV il Debug ADB ascolta sempre sulla rete: altrove può essere acceso solo via USB.
        val step = AdbRule.step(enabled(), if (profile.isFireTv) listening() else null)
        if (step == AdbRule.Step.NONE) { warned = false; return }
        if (!allowed) {
            if (!warned) log.w(TAG, "Debug ADB spento, manca WRITE_SECURE_SETTINGS")
            warned = true
            return
        }
        // Se la TV lo rispegne ogni volta non deve partire un tira e molla senza fine.
        if (!limit.tryAt(SystemClock.elapsedRealtime())) {
            log.w(TAG, "Debug ADB ancora spento, troppi tentativi: riprovo tra dieci minuti")
            delay(RETRY_MS)
            return restore()
        }
        // Ogni modifica fa ripartire il controllo e cancella questo: a metà strada il Debug ADB resterebbe spento.
        withContext(NonCancellable) {
            runCatching {
                if (step == AdbRule.Step.RESTART) { put(false); delay(REBIND_MS) }
                put(true)
            }.onSuccess { log.i(TAG, if (step == AdbRule.Step.RESTART) "Debug ADB acceso ma muto: riavviato" else "Debug ADB riacceso") }
                .onFailure { log.w(TAG, "Debug ADB non riacceso: ${it.message}") }
        }
    }

    private fun enabled() = SystemSettings.Global.getInt(context.contentResolver, SystemSettings.Global.ADB_ENABLED, 0) == 1

    private fun put(on: Boolean) {
        // Con le Opzioni sviluppatore spente la TV spegnerebbe di nuovo anche il Debug ADB.
        if (on) SystemSettings.Global.putInt(context.contentResolver, SystemSettings.Global.DEVELOPMENT_SETTINGS_ENABLED, 1)
        SystemSettings.Global.putInt(context.contentResolver, SystemSettings.Global.ADB_ENABLED, if (on) 1 else 0)
    }

    /** Se qualcuno risponde sulla porta di ADB. Falso solo per un rifiuto netto; null se non si sa. */
    private suspend fun listening(): Boolean? = withContext(Dispatchers.IO) {
        try {
            Socket().use { it.connect(InetSocketAddress(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)), PORT), 1_000) }
            true
        } catch (e: java.net.ConnectException) {
            if (e.message.orEmpty().contains("ECONNREFUSED")) false else null
        } catch (e: Exception) {
            null
        }
    }

    private companion object {
        const val TAG = "DebugADB"
        const val PORT = 5555
        /** Acceso da poco, ADB ci mette qualche secondo ad ascoltare. */
        const val SETTLE_MS = 5_000L
        const val REBIND_MS = 1_000L
        const val RETRY_MS = 10 * 60_000L
    }
}

/** Cosa fare del Debug ADB. */
object AdbRule {
    enum class Step { NONE, TURN_ON, RESTART }

    /** [listening]: se risponde sulla rete; null quando non si sa, e allora ci si fida dell'impostazione. */
    fun step(enabled: Boolean, listening: Boolean?): Step = when {
        !enabled -> Step.TURN_ON
        listening == false -> Step.RESTART
        else -> Step.NONE
    }
}

/** La TV può spegnere il Debug ADB mentre l'app è chiusa: questo lavoro la fa ripartire, come [HomeKeeperJob]. */
class AdbKeeperJob : JobService() {
    private val keeper: AdbKeeper by inject()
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
        private const val ID = 5701
        private const val KEEP_MS = 15_000L

        fun schedule(context: Context) {
            val uri = SystemSettings.Global.getUriFor(SystemSettings.Global.ADB_ENABLED)
            val job = JobInfo.Builder(ID, ComponentName(context, AdbKeeperJob::class.java))
                .addTriggerContentUri(JobInfo.TriggerContentUri(uri, 0))
                .setTriggerContentUpdateDelay(1_000)
                .setTriggerContentMaxDelay(5_000)
                .build()
            runCatching { context.getSystemService(JobScheduler::class.java)?.schedule(job) }
        }
    }
}
