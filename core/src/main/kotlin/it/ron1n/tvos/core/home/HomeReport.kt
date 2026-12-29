package it.ron1n.tvos.core.home

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlin.math.abs

/** Cosa c'è nel player, per il pannello di casa (ADR 0051). Tempi in millisecondi. */
data class NowPlaying(
    val title: String,
    /** «S1 E2» o l'anno. */
    val detail: String = "",
    val image: String = "",
    val playing: Boolean = true,
    val positionMs: Long = 0,
    /** 0 = non si sa, o è una diretta. */
    val durationMs: Long = 0,
    val live: Boolean = false,
)

object HomeReport {
    /** Anche senza novità si ripete ogni tanto: se la TV sparisce, Home Assistant se ne accorge. */
    const val REPEAT_MS = 30_000L
    /** Oltre questo scarto rispetto al previsto è un salto, non lo scorrere del tempo. */
    private const val JUMP_MS = 3_000L

    /** Se [now] va mandato, dopo [last] mandato [elapsedMs] fa. `null` = il player è chiuso. */
    fun worthSending(last: NowPlaying?, now: NowPlaying?, elapsedMs: Long): Boolean {
        if (last == null || now == null) return last != now
        if (elapsedMs >= REPEAT_MS) return true
        if (last.copy(positionMs = 0) != now.copy(positionMs = 0)) return true
        val expected = last.positionMs + if (last.playing) elapsedMs else 0
        return !now.live && abs(now.positionMs - expected) > JUMP_MS
    }

    /** Il corpo per il webhook; i nomi sono quelli del sensore in Home Assistant. */
    fun json(p: NowPlaying?): String = buildJsonObject {
        put("stato", if (p == null) "ferma" else if (p.playing) "riproduzione" else "pausa")
        if (p == null) return@buildJsonObject
        put("titolo", p.title)
        put("sotto", p.detail)
        // Il tablet la scarica da sé: solo indirizzi pubblici, mai quelli di rete o con credenziali.
        put("immagine", p.image.takeIf { it.startsWith("https://") }.orEmpty())
        put("posizione", p.positionMs / 1000)
        put("durata", if (p.live) 0 else p.durationMs.coerceAtLeast(0) / 1000)
        put("diretta", p.live)
    }.toString()

    /** L'indirizzo del webhook scritto dal telefono, o `null` se non lo è. */
    fun address(text: String): String? =
        text.trim().toHttpUrlOrNull()?.takeIf { it.pathSegments.size == 3 && it.encodedPath.startsWith("/api/webhook/") && it.pathSegments[2].isNotEmpty() }?.toString()

    /** Un id IMDb e niente altro: arriva da fuori dell'app. */
    fun titleId(text: String?): String? = text?.takeIf { Regex("tt[0-9]{5,12}").matches(it) }
}
