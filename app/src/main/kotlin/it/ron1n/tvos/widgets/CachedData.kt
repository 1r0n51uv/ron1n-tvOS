package it.ron1n.tvos.widgets

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class Stamped<T>(val savedAt: Long, val data: T)

/**
 * La copia salvata di un widget (ADR 0015): si legge dal disco subito, così la home appare anche
 * senza rete, e si rinfresca in background quando è vecchia. Un file JSON per widget.
 *
 * Il file si legge la prima volta che serve, non alla creazione: [preload] lo fa fuori dal thread principale (vedi SavedHome).
 */
class CachedData<T>(
    private val file: File,
    private val serializer: KSerializer<T>,
    private val json: Json,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val stamped = Stamped.serializer(serializer)
    private val mutex = Mutex()
    private val _state by lazy { MutableStateFlow(read()) }
    val state: StateFlow<Stamped<T>?> get() = _state

    /** Legge il file se non è già stato letto. Da chiamare fuori dal thread principale. */
    fun preload() { _state }

    /** Età della copia, in millisecondi; infinita se non c'è. */
    fun age(): Long = _state.value?.let { clock() - it.savedAt } ?: Long.MAX_VALUE

    /** Rinfresca se la copia è più vecchia di [maxAgeMs]. Gli errori lasciano la copia di prima. */
    suspend fun refreshIfOlder(maxAgeMs: Long, fetch: suspend () -> T): Boolean = mutex.withLock {
        if (age() < maxAgeMs) return false
        val data = fetch()
        val value = Stamped(clock(), data)
        _state.value = value
        // Chi chiama può stare sul thread principale: un elenco di migliaia di canali non si scrive lì.
        withContext(Dispatchers.IO) { runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.path + ".tmp")
            tmp.writeText(json.encodeToString(stamped, value))
            tmp.renameTo(file)
        } }
        true
    }

    fun clear() {
        _state.value = null
        file.delete()
    }

    private fun read(): Stamped<T>? =
        runCatching { if (file.exists()) json.decodeFromString(stamped, file.readText()) else null }.getOrNull()
}
