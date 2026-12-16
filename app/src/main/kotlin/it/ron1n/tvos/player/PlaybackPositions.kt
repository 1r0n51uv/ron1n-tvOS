package it.ron1n.tvos.player

import android.content.Context

/**
 * Dove eri arrivato in ogni titolo (Fase 3, passo 6): serve a riprendere e, dalla Fase 5, a
 * «Continua a guardare». Una piccola mappa chiave → posizione e durata.
 */
class PlaybackPositions(context: Context) {
    private val prefs = context.getSharedPreferences("posizioni", Context.MODE_PRIVATE)

    data class Entry(val key: String, val positionMs: Long, val durationMs: Long, val title: String, val savedAt: Long) {
        val fraction: Float get() = if (durationMs > 0) positionMs.toFloat() / durationMs else 0f
    }

    fun save(key: String, title: String, positionMs: Long, durationMs: Long) {
        if (key.isEmpty() || durationMs <= 0) return
        prefs.edit().putString(key, "$positionMs|$durationMs|${System.currentTimeMillis()}|$title").apply()
    }

    fun get(key: String): Entry? = prefs.getString(key, null)?.let { parse(key, it) }

    fun all(): List<Entry> = prefs.all.mapNotNull { (k, v) -> (v as? String)?.let { parse(k, it) } }.sortedByDescending { it.savedAt }

    fun forget(key: String) = prefs.edit().remove(key).apply()

    companion object {
        fun parse(key: String, raw: String): Entry? {
            val p = raw.split("|", limit = 4)
            if (p.size < 4) return null
            return Entry(key, p[0].toLongOrNull() ?: return null, p[1].toLongOrNull() ?: return null, p[3], p[2].toLongOrNull() ?: 0L)
        }

        /** Dopo i primi 2 minuti entra in «Continua a guardare», sopra il 90% è finito (ADR 0024). */
        fun resumable(e: Entry) = e.positionMs >= 120_000 && e.fraction < 0.9f
    }
}
