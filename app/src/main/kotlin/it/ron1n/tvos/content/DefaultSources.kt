package it.ron1n.tvos.content

import android.content.Context
import it.ron1n.tvos.core.content.MediaType
import it.ron1n.tvos.core.content.SkipSegment

/**
 * La sorgente predefinita di un titolo (come in Nuvio): «Riproduci» chiede prima solo quella; se la trova e parte
 * si guarda subito, altrimenti si mostra la lista delle fonti. Si salva il nome del fornitore (addon o plugin).
 */
class DefaultSources(context: Context) {
    private val prefs = context.getSharedPreferences("sorgenti_predefinite", Context.MODE_PRIVATE)
    private fun key(type: MediaType, tmdbId: Int) = "${type.name}:$tmdbId"
    fun get(type: MediaType, tmdbId: Int): String? = if (tmdbId <= 0) null else prefs.getString(key(type, tmdbId), null)
    fun set(type: MediaType, tmdbId: Int, provider: String) { if (tmdbId > 0) prefs.edit().putString(key(type, tmdbId), provider).apply() }
    fun clear(type: MediaType, tmdbId: Int) { prefs.edit().remove(key(type, tmdbId)).apply() }

    /**
     * I ritardi dei salti di una serie, in secondi (positivo: arrivano dopo), da aggiungere ai tempi che non sono sicuramente di questa
     * versione del video (quelli segnati su un video lungo uguale restano come sono). Tre separati: [START] la sigla, [RECAP] il riassunto (0.20.4; finché non lo si cambia
     * segue la sigla, come prima) e [END] i titoli di coda e il «Prossimo episodio». Il ritardo unico di prima («salti:») vale per
     * tutti finché non se ne cambia uno.
     */
    fun skipDelay(type: MediaType, tmdbId: Int, part: Int): Int {
        if (tmdbId <= 0) return 0
        val k = key(type, tmdbId)
        val old = prefs.getInt("salti:$k", 0)
        val start = prefs.getInt("salti_inizio:$k", old)
        return when (part) {
            END -> prefs.getInt("salti_fine:$k", old)
            RECAP -> prefs.getInt("salti_riassunto:$k", start)
            else -> start
        }
    }

    fun setSkipDelay(type: MediaType, tmdbId: Int, part: Int, seconds: Int) {
        if (tmdbId <= 0) return
        val k = key(type, tmdbId)
        // Quelli che non si toccano tengono il valore che avevano (anche se ereditato dal ritardo unico o dalla sigla).
        val now = mutableMapOf(START to skipDelay(type, tmdbId, START), END to skipDelay(type, tmdbId, END))
        val recapOwn = prefs.contains("salti_riassunto:$k")
        now[part] = seconds
        prefs.edit().apply {
            remove("salti:$k")
            putInt("salti_inizio:$k", now.getValue(START))
            putInt("salti_fine:$k", now.getValue(END))
            // Il riassunto ha un valore suo solo quando lo si sceglie: fino ad allora segue la sigla.
            if (part == RECAP || recapOwn) putInt("salti_riassunto:$k", if (part == RECAP) seconds else skipDelay(type, tmdbId, RECAP))
        }.apply()
    }

    /** Il salto automatico scelto per questo titolo ([START], [RECAP] o [END]); null = come nelle impostazioni. */
    fun autoSkip(type: MediaType, tmdbId: Int, part: Int): Boolean? {
        val k = "auto_salto_$part:${key(type, tmdbId)}"
        return if (tmdbId > 0 && prefs.contains(k)) prefs.getBoolean(k, false) else null
    }

    fun setAutoSkip(type: MediaType, tmdbId: Int, part: Int, on: Boolean?) {
        if (tmdbId <= 0) return
        val k = "auto_salto_$part:${key(type, tmdbId)}"
        prefs.edit().apply { if (on == null) remove(k) else putBoolean(k, on) }.apply()
    }

    /** Dal menu di «Continua a guardare»: questo titolo non parte da solo in alto, né si apre da solo a tutto schermo. */
    fun previewOff(type: MediaType, tmdbId: Int): Boolean = tmdbId > 0 && prefs.getBoolean("anteprima_spenta:${key(type, tmdbId)}", false)
    fun setPreviewOff(type: MediaType, tmdbId: Int, off: Boolean) = flag("anteprima_spenta", type, tmdbId, off)

    /** Sottotitoli spenti a mano nel player: per questo titolo (tutti gli episodi) non si riaccendono da soli. */
    fun subtitlesOff(type: MediaType, tmdbId: Int): Boolean = tmdbId > 0 && prefs.getBoolean("sottotitoli_spenti:${key(type, tmdbId)}", false)
    fun setSubtitlesOff(type: MediaType, tmdbId: Int, off: Boolean) = flag("sottotitoli_spenti", type, tmdbId, off)

    /** Le correzioni dei salti fatte dal player per l'episodio [videoId] (vedi [SkipFixes]). */
    fun skipFixes(videoId: String): List<SkipSegment> = FIX_KINDS.mapNotNull { kind ->
        val n = prefs.getString("salto_corretto_$kind:$videoId", null)?.split(',')?.mapNotNull { it.toDoubleOrNull() }
        if (n?.size == 3) SkipSegment(n[0], n[1], kind, n[2]) else null
    }

    /** Salva la correzione [fix] per il tipo [kind]; null la toglie. */
    fun setSkipFix(videoId: String, kind: String, fix: SkipSegment?) {
        val k = "salto_corretto_$kind:$videoId"
        prefs.edit().apply { if (fix == null) remove(k) else putString(k, "${fix.start},${fix.end},${fix.length}") }.apply()
    }

    private fun flag(name: String, type: MediaType, tmdbId: Int, on: Boolean) {
        if (tmdbId <= 0) return
        val k = "$name:${key(type, tmdbId)}"
        prefs.edit().apply { if (on) putBoolean(k, true) else remove(k) }.apply()
    }

    companion object {
        const val START = 0; const val END = 1; const val RECAP = 2
        /** I tratti che si correggono dal player. */
        val FIX_KINDS = listOf("intro", "recap", "outro")
    }
}
