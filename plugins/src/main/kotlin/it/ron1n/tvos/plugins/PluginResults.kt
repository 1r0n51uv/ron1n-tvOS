package it.ron1n.tvos.plugins

import android.util.Log
import com.google.gson.Gson

private const val TAG = "PluginRuntime"

/** Legge il JSON che un plugin restituisce: le fonti con intestazioni e sottotitoli. */
internal class PluginResults(private val gson: Gson) {

    fun parseJsonResults(json: String): List<LocalScraperResult> {
        return try {
            // Niente TypeToken: il tipo generico si legge a runtime e R8 lo toglie dalla build di release (0.25.0: nessun plugin dava fonti).
            val results: List<*>? = gson.fromJson(json, List::class.java)
            results?.mapNotNull { it as? Map<*, *> }?.mapNotNull { item ->
                // Handle URL - could be string or object with url property
                val urlValue = item["url"]
                val url = when (urlValue) {
                    is String -> urlValue.takeIf { it.isNotBlank() && !it.contains("[object") }
                    is Map<*, *> -> (urlValue["url"] as? String)?.takeIf { it.isNotBlank() }
                    else -> null
                } ?: return@mapNotNull null
                
                // Parse headers if present
                val headersValue = item["headers"]
                val headers: Map<String, String>? = when (headersValue) {
                    is Map<*, *> -> headersValue.entries
                        .filter { it.key is String && it.value is String }
                        .associate { (it.key as String) to (it.value as String) }
                        .takeIf { it.isNotEmpty() }
                    else -> null
                }
                
                LocalScraperResult(
                    title = item["title"]?.toString()?.takeIf { !it.contains("[object") } 
                        ?: item["name"]?.toString()?.takeIf { !it.contains("[object") } 
                        ?: "Unknown",
                    name = item["name"]?.toString()?.takeIf { !it.contains("[object") },
                    url = url,
                    quality = item["quality"]?.toString()?.takeIf { !it.contains("[object") },
                    size = item["size"]?.toString()?.takeIf { !it.contains("[object") },
                    language = item["language"]?.toString()?.takeIf { !it.contains("[object") },
                    provider = item["provider"]?.toString()?.takeIf { !it.contains("[object") },
                    type = item["type"]?.toString()?.takeIf { !it.contains("[object") },
                    seeders = (item["seeders"] as? Number)?.toInt(),
                    peers = (item["peers"] as? Number)?.toInt(),
                    infoHash = item["infoHash"]?.toString()?.takeIf { !it.contains("[object") },
                    headers = headers,
                    subtitles = parseSubtitles(item["subtitles"]),
                    audioDelayMs = ((item["behaviorHints"] as? Map<*, *>)?.get("audioDelayMs") as? Number)
                        .let { (it as? Number)?.toInt()?.takeIf { v -> v != 0 } },
                    audioDelayLanguage = ((item["behaviorHints"] as? Map<*, *>)?.get("audioDelayLanguage") as? String)
                        .let { it?.takeIf { v -> v.isNotBlank() } },
                    clearKeys = (item["behaviorHints"] as? Map<*, *>)?.get("clearKeys") as? String
                )
            }?.filter { it.url.isNotBlank() } ?: emptyList()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse results: ${e.message}", e)
            emptyList()
        }
    }

    private fun parseSubtitles(raw: Any?): List<PluginSubtitle> {
        val list = raw as? List<*> ?: return emptyList()
        return list.mapNotNull { entry ->
            val obj = entry as? Map<*, *> ?: return@mapNotNull null
            fun clean(value: Any?): String? =
                value?.toString()?.takeIf { it.isNotBlank() && !it.contains("[object") }
            val url = clean(obj["url"]) ?: return@mapNotNull null
            val rawHeaders = obj["headers"] as? Map<*, *>
            val headers = rawHeaders?.mapNotNull { (k, v) ->
                val kStr = clean(k) ?: return@mapNotNull null
                val vStr = clean(v) ?: return@mapNotNull null
                kStr to vStr
            }?.toMap()?.ifEmpty { null }

            PluginSubtitle(
                id = clean(obj["id"]) ?: url,
                url = url,
                lang = clean(obj["language"]) ?: clean(obj["lang"]) ?: "Unknown",
                addonName = clean(obj["name"]) ?: "Plugin",
                addonLogo = null,
                isStreamProvided = true,
                headers = headers
            )
        }
    }
}
