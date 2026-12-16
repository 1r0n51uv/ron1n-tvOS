package it.ron1n.tvos.update

// Logica presa da tvOS-Launcher (1r0n51uv/tvOS-Launcher@3190b16,
// src/com/techgenius/tvoslauncher/AppUpdater.java: cleanVersion, isNewerVersion, checkForUpdates),
// tradotta in Kotlin con OkHttp e kotlinx.serialization.

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

/** Una release su GitHub con il suo APK. */
data class Release(val version: String, val apkUrl: String, val notes: String)

/** Chiede a GitHub l'ultima release e dice se è più nuova di quella installata (ADR 0011). */
class ReleaseChecker(
    private val http: OkHttpClient,
    private val json: Json,
    private val currentVersion: String,
    private val latestUrl: String = LATEST_URL,
) {
    /** La release più nuova di quella installata, oppure null. Gli errori di rete passano al chiamante. */
    suspend fun newerRelease(): Release? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(latestUrl)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "ron1n-tvOS-Updater")
            .build()
        http.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "HTTP ${response.code}" }
            parse(response.body!!.string())
        }?.takeIf { isNewer(currentVersion, it.version) }
    }

    fun parse(body: String): Release? {
        val dto = json.decodeFromString(GithubRelease.serializer(), body)
        val apk = dto.assets.firstOrNull { it.name.endsWith(".apk", ignoreCase = true) } ?: return null
        return Release(cleanVersion(dto.tagName.ifBlank { dto.name }), apk.url, dto.body.orEmpty())
    }

    companion object {
        const val LATEST_URL = "https://api.github.com/repos/1r0n51uv/ron1n-tvOS/releases/latest"

        fun cleanVersion(v: String): String = v.trim().trimStart('v', 'V').trim()

        /** Vero se [remote] è strettamente più nuova di [current] ("2.0.4" > "2.0.3"). */
        fun isNewer(current: String, remote: String): Boolean {
            val c = cleanVersion(current)
            val r = cleanVersion(remote)
            if (r.isEmpty()) return false
            if (c.isEmpty()) return true
            val cp = c.split(Regex("[^0-9]+")).map { it.toIntOrNull() ?: 0 }
            val rp = r.split(Regex("[^0-9]+")).map { it.toIntOrNull() ?: 0 }
            for (i in 0 until maxOf(cp.size, rp.size)) {
                val cv = cp.getOrElse(i) { 0 }
                val rv = rp.getOrElse(i) { 0 }
                if (rv != cv) return rv > cv
            }
            return false
        }
    }
}

@Serializable
private data class GithubRelease(
    @SerialName("tag_name") val tagName: String = "",
    val name: String = "",
    val body: String? = null,
    val assets: List<GithubAsset> = emptyList(),
)

@Serializable
private data class GithubAsset(
    val name: String,
    @SerialName("browser_download_url") val url: String,
)
