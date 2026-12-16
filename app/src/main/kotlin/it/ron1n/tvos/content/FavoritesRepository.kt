package it.ron1n.tvos.content

import android.content.Context
import it.ron1n.tvos.core.content.Title
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** I preferiti (film e serie) della libreria (ADR 0024): una lista JSON nelle preferenze, i più recenti in cima. */
class FavoritesRepository(context: Context, private val json: Json) {
    private val prefs = context.getSharedPreferences("preferiti", Context.MODE_PRIVATE)
    private val serializer = ListSerializer(Title.serializer())
    private var cache: List<Title>? = null

    fun all(): List<Title> = cache ?: runCatching { json.decodeFromString(serializer, prefs.getString("lista", "[]").orEmpty()) }.getOrDefault(emptyList()).also { cache = it }

    fun isFavorite(t: Title) = all().any { it.id == t.id && it.type == t.type }

    /** Aggiunge o toglie; torna `true` se ora è un preferito. */
    fun toggle(t: Title): Boolean {
        val now = !isFavorite(t)
        val next = if (now) listOf(t) + all() else all().filterNot { it.id == t.id && it.type == t.type }
        cache = next
        prefs.edit().putString("lista", json.encodeToString(serializer, next)).apply()
        return now
    }

    fun export(): String = json.encodeToString(serializer, all())
    fun import(text: String) {
        val add = runCatching { json.decodeFromString(serializer, text) }.getOrDefault(emptyList())
        val merged = (all() + add).distinctBy { it.type to it.id }
        cache = merged
        prefs.edit().putString("lista", json.encodeToString(serializer, merged)).apply()
    }
}
