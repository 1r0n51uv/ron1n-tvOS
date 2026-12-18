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
class EpgStore(context: Context) : SQLiteOpenHelper(context, "guida.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE prog(ch TEXT NOT NULL, start INTEGER NOT NULL, stop INTEGER NOT NULL, title TEXT NOT NULL)")
        db.execSQL("CREATE INDEX prog_ch_start ON prog(ch, start)")
    }

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) { db.execSQL("DROP TABLE IF EXISTS prog"); onCreate(db) }

    /** Quanti programmi ci sono (0 = la guida non è ancora stata scaricata). */
    fun count(): Long = readableDatabase.rawQuery("SELECT COUNT(*) FROM prog", null).use { if (it.moveToFirst()) it.getLong(0) else 0L }

    /**
     * Sostituisce la guida con quella che [fill] scrive. Tutto in una transazione: se il download
     * si interrompe resta la guida di prima.
     */
    fun replace(fill: (insert: (ch: String, start: Long, stop: Long, title: String) -> Unit) -> Unit): Int {
        val db = writableDatabase
        var n = 0
        db.beginTransaction()
        try {
            db.delete("prog", null, null)
            val cv = ContentValues(4)
            fill { ch, a, b, t ->
                cv.clear(); cv.put("ch", ch); cv.put("start", a); cv.put("stop", b); cv.put("title", t)
                db.insert("prog", null, cv); n++
            }
            // Se non è arrivato niente (download fallito o guida vuota) si tiene quella di prima.
            if (n > 0) db.setTransactionSuccessful() else n = 0
        } finally { db.endTransaction() }
        return n
    }

    /** I programmi di un canale tra [from] e [to] (ms), in ordine. */
    fun window(ch: String, from: Long, to: Long): List<EpgEntry> =
        readableDatabase.rawQuery("SELECT title, start, stop FROM prog WHERE ch = ? AND stop > ? AND start < ? ORDER BY start", arrayOf(ch, from.toString(), to.toString())).use {
            buildList { while (it.moveToNext()) add(EpgEntry(it.getString(0), it.getLong(1), it.getLong(2))) }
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
}
