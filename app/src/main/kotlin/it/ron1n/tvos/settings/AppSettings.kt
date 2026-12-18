package it.ron1n.tvos.settings

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Come appaiono pannelli, widget e banner (ADR 0014). */
@Serializable
enum class SurfaceKind { GLASS, DARK }

/** Da dove arriva lo sfondo (ADR 0014). */
@Serializable
enum class WallpaperMode { DEFAULT, IMAGE, FOLDER, REDDIT }

@Serializable
data class WallpaperPrefs(
    val mode: WallpaperMode = WallpaperMode.DEFAULT,
    /** Immagine scelta (modo IMAGE). */
    val image: String = "",
    /** Cartella da cui ruotare (modo FOLDER). */
    val folder: String = "",
    val subreddits: List<String> = listOf("wallpapers", "EarthPorn"),
)

/** Ordine e righe nascoste di un layout della home (ADR 0013). Vuoto = ordine del layout. */
@Serializable
data class RowPrefs(val order: List<String> = emptyList(), val hidden: Set<String> = emptySet())

/** Liquid Glass (ADR 0029): rifrazione 0-3, luce sul bordo 0-2, tinta 0-2. Di default marcato (ADR 0032). */
@Serializable
data class GlassPrefs(val refraction: Int = 3, val rim: Int = 2, val tint: Int = 1)

/** Come reagisce una locandina al focus (ADR 0032): si allarga mostrando lo sfondo (Nuvio) o si ingrandisce (Apple TV). */
@Serializable
enum class FocusStyle { WIDE, APPLE }

/** Il carattere dell'interfaccia (ADR 0032). SF Pro di Apple non si può includere: Inter è il più vicino. */
@Serializable
enum class FontChoice { INTER, MANROPE, OUTFIT, SYSTEM }

@Serializable
data class Place(val name: String, val lat: Double, val lon: Double)

/**
 * Tutte le impostazioni della Fase 1. Sono un solo JSON: si leggono in un colpo all'avvio e
 * finiranno così come sono nel file di sync (ADR 0009). `profileId` è sempre "default" (ADR 0008).
 */
@Serializable
data class Settings(
    val profileId: String = "default",
    val surface: SurfaceKind = SurfaceKind.GLASS,
    val glass: GlassPrefs = GlassPrefs(),
    /** Salta da solo intro e titoli, senza premere OK (ADR 0020). */
    val autoSkip: Boolean = false,
    /** Passa da solo al prossimo episodio con il conto alla rovescia (ADR 0020). */
    val autoNext: Boolean = true,
    /** Sfocatura del vetro del player che segue il video di continuo (frequenza adattiva); spenta: una copia ogni 3 s. */
    val liveBlur: Boolean = true,
    val focusStyle: FocusStyle = FocusStyle.WIDE,
    val font: FontChoice = FontChoice.INTER,
    val rows: Map<String, RowPrefs> = emptyMap(),
    /** Pacchetti nel dock, in ordine. `null` finché non lo si riempie la prima volta. */
    val dock: List<String>? = null,
    val wallpaper: WallpaperPrefs = WallpaperPrefs(),
    /** Città scelta a mano; `null` = posizione dalla rete. */
    val weatherPlace: Place? = null,
    val footballTeams: List<String> = listOf("Napoli"),
    /** Indirizzi degli addon Stremio aggiunti dall'utente (ADR 0016). Cinemeta e TMDB it-IT sono sempre presenti. */
    val addons: List<String> = emptyList(),
    /**
     * Fix del tasto Home su Fire TV (ADR 0007). Spento: per ora l'app convive con tvOS-Launcher,
     * che resta la home (scelta del 2026-12-16).
     */
    val homeFix: Boolean = false,
    /** Widget (meteo, calcio, memoria) sempre visibili sulla home, anche scorrendo le righe. */
    val widgetsAlways: Boolean = false,
    /** Dopo quanti ms col focus fermo su una locandina si allarga (stile largo, come Nuvio). 0 = subito. */
    val cardDelayMs: Int = 600,
    /** Trailer nello sfondo della home dopo qualche secondo di focus fermo su un titolo. */
    val trailerAuto: Boolean = true,
    val trailerDelaySec: Int = 7,
    val trailerSound: Boolean = false,
    /** Salvaschermo con le immagini dei titoli dopo qualche minuto senza tasti. */
    val screensaver: Boolean = true,
    val screensaverMinutes: Int = 5,
    /** Dimensione dei sottotitoli in percentuale (100 = normale). */
    val subtitleSize: Int = 100,
    /** Il nome con cui la home ti saluta; vuoto = solo «Bentornato». */
    val userName: String = "",
    /** Addon spenti (indirizzo normalizzato): restano installati ma non si interrogano. */
    val addonsOff: Set<String> = emptySet(),
    /** Interruttore generale dei plugin. */
    val pluginsOn: Boolean = true,
    /** Margine di sicurezza: molte TV tagliano i bordi (overscan), l'interfaccia si rimpicciolisce a questa percentuale. */
    val safeMargin: Int = 100,
    /** Campionati attivi nel widget sport (codici ESPN); vuoto = tutti. */
    val leagues: Set<String> = emptySet(),
    /** Sfoca le anteprime degli episodi non ancora visti (niente spoiler). */
    val blurUnseen: Boolean = false,
    /** Cosa mostra il carosello in alto: mix (film e serie in tendenza), movies, series, library, recs. Non più usato: la Home non ha il carosello (ADR 0036). */
    val heroSource: String = "mix",
    /** Il carosello delle pagine Film e Serie (chiave "MOVIE"/"SERIES"): la chiave di un catalogo di un addon; assente = in tendenza su TMDB. */
    val carousels: Map<String, String> = emptyMap(),
    /** Il layout del widget calcio della Home (vedi [it.ron1n.tvos.home.SportWidget]). */
    val footballStyle: String = "hero",
    /** Zoom dell'interfaccia in percentuale (card, testi, loghi più grandi): 100 = normale. */
    val uiZoom: Int = 100,
    /** La configurazione guidata è stata completata (o saltata). */
    val wizardDone: Boolean = false,
)

/**
 * Impostazioni su DataStore (ADR 0006). In memoria c'è sempre la copia attuale, così la home la
 * legge senza aspettare; ogni modifica si salva su disco in background.
 */
class AppSettings(context: Context, private val json: Json) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val store = PreferenceDataStoreFactory.create(
        produceFile = { context.preferencesDataStoreFile("impostazioni") },
    )
    private val key = stringPreferencesKey("settings")

    private val _state = MutableStateFlow(runBlocking { load() })
    val state: StateFlow<Settings> = _state
    val current: Settings get() = _state.value

    fun edit(change: (Settings) -> Settings) {
        val next = change(_state.value)
        if (next == _state.value) return
        _state.value = next
        scope.launch { store.edit { it[key] = json.encodeToString(Settings.serializer(), next) } }
    }

    private suspend fun load(): Settings {
        val raw = runCatching { store.data.first()[key] }.getOrNull() ?: return Settings()
        return runCatching { json.decodeFromString(Settings.serializer(), raw) }.getOrDefault(Settings())
    }
}
