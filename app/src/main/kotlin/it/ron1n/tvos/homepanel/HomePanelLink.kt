package it.ron1n.tvos.homepanel

import android.content.Context
import android.os.SystemClock
import it.ron1n.tvos.core.home.HomeReport
import it.ron1n.tvos.core.home.NowPlaying
import it.ron1n.tvos.core.log.RotatingLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Dice a Home Assistant cosa c'è nel player, per il pannello di casa (ADR 0051). Senza indirizzo non fa niente.
 * L'indirizzo contiene un segreto: sta fuori dalle impostazioni, quindi dal backup, e non va nel log.
 */
class HomePanelLink(context: Context, private val http: OkHttpClient, private val log: RotatingLog) {
    private val prefs = context.getSharedPreferences("casa", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Uno alla volta e solo l'ultimo: due invii insieme potrebbero arrivare al contrario. */
    private val queue = Channel<String>(Channel.CONFLATED)
    private var last: NowPlaying? = null
    private var lastAt = 0L
    private var closing: Job? = null
    private var failed = false

    @Volatile var address: String? = prefs.getString("webhook", null)
        private set

    init { scope.launch { for (body in queue) send(body) } }

    /** Salva l'indirizzo; vuoto = scollega. Falso se non è un webhook. */
    fun setAddress(text: String): Boolean {
        val a = if (text.isBlank()) null else HomeReport.address(text) ?: return false
        address = a
        prefs.edit().putString("webhook", a).apply()
        return true
    }

    /** Lo stato del player, anche più volte al secondo: parte solo quello che serve. Dal thread principale. */
    fun update(now: NowPlaying) {
        closing?.cancel(); closing = null
        post(now)
    }

    /** Il player si è chiuso. Si aspetta un attimo: tra un episodio e l'altro si riapre subito. */
    fun closed() {
        closing?.cancel()
        closing = scope.launch(Dispatchers.Main) { delay(CLOSE_MS); post(null) }
    }

    private fun post(now: NowPlaying?) {
        if (address == null) { last = null; return }
        val t = SystemClock.elapsedRealtime()
        if (!HomeReport.worthSending(last, now, t - lastAt)) return
        last = now; lastAt = t
        queue.trySend(HomeReport.json(now))
    }

    private fun send(body: String) {
        val url = address ?: return
        val problem = runCatching {
            http.newCall(Request.Builder().url(url).post(body.toRequestBody(JSON)).build()).execute().use { if (it.isSuccessful) null else "HTTP ${it.code}" }
        }.getOrElse { it.javaClass.simpleName }
        // Una riga quando smette di andare e una quando riprende, non a ogni invio.
        if (problem != null && !failed) log.w(TAG, "Home Assistant non riceve: $problem")
        if (problem == null && failed) log.i(TAG, "Home Assistant riceve di nuovo")
        failed = problem != null
    }

    private companion object {
        const val TAG = "Casa"
        const val CLOSE_MS = 4_000L
        val JSON = "application/json".toMediaType()
    }
}
