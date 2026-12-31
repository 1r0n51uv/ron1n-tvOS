package it.ron1n.tvos.core.home

/**
 * Il titolo chiesto dal pannello di casa (ADR 0051). Resta finché non si apre: appena accesa la TV la home va e viene, e la rete
 * non c'è ancora. Dopo [KEEP_MS] si lascia perdere, per non farlo partire quando nessuno lo aspetta più. Tempi in millisecondi.
 */
class PlayRequest {
    private var id: String? = null
    private var askedAt = 0L

    /** Se una richiesta aspetta ancora. */
    val waiting get() = id != null

    fun ask(titleId: String, now: Long) { id = titleId; askedAt = now }

    fun pending(now: Long): String? {
        if (now - askedAt > KEEP_MS) id = null
        return id
    }

    fun left(now: Long): Long = if (id == null) 0 else (askedAt + KEEP_MS - now).coerceAtLeast(0)

    /** Aperto, o non serve più: qualcuno sta usando il telecomando. */
    fun done() { id = null }

    companion object {
        const val KEEP_MS = 120_000L
    }
}
