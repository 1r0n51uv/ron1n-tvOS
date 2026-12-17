package it.ron1n.tvos.core.nuvio

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/** Il codice da inserire su nuvio.tv/link per collegare questo dispositivo. */
data class DeviceLogin(val deviceCode: String, val userCode: String, val verifyUrl: String, val expiresAt: String, val pollSeconds: Int)

/** Le chiavi di una sessione: [expiresAtMs] è quando scade il token di accesso. */
/** Un profilo dell'account Nuvio: i dati (progressi, libreria, addon, plugin) sono per profilo; alcuni profili usano addon/plugin del principale. */
data class NuvioProfile(val index: Int, val name: String, val usesPrimaryAddons: Boolean = false, val usesPrimaryPlugins: Boolean = false)

data class NuvioSession(val accessToken: String, val refreshToken: String, val expiresAtMs: Long)

data class NuvioAddon(val url: String, val name: String, val enabled: Boolean)
data class NuvioPlugin(val url: String, val name: String, val enabled: Boolean)

/** Un elemento della libreria di Nuvio: [id] è l'id IMDb (`tt…`) o un altro id degli addon. */
data class NuvioLibraryItem(
    val id: String, val type: String, val name: String, val poster: String, val background: String,
    val description: String, val releaseInfo: String, val imdbRating: Double, val addedAt: Long,
)

/** Dove sei arrivato in un titolo, come lo conserva Nuvio: posizione e durata in millisecondi. */
data class NuvioProgress(
    val contentId: String, val contentType: String, val videoId: String, val season: Int?, val episode: Int?,
    val position: Long, val duration: Long, val lastWatched: Long, val progressKey: String,
)

/**
 * Il collegamento all'account Nuvio (ADR 0033), per non gestire noi addon, plugin e libreria:
 * il backend di Nuvio è Supabase. Il login è quello a codice di nuvio.tv/link (la stessa cosa del
 * QR di Nuvio TV); poi si leggono le tabelle dell'utente. Sola lettura: le modifiche si fanno in
 * Nuvio. [baseUrl] e [anonKey] stanno in `local.properties` / secret della CI, mai in git.
 */
class NuvioAccount(private val http: OkHttpClient, private val json: Json, baseUrl: String, private val anonKey: String, val linkPage: String = "https://nuvio.tv/link") {
    private val base = baseUrl.trim().trimEnd('/')
    val enabled get() = base.isNotEmpty() && anonKey.isNotEmpty()

    suspend fun start(nonce: String, deviceName: String): Result<DeviceLogin> = runCatching {
        val body = call("/rest/v1/rpc/start_device_login_session", buildJsonObject {
            put("p_device_nonce", nonce); put("p_redirect_base_url", linkPage); put("p_device_type", "tv"); put("p_device_name", deviceName)
        })
        parseLogin(body) ?: throw IOException("risposta vuota da Nuvio")
    }

    /** Stato del codice: `pending`, `approved`, `expired`, `used`, `cancelled`. */
    suspend fun poll(code: String, nonce: String): Result<String> = runCatching {
        parsePollStatus(call("/rest/v1/rpc/poll_tv_login_session", buildJsonObject { put("p_code", code); put("p_device_nonce", nonce) }))
    }

    suspend fun exchange(code: String, nonce: String): Result<NuvioSession> = runCatching {
        parseSession(call("/functions/v1/tv-logins-exchange", buildJsonObject { put("code", code); put("device_nonce", nonce) }))
    }

    suspend fun refresh(refreshToken: String): Result<NuvioSession> = runCatching {
        parseSession(call("/auth/v1/token?grant_type=refresh_token", buildJsonObject { put("refresh_token", refreshToken) }))
    }

    /** I profili dell'account (il primo è il principale). */
    suspend fun profiles(token: String): List<NuvioProfile> = parseProfiles(call("/rest/v1/rpc/sync_pull_profiles", buildJsonObject {}, token))

    /** L'utente a cui appartengono i dati (se questo dispositivo è collegato a un altro, quello). */
    suspend fun owner(token: String): String = parseOwner(call("/rest/v1/rpc/get_sync_owner", buildJsonObject {}, token))

    suspend fun addons(token: String, owner: String, profile: Int = 1): List<NuvioAddon> =
        parseAddons(get("/rest/v1/addons?user_id=eq.$owner&profile_id=eq.$profile&select=url,name,enabled,sort_order&order=sort_order.asc", token))

    suspend fun plugins(token: String, owner: String, profile: Int = 1): List<NuvioPlugin> =
        parsePlugins(get("/rest/v1/plugins?user_id=eq.$owner&profile_id=eq.$profile&select=url,name,enabled,sort_order&order=sort_order.asc", token))

    /** Le righe complete degli addon (tutti i campi), per riscriverle cambiando solo quello che serve. */
    suspend fun addonRows(token: String, owner: String, profile: Int = 1): List<JsonObject> =
        rows(get("/rest/v1/addons?user_id=eq.$owner&profile_id=eq.$profile&select=*&order=sort_order.asc", token))

    suspend fun pluginRows(token: String, owner: String, profile: Int = 1): List<JsonObject> =
        rows(get("/rest/v1/plugins?user_id=eq.$owner&profile_id=eq.$profile&select=*&order=sort_order.asc", token))

    /** Riscrive l'elenco degli addon dell'account (come Nuvio: url, ordine, acceso, nome). Ritorna solo a scrittura riuscita. */
    suspend fun pushAddons(token: String, rows: List<JsonObject>, originClientId: String, profile: Int = 1) {
        call("/rest/v1/rpc/sync_push_addons", buildJsonObject {
            put("p_addons", JsonArray(rows.mapIndexed { i, r ->
                buildJsonObject {
                    put("url", r.str("url")); put("sort_order", i)
                    put("enabled", (r["enabled"] as? JsonPrimitive)?.booleanOrNull ?: true)
                    r.str("name").takeIf { it.isNotBlank() }?.let { put("name", it) }
                }
            }))
            put("p_profile_id", profile)
            put("p_origin_client_id", originClientId)
        }, token)
    }

    suspend fun pushPlugins(token: String, rows: List<JsonObject>, originClientId: String, profile: Int = 1) {
        call("/rest/v1/rpc/sync_push_plugins", buildJsonObject {
            put("p_plugins", JsonArray(rows.mapIndexed { i, r ->
                buildJsonObject {
                    put("url", r.str("url")); put("name", r.str("name"))
                    put("enabled", (r["enabled"] as? JsonPrimitive)?.booleanOrNull ?: true)
                    put("sort_order", i)
                    r.str("repo_type").takeIf { it.isNotBlank() }?.let { put("repo_type", it) }
                }
            }))
            put("p_profile_id", profile)
            put("p_origin_client_id", originClientId)
        }, token)
    }

    /** La libreria, a pagine da 200 (limite di sicurezza: 2000 elementi). */
    suspend fun library(token: String, profile: Int = 1): List<NuvioLibraryItem> {
        val all = mutableListOf<NuvioLibraryItem>()
        var offset = 0
        while (offset < 2000) {
            val page = parseLibrary(call("/rest/v1/rpc/sync_pull_library", buildJsonObject { put("p_profile_id", profile); put("p_limit", 200); put("p_offset", offset) }, token))
            all += page
            if (page.size < 200) break
            offset += 200
        }
        return all
    }

    /** I progressi di visione («Continua a guardare») dell'account, i più recenti per primi. */
    suspend fun watchProgress(token: String, profile: Int = 1, limit: Int = 200): List<NuvioProgress> =
        parseProgress(call("/rest/v1/rpc/sync_pull_watch_progress", buildJsonObject { put("p_profile_id", profile); put("p_limit", limit) }, token))

    /** Scrive i progressi su Nuvio con le stesse chiavi che usa l'app (`ttXXX` o `ttXXX_s1e2`). */
    suspend fun pushWatchProgress(token: String, entries: List<NuvioProgress>, originClientId: String, profile: Int = 1) {
        if (entries.isEmpty()) return
        call("/rest/v1/rpc/sync_push_watch_progress", buildJsonObject {
            put("p_entries", JsonArray(entries.map { e ->
                buildJsonObject {
                    put("content_id", e.contentId); put("content_type", e.contentType); put("video_id", e.videoId)
                    e.season?.let { put("season", it) }; e.episode?.let { put("episode", it) }
                    put("position", e.position); put("duration", e.duration); put("last_watched", e.lastWatched); put("progress_key", e.progressKey)
                }
            }))
            put("p_profile_id", profile)
            put("p_origin_client_id", originClientId)
        }, token)
    }

    /** Toglie dei progressi dall'account (come «Rimuovi» da «Continua a guardare» in Nuvio); le chiavi sono quelle di Nuvio (`ttXXX` o `ttXXX_s1e2`). */
    suspend fun deleteWatchProgress(token: String, keys: List<String>, originClientId: String, profile: Int = 1) {
        if (keys.isEmpty()) return
        call("/rest/v1/rpc/sync_delete_watch_progress", buildJsonObject {
            put("p_keys", JsonArray(keys.map { JsonPrimitive(it) }))
            put("p_profile_id", profile)
            put("p_origin_client_id", originClientId)
        }, token)
    }

    private suspend fun call(path: String, body: JsonObject, token: String? = null): String = send(path, token) { post(body.toString().toRequestBody(JSON)) }
    private suspend fun get(path: String, token: String): String = send(path, token) { get() }

    private suspend fun send(path: String, token: String?, build: Request.Builder.() -> Request.Builder): String = withContext(Dispatchers.IO) {
        if (!enabled) throw IOException("Nuvio non configurato in questa build")
        val req = Request.Builder().url(base + path).header("apikey", anonKey).header("Authorization", "Bearer ${token ?: anonKey}")
            .header("Content-Type", "application/json").build(build)
        http.newCall(req).execute().use { r ->
            val text = r.body?.string().orEmpty()
            // Mai le chiavi nei messaggi d'errore.
            if (!r.isSuccessful) throw IOException("Nuvio ${path.substringBefore('?')}: HTTP ${r.code}")
            text
        }
    }

    private fun Request.Builder.build(f: Request.Builder.() -> Request.Builder) = f().build()

    companion object {
        private val JSON = "application/json".toMediaType()
        private val parser = Json { ignoreUnknownKeys = true }

        private fun JsonObject.str(k: String) = this[k]?.let { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
        private fun rows(text: String): List<JsonObject> = (parser.parseToJsonElement(text) as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()

        fun parseLogin(text: String): DeviceLogin? = rows(text).firstOrNull()?.let {
            val device = it.str("device_code").ifEmpty { it.str("code") }
            if (device.isEmpty()) null
            else DeviceLogin(device, it.str("user_code").ifEmpty { device }, it.str("verification_uri_complete").ifEmpty { it.str("web_url") },
                it.str("expires_at"), (it["poll_interval_seconds"] as? JsonPrimitive)?.intOrNull ?: 3)
        }

        fun parsePollStatus(text: String): String = rows(text).firstOrNull()?.str("status")?.lowercase().orEmpty()

        fun parseSession(text: String, now: Long = System.currentTimeMillis()): NuvioSession {
            val o = parser.parseToJsonElement(text).jsonObject
            val access = o.str("access_token"); val refresh = o.str("refresh_token")
            if (access.isEmpty() || refresh.isEmpty()) throw IOException("sessione Nuvio incompleta")
            val ttl = (o["expires_in"] as? JsonPrimitive)?.longOrNull ?: 3600L
            return NuvioSession(access, refresh, now + ttl * 1000)
        }

        /** `get_sync_owner` risponde con una stringa JSON (l'id utente). */
        fun parseOwner(text: String): String = parser.parseToJsonElement(text).jsonPrimitive.content

        fun parseProfiles(text: String) = rows(text).filter { (it["profile_index"] as? JsonPrimitive)?.intOrNull != null }.map {
            NuvioProfile((it["profile_index"] as JsonPrimitive).intOrNull!!, it.str("name"), (it["uses_primary_addons"] as? JsonPrimitive)?.booleanOrNull ?: false, (it["uses_primary_plugins"] as? JsonPrimitive)?.booleanOrNull ?: false)
        }.sortedBy { it.index }

        fun parseAddons(text: String) = rows(text).filter { it.str("url").isNotEmpty() }
            .map { NuvioAddon(it.str("url"), it.str("name"), (it["enabled"] as? JsonPrimitive)?.booleanOrNull ?: true) }

        fun parsePlugins(text: String) = rows(text).filter { it.str("url").isNotEmpty() }
            .map { NuvioPlugin(it.str("url"), it.str("name"), (it["enabled"] as? JsonPrimitive)?.booleanOrNull ?: true) }

        fun parseProgress(text: String) = rows(text).filter { it.str("content_id").isNotEmpty() }.map {
            NuvioProgress(it.str("content_id"), it.str("content_type"), it.str("video_id"),
                (it["season"] as? JsonPrimitive)?.intOrNull, (it["episode"] as? JsonPrimitive)?.intOrNull,
                (it["position"] as? JsonPrimitive)?.longOrNull ?: 0L, (it["duration"] as? JsonPrimitive)?.longOrNull ?: 0L,
                (it["last_watched"] as? JsonPrimitive)?.longOrNull ?: 0L, it.str("progress_key"))
        }

        fun parseLibrary(text: String) = rows(text).filter { it.str("content_id").isNotEmpty() }.map {
            NuvioLibraryItem(it.str("content_id"), it.str("content_type"), it.str("name"), it.str("poster"), it.str("background"), it.str("description"),
                it.str("release_info"), (it["imdb_rating"] as? JsonPrimitive)?.doubleOrNull ?: 0.0, (it["added_at"] as? JsonPrimitive)?.longOrNull ?: 0L)
        }
    }
}
