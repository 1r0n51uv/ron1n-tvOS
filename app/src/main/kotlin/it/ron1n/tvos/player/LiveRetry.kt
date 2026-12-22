package it.ron1n.tvos.player

/**
 * Quando riprovare un canale in diretta che si è fermato (ADR 0043). L'idea e i tempi sono di NuvioPlusIPTV (`scheduleReconnect` in
 * LiveTvPlaybackController.kt): attese crescenti, poi ci si arrende e resta l'errore.
 */
class LiveRetry {
    var attempt = 0
        private set

    /** L'attesa (ms) prima del prossimo tentativo; null se sono finiti. */
    fun next(): Long? = if (attempt >= MAX) null else (++attempt * 2_000L).coerceAtMost(10_000L)

    /** Il canale è cambiato, o va bene da un po': si riparte da capo. */
    fun reset() { attempt = 0 }

    companion object {
        const val MAX = 8
        /** Dopo quanto di riproduzione senza intoppi i tentativi ripartono da zero (un canale che cade ogni pochi secondi non riprova all'infinito). */
        const val STABLE_MS = 20_000L
    }
}
