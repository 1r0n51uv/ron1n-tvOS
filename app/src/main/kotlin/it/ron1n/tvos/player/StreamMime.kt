package it.ron1n.tvos.player

import androidx.media3.common.MimeTypes
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Che flusso è un indirizzo (HLS, DASH, MP4, MKV): dall'indirizzo stesso o chiedendo al server. Serve al player e all'anteprima di
 * «Continua a guardare» nella Home: senza, ExoPlayer non riconosce il contenitore delle playlist HLS senza `.m3u8` (es. VixCloud).
 */
object StreamMime {
    /** Il tipo quando l'indirizzo lo dice: i plugin danno spesso playlist HLS come `data:` o senza estensione. */
    fun fromUrl(url: String): String? {
        val u = url.lowercase()
        return when {
            u.startsWith("data:application/vnd.apple.mpegurl") || u.startsWith("data:application/x-mpegurl") -> MimeTypes.APPLICATION_M3U8
            u.substringBefore('?').endsWith(".m3u8") || ".m3u8" in u -> MimeTypes.APPLICATION_M3U8
            u.substringBefore('?').endsWith(".mpd") -> MimeTypes.APPLICATION_MPD
            else -> null
        }
    }

    /** Come Nuvio: Content-Type, poi i primi byte («#EXTM3U», «<MPD»). Da chiamare fuori dal thread principale. */
    fun probe(http: OkHttpClient, url: String, headers: Map<String, String>): String? = runCatching {
        val b = Request.Builder().url(url).header("Range", "bytes=0-2048")
        headers.forEach { (k, v) -> if (!k.equals("Range", true)) b.header(k, v) }
        if (headers.none { it.key.equals("User-Agent", true) }) b.header("User-Agent", "Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36 Chrome/120 Safari/537.36")
        http.newCall(b.build()).execute().use { r ->
            val ct = r.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase()
            val byType = when (ct) {
                "application/vnd.apple.mpegurl", "application/mpegurl", "application/x-mpegurl", "audio/mpegurl", "audio/x-mpegurl", "application/m3u8" -> MimeTypes.APPLICATION_M3U8
                "application/dash+xml" -> MimeTypes.APPLICATION_MPD
                "video/mp4" -> MimeTypes.VIDEO_MP4
                "video/x-matroska" -> MimeTypes.VIDEO_MATROSKA
                else -> null
            }
            byType ?: run {
                val head = r.body?.byteStream()?.use { st -> val buf = ByteArray(512); val n = st.read(buf); if (n > 0) String(buf, 0, n, Charsets.UTF_8) else "" }.orEmpty().trimStart().lowercase()
                when { head.startsWith("#extm3u") -> MimeTypes.APPLICATION_M3U8; head.startsWith("<?xml") && "<mpd" in head -> MimeTypes.APPLICATION_MPD; else -> null }
            }
        }
    }.getOrNull()
}
