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
     * Il ritardo dei salti di una serie, in secondi (positivo: intro, riassunto e titoli arrivano dopo), da aggiungere ai tempi di
     * IntroDB e AniSkip quando sono segnati su un'altra versione del video. Si sceglie nello stesso menu della sorgente predefinita.
     */
    fun skipDelay(type: MediaType, tmdbId: Int): Int = if (tmdbId <= 0) 0 else prefs.getInt("salti:" + key(type, tmdbId), 0)
    fun setSkipDelay(type: MediaType, tmdbId: Int, seconds: Int) {
        if (tmdbId <= 0) return
        prefs.edit().apply { if (seconds == 0) remove("salti:" + key(type, tmdbId)) else putInt("salti:" + key(type, tmdbId), seconds) }.apply()
    }
}
