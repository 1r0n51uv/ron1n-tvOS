package it.ron1n.tvos.sport

import android.content.Context
import it.ron1n.tvos.widgets.Match

/** Il canale su cui si è vista una partita (ADR 0043): torna per primo nella stessa partita e nelle prossime della squadra in quella competizione. */
class MatchMemory(context: Context) {
    private val prefs = context.getSharedPreferences("canali_partite", Context.MODE_PRIVATE)

    fun last(keys: List<String>): List<String> = keys.mapNotNull { prefs.getString(it, null) }

    fun save(keys: List<String>, channelId: String) {
        if (keys.isEmpty()) return
        prefs.edit().apply {
            // Le singole partite si dimenticano ogni tanto: dopo qualche giorno non servono più. Quelle per squadra restano.
            val games = prefs.all.keys.filter { it.startsWith(GAME) }
            if (games.size > 100) games.forEach { remove(it) }
            keys.forEach { putString(it, channelId) }
        }.apply()
    }

    companion object {
        private const val GAME = "partita:"

        /** Dalla più precisa: la partita, poi la squadra ([first], la preferita, o quella di casa) in quella competizione. */
        fun keys(m: Match, first: String?): List<String> = listOf(GAME + m.id, "squadra:${MatchChannels.teamKey(if (first != null && m.away.contains(first, true) && !m.home.contains(first, true)) m.away else m.home)}|${m.code}")

        /** [picks] con il canale ricordato (il primo di [last] che c'è ancora) in cima; gli altri nell'ordine di prima. */
        fun lastFirst(picks: List<MatchChannels.Pick>, last: List<String>): List<MatchChannels.Pick> {
            val hit = last.firstNotNullOfOrNull { id -> picks.firstOrNull { it.channel.id == id } } ?: return picks
            return listOf(hit) + picks.filter { it !== hit }
        }
    }
}
