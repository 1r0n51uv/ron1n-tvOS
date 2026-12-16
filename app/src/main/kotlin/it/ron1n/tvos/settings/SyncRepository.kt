package it.ron1n.tvos.settings

import it.ron1n.tvos.content.AddonRepository
import it.ron1n.tvos.content.FavoritesRepository
import it.ron1n.tvos.iptv.IptvRepository
import it.ron1n.tvos.player.PlaybackPositions
import it.ron1n.tvos.plugins.PluginManager
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Il file di sync (ADR 0009): impostazioni, addon, repository di plugin, playlist IPTV, preferiti,
 * posizioni e canali preferiti, in un JSON. Le credenziali Xtream **non ci sono mai**: dopo
 * l'importazione si reinseriscono sulla TV.
 */
class SyncRepository(
    private val settings: AppSettings,
    private val addons: AddonRepository,
    private val plugins: PluginManager,
    private val iptv: IptvRepository,
    private val favorites: FavoritesRepository,
    private val positions: PlaybackPositions,
    private val json: Json,
) {
    fun export(): String = json.encodeToString(JsonObject.serializer(), buildJsonObject {
        put("versione", 1)
        put("impostazioni", json.parseToJsonElement(json.encodeToString(Settings.serializer(), settings.current)))
        put("plugin", JsonArray(plugins.repos().map { JsonPrimitive(it.url) }))
        // Solo l'indirizzo della playlist M3U: i dati dell'account Xtream restano sulla TV.
        iptv.m3uUrl()?.let { put("m3u", it) }
        put("canaliPreferiti", JsonArray(iptv.favoriteIds().map { JsonPrimitive(it) }))
        put("libreria", json.parseToJsonElement(favorites.export()))
        put("posizioni", json.parseToJsonElement(positions.export()))
    })

    /** Applica un file di sync; gli elementi che già ci sono si tengono. Torna quante cose ha importato. */
    fun import(text: String): Int {
        val o = runCatching { json.parseToJsonElement(text) as JsonObject }.getOrNull() ?: return 0
        var n = 0
        (o["impostazioni"] as? JsonObject)?.let { e ->
            runCatching { json.decodeFromJsonElement(Settings.serializer(), e) }.getOrNull()?.let { s ->
                // Si importano le preferenze di aspetto e di contenuto; la città e il fix del tasto Home dipendono dalla TV.
                settings.edit { it.copy(layout = s.layout, surface = s.surface, glass = s.glass, rows = s.rows, wallpaper = s.wallpaper, footballTeams = s.footballTeams, addons = (it.addons + s.addons).distinct()) }
                n++
            }
        }
        (o["plugin"] as? JsonArray)?.forEach { u -> u.jsonPrimitive.contentOrNull?.let { url -> if (plugins.repos().none { it.url == url }) { runBlocking { plugins.addRepo(url) }; n++ } } }
        (o["m3u"] as? JsonPrimitive)?.contentOrNull?.let { if (iptv.m3uUrl() == null && iptv.account() == null) { runBlocking { iptv.setM3u(it) }; n++ } }
        (o["canaliPreferiti"] as? JsonArray)?.forEach { c -> c.jsonPrimitive.contentOrNull?.let { if (!iptv.isFavorite(it)) { iptv.toggleFavorite(it); n++ } } }
        o["libreria"]?.let { favorites.import(json.encodeToString(JsonElement.serializer(), it)); n++ }
        o["posizioni"]?.let { positions.import(json.encodeToString(JsonElement.serializer(), it)); n++ }
        runBlocking { addons.refresh() }
        return n
    }
}
