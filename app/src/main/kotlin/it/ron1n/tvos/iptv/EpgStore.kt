package it.ron1n.tvos.iptv

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * La guida dei prossimi 7 giorni (ADR 0023) in SQLite: la si scrive a flusso mentre si legge il file
 * XMLTV e si interroga solo la finestra che serve, così la memoria non cresce con la guida.
 * (Room non serve: bastano una tabella e un indice, e non aggiunge dipendenze.)
 */
class EpgStore(context: Context) : SQLiteOpenHelper(context, "guida.db", null, 3) {
    // WAL: mentre la guida nuova si scrive (una transazione lunga) le letture vedono quella di prima invece di aspettare.
    init { setWriteAheadLoggingEnabled(true) }

    // Versione 2: anche sottotitolo, trama, immagine, categoria, anno, paese, divieto e cast (la guida si riscarica).
    // Versione 3: `src`, da quale guida arriva il programma, per sostituirle una alla volta.
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE prog(ch TEXT NOT NULL, start INTEGER NOT NULL, stop INTEGER NOT NULL, title TEXT NOT NULL, " +
            "sub TEXT, descr TEXT, icon TEXT, cat TEXT, year TEXT, country TEXT, rating TEXT, directors TEXT, actors TEXT, src TEXT NOT NULL DEFAULT '')")
        db.execSQL("CREATE INDEX prog_ch_start ON prog(ch, start)")
    }

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) { db.execSQL("DROP TABLE IF EXISTS prog"); onCreate(db) }

    /** Quanti programmi ci sono (0 = la guida non è ancora stata scaricata). */
    fun count(): Long = readableDatabase.rawQuery("SELECT COUNT(*) FROM prog", null).use { if (it.moveToFirst()) it.getLong(0) else 0L }

    /** Se c'è almeno un programma: senza contarli tutti (la Home lo chiede ogni minuto). */
    fun hasPrograms(): Boolean = readableDatabase.rawQuery("SELECT 1 FROM prog LIMIT 1", null).use { it.moveToFirst() }

    /**
     * Sostituisce i programmi della guida [src] con quelli che [fill] scrive; le altre guide non si toccano. Tutto in una transazione:
     * se il download si interrompe ([fill] torna `false`) resta la guida di prima, a meno che quella nuova ne abbia comunque di più
     * ([keepNew]). Torna quanti programmi ha scritto, -1 se si è tenuta quella di prima.
     */
    fun replace(src: String, now: Long = System.currentTimeMillis(), fill: (insert: (ch: String, e: EpgEntry) -> Unit) -> Boolean): Int {
        val db = writableDatabase
        val left = db.rawQuery("SELECT COUNT(*) FROM prog WHERE src = ? AND stop > ?", arrayOf(src, now.toString())).use { if (it.moveToFirst()) it.getInt(0) else 0 }
        var n = 0
        db.beginTransaction()
        try {
            db.delete("prog", "src = ?", arrayOf(src))
            val cv = ContentValues(14)
            val complete = fill { ch, e ->
                cv.clear(); cv.put("src", src); cv.put("ch", ch); cv.put("start", e.startMs); cv.put("stop", e.endMs); cv.put("title", e.title)
                fun opt(k: String, v: String) { if (v.isNotEmpty()) cv.put(k, v) }
                opt("sub", e.subTitle); opt("descr", e.desc); opt("icon", e.icon); opt("cat", e.category); opt("year", e.year)
                opt("country", e.country); opt("rating", e.rating); opt("directors", e.directors); opt("actors", e.actors)
                db.insert("prog", null, cv); n++
            }
            if (keepNew(n, left, complete)) db.setTransactionSuccessful() else n = -1
        } finally { db.endTransaction() }
        return n
    }

    /** Toglie i programmi delle guide che non si usano più (indirizzo cambiato o rimosso). */
    fun keepOnly(sources: List<String>) {
        writableDatabase.delete("prog", "src NOT IN (${sources.joinToString(",") { "?" }})", sources.toTypedArray())
    }

    /** I programmi di un canale tra [from] e [to] (ms), in ordine. */
    fun window(ch: String, from: Long, to: Long): List<EpgEntry> =
        readableDatabase.rawQuery("SELECT title, start, stop, sub, descr, icon, cat, year, country, rating, directors, actors FROM prog WHERE ch = ? AND stop > ? AND start < ? ORDER BY start",
            arrayOf(ch, from.toString(), to.toString())).use {
            fun android.database.Cursor.s(i: Int) = getString(i).orEmpty()
            buildList { while (it.moveToNext()) add(EpgEntry(it.s(0), it.getLong(1), it.getLong(2), it.s(3), it.s(4), it.s(5), it.s(6), it.s(7), it.s(8), it.s(9), it.s(10), it.s(11))) }
        }

    /**
     * I programmi di tutti i canali in onda tra [from] e [to] (ms) il cui titolo contiene almeno una delle [words]
     * (es. le squadre di una partita): canale → programma.
     */
    fun search(from: Long, to: Long, words: List<String>): List<Pair<String, EpgEntry>> {
        val w = words.filter { it.length >= 3 }.distinct()
        if (w.isEmpty()) return emptyList()
        val like = w.joinToString(" OR ") { "title LIKE ?" }
        // Un indice sull'inizio (creato la prima volta) e un limite in basso: si leggono solo i programmi di quelle ore, non tutta la settimana.
        runCatching { writableDatabase.execSQL("CREATE INDEX IF NOT EXISTS prog_start ON prog(start)") }
        return readableDatabase.rawQuery("SELECT ch, title, start, stop FROM prog WHERE start <= ? AND start >= ? AND stop >= ? AND ($like) LIMIT 300",
            arrayOf(to.toString(), (from - 8 * 3_600_000L).toString(), from.toString()) + w.map { "%$it%" }).use {
            buildList { while (it.moveToNext()) add(it.getString(0) to EpgEntry(it.getString(1), it.getLong(2), it.getLong(3))) }
        }
    }

    /** In onda e dopo, per un canale. */
    fun nowNext(ch: String, now: Long = System.currentTimeMillis()): List<EpgEntry> = window(ch, now, now + 12 * 3_600_000L).take(2)

    /** Il programma in onda di molti canali con una sola interrogazione. */
    fun nowFor(channels: List<String>, now: Long = System.currentTimeMillis()): Map<String, EpgEntry> {
        if (channels.isEmpty()) return emptyMap()
        val out = HashMap<String, EpgEntry>()
        channels.chunked(400).forEach { part ->
            readableDatabase.rawQuery("SELECT ch, title, start, stop FROM prog WHERE start <= ? AND stop > ? AND ch IN (${part.joinToString(",") { "?" }})", arrayOf(now.toString(), now.toString()) + part).use {
                while (it.moveToNext()) out[it.getString(0)] = EpgEntry(it.getString(1), it.getLong(2), it.getLong(3))
            }
        }
        return out
    }

    companion object {
        /**
         * Se la guida nuova ([n] programmi) prende il posto di quella di prima, che ne ha ancora [left] da andare in onda: sempre se è
         * completa; interrotta a metà solo se non ne fa perdere (la prima volta, o quando la vecchia sta finendo). Mai se è vuota.
         */
        fun keepNew(n: Int, left: Int, complete: Boolean): Boolean = n > 0 && (complete || n >= left)
    }
}
