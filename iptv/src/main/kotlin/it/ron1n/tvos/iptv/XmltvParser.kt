package it.ron1n.tvos.iptv

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.util.zip.GZIPInputStream

/** Un programma della guida XMLTV: canale (`channel` del file), orari in ms, titolo e (se ci sono) gli altri dati per il dettaglio. */
data class XmltvProgramme(val channel: String, val startMs: Long, val stopMs: Long, val title: String, val info: EpgEntry? = null)

/**
 * Guida XMLTV (ADR 0023), letta **a flusso**: il file del provider può pesare decine di MB e non va
 * mai tutto in memoria. [accept] decide quali canali e finestre interessano; [onProgramme] riceve
 * un programma alla volta. [parse] dice se il file è arrivato fino in fondo (`</tv>`): un download
 * interrotto a metà può finire senza errori.
 */
object XmltvParser {

    /** `20261217183000 +0100` o `20261217183000` (UTC) → ms dall'epoca; `null` se non valido. */
    fun parseTime(s: String): Long? {
        val t = s.trim()
        if (t.length < 14 || !t.take(14).all(Char::isDigit)) return null
        val y = t.substring(0, 4).toInt(); val mo = t.substring(4, 6).toInt(); val d = t.substring(6, 8).toInt()
        val h = t.substring(8, 10).toInt(); val mi = t.substring(10, 12).toInt(); val se = t.substring(12, 14).toInt()
        val off = t.drop(14).trim().let { z ->
            if (z.length >= 5 && (z[0] == '+' || z[0] == '-') && z.substring(1, 5).all(Char::isDigit)) {
                val sign = if (z[0] == '-') -1 else 1
                sign * (z.substring(1, 3).toInt() * 60 + z.substring(3, 5).toInt())
            } else 0
        }
        // Giorni dall'epoca (algoritmo civile), senza Calendar: più veloce su centinaia di migliaia di programmi.
        val yy = if (mo <= 2) y - 1 else y
        val era = (if (yy >= 0) yy else yy - 399) / 400
        val yoe = yy - era * 400
        val doy = (153 * (mo + (if (mo > 2) -3 else 9)) + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        val days = era * 146097L + doe - 719468
        return ((days * 24 + h) * 60 + mi - off) * 60_000L + se * 1000L
    }

    fun parse(input: InputStream, accept: (channel: String, startMs: Long, stopMs: Long) -> Boolean, onProgramme: (XmltvProgramme) -> Unit): Boolean {
        val stream = input.buffered().let { b ->
            b.mark(2)
            val gz = b.read() == 0x1f && b.read() == 0x8b
            b.reset()
            if (gz) GZIPInputStream(b) else b
        }
        val p = Xml.newPullParser()
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        p.setInput(stream, null)
        var closed = false
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG && p.name == "programme") {
                val ch = p.getAttributeValue(null, "channel").orEmpty()
                val a = parseTime(p.getAttributeValue(null, "start").orEmpty())
                val b = parseTime(p.getAttributeValue(null, "stop").orEmpty())
                var title = ""; var subTitle = ""; var desc = ""; var icon = ""; var year = ""; var country = ""; var rating = ""
                val cats = ArrayList<String>(2); val directors = ArrayList<String>(2); val actors = ArrayList<String>(12)
                var inRating = false
                // Si legge fino alla chiusura del programma: titolo, sottotitolo, trama, immagine, categorie, anno, paese, divieto e cast.
                var depth = 1
                while (depth > 0) {
                    ev = p.next()
                    when (ev) {
                        XmlPullParser.START_TAG -> {
                            depth++
                            fun text() = p.nextText().also { depth-- }.trim()
                            when (p.name) {
                                "title" -> if (title.isEmpty()) title = text()
                                "sub-title" -> if (subTitle.isEmpty()) subTitle = text()
                                "desc" -> if (desc.isEmpty()) desc = text()
                                "icon" -> if (icon.isEmpty()) icon = p.getAttributeValue(null, "src").orEmpty()
                                "category" -> { val t = text(); if (cats.size < 2 && t.isNotEmpty() && t !in cats) cats += t }
                                "date" -> if (year.isEmpty()) year = text().take(4)
                                "country" -> if (country.isEmpty()) country = text()
                                "rating" -> inRating = true
                                "value" -> if (inRating && rating.isEmpty()) rating = text()
                                "director" -> { val t = text(); if (directors.size < 2 && t.isNotEmpty()) directors += t }
                                "actor" -> { val t = text(); if (actors.size < 12 && t.isNotEmpty()) actors += t }
                            }
                        }
                        XmlPullParser.END_TAG -> { depth--; if (p.name == "rating") inRating = false }
                        XmlPullParser.END_DOCUMENT -> depth = 0
                    }
                }
                if (a != null && b != null && b > a && title.isNotBlank() && accept(ch, a, b)) onProgramme(XmltvProgramme(ch, a, b, title.trim(),
                    EpgEntry(title.trim(), a, b, subTitle, desc, icon, cats.joinToString(" · "), year, country, rating, directors.joinToString(", "), actors.joinToString(", "))))
            }
            if (ev == XmlPullParser.END_DOCUMENT) break
            if (ev == XmlPullParser.END_TAG && p.name == "tv") closed = true
            ev = p.next()
        }
        return closed
    }
}
