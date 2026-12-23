package it.ron1n.tvos.player

// Adattato da NuvioPlusIPTV (homelessbrian/NuvioPlusIPTV@2c61e92, GPL-3.0,
// app/src/main/java/com/nuvio/tv/livetv/thumbs/SeekThumbsHls.kt), senza la parte delle dirette e delle registrazioni.

import okhttp3.OkHttpClient
import okhttp3.Request
import okio.ByteString.Companion.decodeBase64
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.net.URI
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Un video HLS letto per le anteprime (ADR 0044): sceglie la qualità più leggera, trova il pezzo di un punto e salva solo quello
 * (decifrato, se la playlist usa AES-128) in un file che il lettore di Android sa aprire. Si può usare da più thread insieme.
 * Con [sound] serve solo l'audio (ADR 0046): se la playlist lo ha a parte si legge quello, molto più piccolo.
 */
class HlsPieces(private val http: OkHttpClient, private val url: String, private val headers: Map<String, String>, private val sound: Boolean = false) {
    /** Un flusso da cui non si possono fare immagini: inutile riprovare. */
    class Unsupported(message: String) : IOException(message)

    data class Range(val length: Long, val offset: Long)
    class Key(val uri: String, val iv: ByteArray?)
    class Segment(val uri: String, val startMs: Long, val durMs: Long, val sequence: Long, val range: Range?, val initUri: String?, val initRange: Range?, val key: Key?)

    private var segments: List<Segment>? = null
    private val keys = HashMap<String, ByteArray>()

    @Synchronized private fun load(): List<Segment> = segments ?: run {
        val (text, from) = fetch(url)
        val variant = (if (sound) soundtrack(text, from) else null) ?: lightest(text, from)
        (if (variant == null) parse(text, from) else fetch(variant).let { (t, f) -> parse(t, f) }).also { segments = it }
    }

    /**
     * Salva in [into] il pezzo che contiene [ms]; torna a che punto del pezzo cade, o null se lì non c'è niente.
     * Con [head] basta l'inizio del pezzo, dove c'è la sua prima immagine: molto meno da scaricare. I pezzi lunghi si prendono comunque
     * interi, perché la prima immagine sarebbe troppo lontana dal punto cercato.
     */
    fun pieceAt(ms: Long, into: File, head: Boolean = false): Long? {
        val s = load().lastOrNull { it.startMs <= ms }?.takeIf { ms < it.startMs + it.durMs + 1_000 } ?: return null
        val cut = head && s.durMs <= HEAD_MAX_MS
        into.outputStream().buffered().use { out ->
            s.initUri?.let { copy(it, s.initRange, null, 0L, out) }
            copy(s.uri, s.range, s.key, s.sequence, out, if (cut) HEAD_BYTES else null)
        }
        if (cut) return 0L
        // Un pezzo fMP4 porta i tempi di tutto il video, non i suoi: si prende la sua prima immagine.
        return if (s.initUri != null) 0L else ms - s.startMs
    }

    fun durationMs(): Long = load().last().let { it.startMs + it.durMs }

    /** I pezzi che toccano il tratto tra [from] e [to] (ms), in ordine. */
    fun between(from: Long, to: Long): List<Segment> = load().filter { it.startMs < to && it.startMs + it.durMs > from }

    /** Salva in [into] tutto il pezzo [s]. */
    fun save(s: Segment, into: File) = into.outputStream().buffered().use { out ->
        s.initUri?.let { copy(it, s.initRange, null, 0L, out) }
        copy(s.uri, s.range, s.key, s.sequence, out)
    }

    private fun request(u: String, r: Range? = null) = http.newCall(Request.Builder().url(u).apply {
        headers.forEach { (k, v) -> header(k, v) }
        if (r != null) header("Range", "bytes=${r.offset}-${r.offset + r.length - 1}")
    }.build())

    /** Il testo di una playlist e l'indirizzo da cui è arrivata; alcune fonti la danno già dentro l'indirizzo (`data:`). */
    private fun fetch(u: String): Pair<String, String> = if (u.startsWith("data:")) inline(u) to u else request(u).execute().use { r ->
        if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
        r.body!!.string() to r.request.url.toString()
    }

    @Synchronized private fun keyBytes(k: Key): ByteArray = keys.getOrPut(k.uri) {
        request(k.uri).execute().use { r -> if (!r.isSuccessful) throw IOException("HTTP ${r.code}"); r.body!!.bytes() }
    }

    /** Con [limit] (un multiplo di 16, il blocco della cifratura) si chiedono e si salvano solo i primi byte. */
    private fun copy(u: String, r: Range?, key: Key?, sequence: Long, out: OutputStream, limit: Long? = null) {
        // La chiave prima del pezzo: due richieste insieme aprirebbero due connessioni.
        val cipher = key?.let { k ->
            // Un pezzo tagliato non ha il riempimento finale da togliere.
            Cipher.getInstance(if (limit != null) "AES/CBC/NoPadding" else "AES/CBC/PKCS5Padding").apply { init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes(k), "AES"), IvParameterSpec(k.iv ?: iv(sequence))) }
        }
        val asked = if (limit == null) r else Range(minOf(r?.length ?: limit, limit), r?.offset ?: 0L)
        request(u, asked).execute().use { res ->
            if (!res.isSuccessful) throw IOException("HTTP ${res.code}")
            val raw = res.body!!.byteStream()
            (if (cipher != null) CipherInputStream(raw, cipher) else raw).use { input ->
                val buf = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    // Un server che ignora l'intervallo manda tutto: ci si ferma lo stesso.
                    val keep = if (limit == null) n else minOf(n.toLong(), limit - total).toInt()
                    out.write(buf, 0, keep)
                    total += keep
                    if (limit != null && total >= limit) break
                    if (total > MAX_PIECE_BYTES) throw Unsupported("pezzi troppo grandi")
                }
            }
        }
    }

    companion object {
        private const val MAX_PIECE_BYTES = 48L * 1024 * 1024
        /** Quanto basta per la prima immagine di un pezzo, fino al Full HD. */
        const val HEAD_BYTES = 512L * 1024
        private const val HEAD_MAX_MS = 15_000L
        private val ATTR = Regex("""([A-Z0-9-]+)=("[^"]*"|[^,]*)""")

        private fun attrs(line: String): Map<String, String> = ATTR.findAll(line.substringAfter(':')).associate { it.groupValues[1] to it.groupValues[2].trim('"') }

        fun inline(u: String): String {
            val body = u.substringAfter(',')
            return if (u.substringBefore(',').endsWith(";base64")) body.decodeBase64()?.utf8() ?: throw Unsupported("playlist illeggibile")
            else java.net.URLDecoder.decode(body.replace("+", "%2B"), "UTF-8")
        }

        private fun resolve(base: String, ref: String): String = runCatching { URI(base).resolve(ref).toString() }.getOrDefault(ref)

        /** Senza IV nella playlist vale il numero del pezzo. */
        fun iv(sequence: Long) = ByteArray(16).also { b -> for (i in 0 until 8) b[15 - i] = (sequence shr (8 * i)).toByte() }

        private fun hex(text: String): ByteArray {
            val h = text.removePrefix("0x").removePrefix("0X").padStart(32, '0')
            return ByteArray(16) { i -> h.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        }

        private fun range(text: String?, previousEnd: Long): Range? {
            val len = text?.substringBefore('@')?.trim()?.toLongOrNull() ?: return null
            return Range(len, text.substringAfter('@', "").trim().toLongOrNull() ?: previousEnd)
        }

        /**
         * L'audio a parte di una playlist principale: la traccia predefinita, o la prima; altrimenti la versione di solo audio.
         * null se l'audio è insieme al video.
         */
        fun soundtrack(text: String, from: String): String? {
            val tracks = text.lineSequence().map { it.trim() }.filter { it.startsWith("#EXT-X-MEDIA:") }.map(::attrs).filter { it["TYPE"] == "AUDIO" && !it["URI"].isNullOrEmpty() }.toList()
            (tracks.firstOrNull { it["DEFAULT"] == "YES" } ?: tracks.firstOrNull())?.let { return resolve(from, it.getValue("URI")) }
            var pending: Map<String, String>? = null
            for (raw in text.lineSequence()) {
                val l = raw.trim()
                if (l.startsWith("#EXT-X-STREAM-INF")) { pending = attrs(l); continue }
                val a = pending
                if (a == null || l.isEmpty() || l.startsWith("#")) continue
                pending = null
                val codecs = a["CODECS"].orEmpty().lowercase().split(',').map { it.trim() }.filter { it.isNotEmpty() }
                if (a["RESOLUTION"] == null && codecs.isNotEmpty() && codecs.all { it.startsWith("mp4a") || it.startsWith("ac-3") || it.startsWith("ec-3") }) return resolve(from, l)
            }
            return null
        }

        /** La versione più leggera con le immagini di una playlist principale; null se [text] è già l'elenco dei pezzi. */
        fun lightest(text: String, from: String): String? {
            if ("#EXT-X-STREAM-INF" !in text) return null
            class V(val uri: String, val bandwidth: Long, val height: Int, val hdr: Boolean, val audioOnly: Boolean)
            val all = ArrayList<V>()
            var pending: Map<String, String>? = null
            for (raw in text.lineSequence()) {
                val l = raw.trim()
                if (l.startsWith("#EXT-X-STREAM-INF")) { pending = attrs(l); continue }
                val a = pending
                if (a == null || l.isEmpty() || l.startsWith("#")) continue
                val h = a["RESOLUTION"]?.substringAfter('x', "")?.toIntOrNull() ?: 0
                val codecs = a["CODECS"].orEmpty().lowercase()
                all += V(resolve(from, l), a["BANDWIDTH"]?.toLongOrNull() ?: Long.MAX_VALUE, h, a["VIDEO-RANGE"].orEmpty().uppercase().let { it == "PQ" || it == "HLG" },
                    h == 0 && codecs.isNotEmpty() && listOf("avc", "hvc", "hev", "vp0", "vp9", "av01", "dvh").none { it in codecs })
                pending = null
            }
            val pick = all.filterNot { it.audioOnly }.ifEmpty { all }.minWithOrNull(compareBy<V>({ it.hdr }, { if (it.height > 0) it.height else Int.MAX_VALUE }, { it.bandwidth }))
                ?: throw Unsupported("playlist vuota")
            if (pick.hdr || pick.height > 1088) throw Unsupported("solo 4K o HDR")
            return pick.uri
        }

        /** I pezzi di una playlist, con il punto del video in cui comincia ciascuno. */
        fun parse(text: String, from: String): List<Segment> {
            val out = ArrayList<Segment>()
            var sequence = 0L; var dur = 0.0; var at = 0.0
            var nextRange: String? = null; var lastEnd = 0L
            var initUri: String? = null; var initRange: Range? = null; var key: Key? = null
            for (raw in text.lineSequence()) {
                val l = raw.trim()
                when {
                    l.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> sequence = l.substringAfter(':').trim().toLongOrNull() ?: 0L
                    l.startsWith("#EXT-X-BYTERANGE:") -> nextRange = l.substringAfter(':')
                    l.startsWith("#EXT-X-MAP:") -> attrs(l).let { a -> initUri = a["URI"]?.let { resolve(from, it) }; initRange = range(a["BYTERANGE"], 0L) }
                    l.startsWith("#EXT-X-KEY:") -> attrs(l).let { a ->
                        key = when (a["METHOD"]?.uppercase()) {
                            null, "NONE" -> null
                            "AES-128" -> Key(resolve(from, a["URI"] ?: throw Unsupported("protetto")), a["IV"]?.let(::hex))
                            else -> throw Unsupported("protetto")
                        }
                    }
                    l.startsWith("#EXTINF:") -> dur = l.removePrefix("#EXTINF:").substringBefore(',').trim().toDoubleOrNull() ?: 0.0
                    l.isNotEmpty() && !l.startsWith("#") -> {
                        val r = range(nextRange, lastEnd)
                        if (r != null) lastEnd = r.offset + r.length
                        // Le durate si sommano in secondi: arrotondate una per una, dopo centinaia di pezzi si sfasa.
                        out += Segment(resolve(from, l), (at * 1000).toLong(), (dur * 1000).toLong(), sequence, r, initUri, initRange, key)
                        at += dur; sequence++; dur = 0.0; nextRange = null
                    }
                }
            }
            if (out.isEmpty()) throw Unsupported("nessun pezzo")
            return out
        }
    }
}
