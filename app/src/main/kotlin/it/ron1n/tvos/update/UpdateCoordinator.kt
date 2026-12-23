package it.ron1n.tvos.update

import it.ron1n.tvos.core.log.RotatingLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Cosa mostra la barra degli aggiornamenti (come in Nuvio: avviso in alto, poi il caricamento del download). */
sealed interface UpdateUi {
    data object None : UpdateUi
    data class Available(val release: Release) : UpdateUi
    data class Downloading(val release: Release, val fraction: Float) : UpdateUi
    data class Installing(val release: Release) : UpdateUi
    data class Failed(val release: Release) : UpdateUi
}

/**
 * Un solo stato dell'aggiornamento per tutta l'app: la barra della home e «Controlla ora» delle
 * impostazioni lo leggono e lo cambiano da qui. «Più tardi» nasconde la barra fino al prossimo avvio.
 */
class UpdateCoordinator(private val updater: AppUpdater, private val log: RotatingLog) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _ui = MutableStateFlow<UpdateUi>(UpdateUi.None)
    val ui: StateFlow<UpdateUi> = _ui.asStateFlow()
    private var dismissed: String? = null
    private var checkedOnce = false
    private var latest: Release? = null
    /** La conferma di sistema è stata aperta: tornando nell'app senza un esito vuol dire che non è stata data. */
    private var confirming = false
    private var watch: Job? = null

    private var lastAuto = 0L

    /**
     * Controllo automatico: ogni volta che si torna alla home (0.20.3; prima una sola volta per avvio), al più una volta al minuto
     * (GitHub senza account risponde a 60 richieste l'ora). Una versione rimandata con «Più tardi» resta nascosta fino al riavvio.
     */
    suspend fun autoCheck() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (checkedOnce && now - lastAuto < 60_000L) return
        lastAuto = now
        checkedOnce = true
        runCatching { check() }.onFailure { log.w("Update", "controllo: ${it.message?.take(80)}") }
    }

    /** Controllo a richiesta («Controlla ora»): ripropone anche una versione rimandata. true se c'è una release nuova. */
    suspend fun check(manual: Boolean = false): Boolean {
        checkedOnce = true
        val r = updater.check()
        latest = r
        if (manual) dismissed = null
        if (r != null && r.version != dismissed && _ui.value !is UpdateUi.Downloading && (manual || _ui.value !is UpdateUi.Installing)) _ui.value = UpdateUi.Available(r)
        else if (r == null && _ui.value is UpdateUi.Available) _ui.value = UpdateUi.None
        return r != null
    }

    fun later() {
        (_ui.value as? UpdateUi.Available)?.let { dismissed = it.release.version }
        (_ui.value as? UpdateUi.Failed)?.let { dismissed = it.release.version }
        (_ui.value as? UpdateUi.Installing)?.let { dismissed = it.release.version; watch?.cancel() }
        _ui.value = UpdateUi.None
    }

    fun install() {
        val release = when (val u = _ui.value) { is UpdateUi.Available -> u.release; is UpdateUi.Failed -> u.release; else -> return }
        _ui.value = UpdateUi.Downloading(release, 0f)
        confirming = false; watch?.cancel()
        scope.launch {
            runCatching {
                updater.downloadAndInstall(release, { f -> _ui.value = UpdateUi.Downloading(release, f) }) { _ui.value = UpdateUi.Installing(release); giveUpAfter(INSTALL_MS, failed = true) }
            }.onFailure { log.e("Updater", "aggiornamento fallito", it); _ui.value = UpdateUi.Failed(release) }
        }
    }

    /** Se tra [ms] si è ancora all'installazione, la barra smette di aspettare. A installazione riuscita l'app viene chiusa dal sistema. */
    private fun giveUpAfter(ms: Long, failed: Boolean) {
        watch?.cancel()
        watch = scope.launch {
            delay(ms)
            // Su una TV lenta l'installazione vera dura più dell'attesa: finché va avanti non si ripropone niente.
            if (!failed && updater.working()) { giveUpAfter(INSTALL_MS, failed = true); return@launch }
            val u = _ui.value as? UpdateUi.Installing ?: return@launch
            log.w("Updater", "nessun esito dall'installazione")
            _ui.value = if (failed) UpdateUi.Failed(u.release) else UpdateUi.Available(u.release)
        }
    }

    /** L'installer ha aperto la schermata di conferma: per decidere non c'è fretta. */
    fun confirming() { confirming = true; watch?.cancel() }

    /** Una schermata dell'app è tornata davanti: se la conferma era aperta e non arriva un esito, si ripropone l'aggiornamento. */
    fun resumed() {
        if (!confirming || _ui.value !is UpdateUi.Installing) return
        confirming = false
        giveUpAfter(RESUMED_MS, failed = false)
    }

    /** L'installer ha rinunciato, con questo stato di [android.content.pm.PackageInstaller]. */
    fun installEnded(status: Int) {
        confirming = false; watch?.cancel()
        log.w("Updater", "installazione non riuscita ($status)")
        _ui.value = afterFailure(_ui.value, status)
    }

    companion object {
        private const val INSTALL_MS = 120_000L
        private const val RESUMED_MS = 5_000L

        /** Annullata dall'utente: si ripropone. Altrimenti si dice che non è riuscita. Se la barra era già stata chiusa resta chiusa. */
        fun afterFailure(u: UpdateUi, status: Int): UpdateUi = when {
            u !is UpdateUi.Installing -> u
            status == android.content.pm.PackageInstaller.STATUS_FAILURE_ABORTED -> UpdateUi.Available(u.release)
            else -> UpdateUi.Failed(u.release)
        }
    }
}
