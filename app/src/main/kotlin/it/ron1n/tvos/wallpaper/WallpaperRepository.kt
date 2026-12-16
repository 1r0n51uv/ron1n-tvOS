package it.ron1n.tvos.wallpaper

// Reddit e cartella presi da tvOS-Launcher (1r0n51uv/tvOS-Launcher@3190b16,
// src/com/techgenius/tvoslauncher/CustomMedia.java: fetchRedditImageUrls, extractRedditPostImageUrl,
// la rotazione della cartella). Solo immagini: gli sfondi video arrivano dopo l'MVP (ADR 0014).

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Environment
import android.os.storage.StorageManager
import android.os.Build
import it.ron1n.tvos.core.log.RotatingLog
import it.ron1n.tvos.settings.AppSettings
import it.ron1n.tvos.settings.WallpaperMode
import it.ron1n.tvos.settings.WallpaperPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.booleanOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

/**
 * Lo sfondo della home (ADR 0014). Quello attuale è sempre un file sul disco
 * (`files/sfondo/attuale.jpg`), così all'avvio si legge senza rete; cartella e Reddit lo
 * cambiano ogni [ROTATE_MS] in background.
 */
class WallpaperRepository(
    private val context: Context,
    private val http: OkHttpClient,
    private val json: Json,
    private val settings: AppSettings,
    private val log: RotatingLog,
) {
    private val dir = File(context.filesDir, "sfondo")
    private val current = File(dir, "attuale.jpg")
    private val meta = File(dir, "attuale.txt")
    private val mutex = Mutex()

    /** Decodifica lo sfondo attuale alla misura dello schermo; `null` = sfondo predefinito. */
    suspend fun load(width: Int, height: Int): Bitmap? = withContext(Dispatchers.IO) {
        if (settings.current.wallpaper.mode == WallpaperMode.DEFAULT || !current.exists()) return@withContext null
        decode(current, width, height)
    }

    /**
     * Cambia lo sfondo se è il momento (o se [force]). Vero se il file è cambiato.
     * Un errore lascia lo sfondo di prima.
     */
    suspend fun refresh(force: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            val prefs = settings.current.wallpaper
            val source = sourceKey(prefs)
            val (savedSource, savedAt, _) = readMeta()
            val due = force || source != savedSource || !current.exists() ||
                (prefs.mode in ROTATING && System.currentTimeMillis() - savedAt > ROTATE_MS)
            if (!due || prefs.mode == WallpaperMode.DEFAULT) return@withLock false
            try {
                val ok = when (prefs.mode) {
                    WallpaperMode.IMAGE -> copy(File(prefs.image))
                    WallpaperMode.FOLDER -> nextFromFolder(File(prefs.folder))
                    WallpaperMode.REDDIT -> nextFromReddit(prefs.subreddits)
                    WallpaperMode.DEFAULT -> false
                }
                if (ok) writeMeta(source)
                ok
            } catch (e: Exception) {
                log.w(TAG, "sfondo non aggiornato: ${e.message}")
                false
            }
        }
    }

    /** Cartelle dove cercare immagini: Immagini, Download, DCIM e le chiavette USB. */
    fun folders(): List<File> {
        val base = listOf(Environment.DIRECTORY_PICTURES, Environment.DIRECTORY_DOWNLOADS, Environment.DIRECTORY_DCIM)
            .map { Environment.getExternalStoragePublicDirectory(it) }
        val usb = if (Build.VERSION.SDK_INT >= 30) runCatching {
            context.getSystemService(StorageManager::class.java).storageVolumes
                .filter { it.isRemovable && it.state == Environment.MEDIA_MOUNTED }
                .mapNotNull { it.directory }
        }.getOrDefault(emptyList()) else emptyList()
        return (base + usb).filter { it.isDirectory }
    }

    fun images(folder: File): List<File> =
        folder.listFiles { f -> f.isFile && f.extension.lowercase() in EXTENSIONS }?.sortedBy { it.name.lowercase() }.orEmpty()

    private fun copy(src: File): Boolean {
        if (!src.canRead()) throw IOException("non leggo ${src.path}")
        // Prima di sostituire il file si controlla che sia davvero un'immagine.
        decodeBounds(src) ?: throw IOException("non è un'immagine: ${src.name}")
        dir.mkdirs()
        val tmp = File(dir, "nuovo.tmp")
        src.inputStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
        return tmp.renameTo(current)
    }

    private fun nextFromFolder(folder: File): Boolean {
        val files = images(folder)
        if (files.isEmpty()) throw IOException("nessuna immagine in ${folder.path}")
        val last = readMeta().third
        val pick = files.filter { it.path != last }.ifEmpty { files }.random()
        return copy(pick).also { if (it) lastPicked = pick.path }
    }

    private var lastPicked = ""

    private fun nextFromReddit(subs: List<String>): Boolean {
        val urls = redditUrls(subs)
        if (urls.isEmpty()) throw IOException("Reddit non ha dato immagini")
        for (url in urls.shuffled().take(4)) {
            val ok = runCatching { download(url) }.getOrDefault(false)
            if (ok) return true
        }
        return false
    }

    private fun redditUrls(subs: List<String>): List<String> {
        val clean = subs.map { it.trim().removePrefix("/").removePrefix("r/").replace(Regex("[^A-Za-z0-9_]"), "") }
            .filter { it.isNotEmpty() }.distinct().ifEmpty { listOf("wallpapers") }.shuffled().take(3)
        val out = LinkedHashSet<String>()
        for (sub in clean) {
            // Come il launcher: prima gli archivi pubblici, poi l'API di Reddit, che spesso limita.
            val endpoints = listOf(
                "https://arctic-shift.photon-reddit.com/api/posts/search?subreddit=${sub.lowercase()}&limit=40",
                "https://www.reddit.com/r/$sub/hot.json?raw_json=1&limit=40",
            )
            for (url in endpoints) {
                val before = out.size
                runCatching { out += parseRedditListing(json.parseToJsonElement(get(url))) }
                if (out.size > before) break
            }
        }
        return out.toList()
    }

    private fun download(url: String): Boolean {
        dir.mkdirs()
        val tmp = File(dir, "nuovo.tmp")
        val req = Request.Builder().url(url).header("User-Agent", UA).build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            tmp.outputStream().use { r.body!!.byteStream().copyTo(it) }
        }
        val size = decodeBounds(tmp)
        if (size == null || size.first < 1280 || size.first < size.second) {
            tmp.delete()
            return false
        }
        return tmp.renameTo(current)
    }

    private fun get(url: String): String {
        val req = Request.Builder().url(url).header("User-Agent", UA).header("Accept", "application/json").build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            val body = r.body!!.string()
            if (body.trimStart().startsWith("<")) throw IOException("risposta non JSON")
            return body
        }
    }

    private fun sourceKey(p: WallpaperPrefs): String = when (p.mode) {
        WallpaperMode.DEFAULT -> "default"
        WallpaperMode.IMAGE -> "image:${p.image}"
        WallpaperMode.FOLDER -> "folder:${p.folder}"
        WallpaperMode.REDDIT -> "reddit:${p.subreddits.sorted().joinToString(",")}"
    }

    /** Fonte, quando è stato cambiato, ultimo file della cartella. */
    private fun readMeta(): Triple<String, Long, String> = runCatching {
        val lines = meta.readLines()
        Triple(lines[0], lines[1].toLong(), lines.getOrElse(2) { "" })
    }.getOrDefault(Triple("", 0L, ""))

    private fun writeMeta(source: String) {
        meta.writeText("$source\n${System.currentTimeMillis()}\n$lastPicked\n")
        lastPicked = ""
    }

    companion object {
        private const val TAG = "Sfondo"
        private const val UA = "android:it.ron1n.tvos:v1 (ron1n-tvOS)"
        const val ROTATE_MS = 3 * 3_600_000L
        private val ROTATING = setOf(WallpaperMode.FOLDER, WallpaperMode.REDDIT)
        val EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")

        /** Le immagini orizzontali e non NSFW di un elenco Reddit (o degli archivi che lo copiano). */
        fun parseRedditListing(root: JsonElement): List<String> {
            val posts: List<JsonElement> = when {
                root is JsonObject && root["data"] is JsonArray -> (root["data"] as JsonArray)
                root is JsonObject && root["data"] is JsonObject ->
                    ((root["data"] as JsonObject)["children"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.get("data") }.orEmpty()
                else -> emptyList()
            }
            return posts.mapNotNull { (it as? JsonObject)?.let(::imageUrl) }.distinct()
        }

        fun imageUrl(post: JsonObject): String? {
            if (post.bool("over_18") || post.bool("nsfw")) return null
            var candidate: String? = null
            val source = (((post["preview"] as? JsonObject)?.get("images") as? JsonArray)?.firstOrNull() as? JsonObject)
                ?.get("source") as? JsonObject
            if (source != null) {
                val w = (source["width"] as? JsonPrimitive)?.intOrNull ?: 0
                val h = (source["height"] as? JsonPrimitive)?.intOrNull ?: 0
                if (w in 1..<h) return null
                if (w >= 1280) candidate = (source["url"] as? JsonPrimitive)?.contentOrNull
            }
            val direct = (post["url_overridden_by_dest"] ?: post["url"]).let { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
            val lower = direct.lowercase()
            if (listOf(".jpg", ".jpeg", ".png", ".webp").any { lower.endsWith(it) } || "i.redd.it/" in lower) candidate = direct
            return candidate?.replace("&amp;", "&")?.takeIf { it.startsWith("https://") }
        }

        private fun JsonObject.bool(key: String) = (this[key] as? JsonPrimitive)?.booleanOrNull == true

        /** Larghezza e altezza senza decodificare i pixel; `null` se non è un'immagine. */
        fun decodeBounds(f: File): Pair<Int, Int>? {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.path, o)
            return if (o.outWidth > 0 && o.outHeight > 0) o.outWidth to o.outHeight else null
        }

        /** Decodifica a una misura vicina a quella dello schermo, in RGB_565 per metà memoria. */
        fun decode(f: File, width: Int, height: Int): Bitmap? {
            val (w, h) = decodeBounds(f) ?: return null
            var sample = 1
            while (w / (sample * 2) >= width && h / (sample * 2) >= height) sample *= 2
            val o = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            return BitmapFactory.decodeFile(f.path, o)
        }
    }
}
