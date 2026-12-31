package it.ron1n.tvos.firetv

/**
 * Il ricontrollo dopo una pressione di Home o quando si esce da ron1n tvOS (ADR 0056). L'avviso che si è aperta la home di
 * sistema può mancare, per esempio con la TV a corto di memoria: allora per qualche secondo si guarda quale app è davanti.
 */
class HomeWatch {
    enum class Step { WAIT, GO, STOP }

    /** Chi è davanti: una home di sistema, ron1n tvOS, un'altra app, oppure non si sa (la TV sta ancora cambiando schermata). */
    enum class Front { STOCK, OURS, OTHER, UNKNOWN }

    private var startedAt = -1L
    private var lastGoAt = 0L
    private var goes = 0
    private var homePressed = false

    val running: Boolean get() = startedAt >= 0

    /** [byKey]: si è premuto Home, quindi qualunque schermata della home di sistema va rimandata indietro. */
    fun start(now: Long, byKey: Boolean) {
        // Uscire dall'app non toglie valore a una pressione di Home appena vista.
        homePressed = byKey || (running && homePressed)
        startedAt = now
        goes = 0
        lastGoAt = Long.MIN_VALUE / 2
    }

    /** Si stanno aprendo le Impostazioni della TV, oppure il servizio si spegne. */
    fun stop() { startedAt = -1; homePressed = false }

    /** Il servizio è appena tornato indietro per conto suo: si lascia il tempo alla nostra home di comparire. */
    fun wentHome(now: Long) { if (running) lastGoAt = now }

    /**
     * Un controllo: [front] dice chi è davanti, [otherScreen] se l'ultima sua finestra vista
     * non era la home (le Impostazioni di Fire OS stanno nello stesso pacchetto).
     */
    fun step(front: Front, otherScreen: Boolean, now: Long): Step {
        if (!running) return Step.STOP
        if (now - startedAt > LENGTH_MS || goes >= MAX_GOES) { stop(); return Step.STOP }
        // Tornati a ron1n tvOS, oppure si è aperta un'altra app dalla nostra home: non c'è altro da guardare.
        val back = front == Front.OURS && lastGoAt >= startedAt
        if (back || (front == Front.OTHER && !homePressed)) { stop(); return Step.STOP }
        if (front != Front.STOCK || (otherScreen && !homePressed) || now - lastGoAt < SPACING_MS) return Step.WAIT
        goes++
        lastGoAt = now
        return Step.GO
    }

    companion object {
        const val FIRST_MS = 700L
        const val EVERY_MS = 1_000L
        /** La home di Amazon può metterci anche cinque secondi a comparire. */
        const val LENGTH_MS = 15_000L
        const val SPACING_MS = 2_000L
        const val MAX_GOES = 3
    }
}
