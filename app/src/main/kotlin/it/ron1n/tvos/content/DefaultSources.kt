package it.ron1n.tvos.content

import android.content.Context
import it.ron1n.tvos.core.content.MediaType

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
     * I ritardi dei salti di una serie, in secondi (positivo: arrivano dopo), da aggiungere ai tempi di IntroDB e AniSkip quando sono
     * segnati su un'altra versione del video. Due separati (0.20.1): [START] per intro e riassunto, [END] per i titoli di coda e il
     * «Prossimo episodio». Prima ce n'era uno solo («salti:»): vale per tutti e due finché non se ne cambia uno.
     */
    fun skipDelay(type: MediaType, tmdbId: Int, part: Int): Int {
        if (tmdbId <= 0) return 0
        val k = key(type, tmdbId)
        val old = prefs.getInt("salti:$k", 0)
        return prefs.getInt((if (part == END) "salti_fine:" else "salti_inizio:") + k, old)
    }

    fun setSkipDelay(type: MediaType, tmdbId: Int, part: Int, seconds: Int) {
        if (tmdbId <= 0) return
        val k = key(type, tmdbId)
        val other = if (part == END) START else END
        val keep = skipDelay(type, tmdbId, other)
        prefs.edit().apply {
            // Dal ritardo unico di prima ai due separati: quello non toccato tiene il valore che aveva.
            remove("salti:$k")
            putInt((if (other == END) "salti_fine:" else "salti_inizio:") + k, keep)
            putInt((if (part == END) "salti_fine:" else "salti_inizio:") + k, seconds)
        }.apply()
    }

    companion object { const val START = 0; const val END = 1 }
}
