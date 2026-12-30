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

/** Le righe di una pagina Film o Serie: l'ordine scelto (chiavi dei cataloghi) e quelli spenti. Vuoto = tutti, nell'ordine della Home. */
@Serializable
data class PageRows(val order: List<String> = emptyList(), val hidden: Set<String> = emptySet()) {
    /** [all] filtrati e ordinati: prima quelli in [order], poi gli altri com'erano. */
    fun <T> apply(all: List<T>, key: (T) -> String, includeHidden: Boolean = false): List<T> {
        val pos = order.withIndex().associate { (i, k) -> k to i }
        return all.withIndex().sortedBy { (i, t) -> pos[key(t)] ?: (order.size + i) }.map { it.value }.filter { includeHidden || key(it) !in hidden }
    }

    fun toggle(k: String) = copy(hidden = if (k in hidden) hidden - k else hidden + k)
    fun setAll(keys: List<String>, on: Boolean) = copy(hidden = if (on) hidden - keys.toSet() else hidden + keys)

    /** Sposta [k] di [by] posti nell'ordine attuale di [keys] (tutti, anche spenti). */
    fun move(keys: List<String>, k: String, by: Int): PageRows {
        val l = keys.toMutableList(); val i = l.indexOf(k); val j = i + by
        if (i < 0 || j !in l.indices) return this
        l.add(j, l.removeAt(i)); return copy(order = l)
    }
}

/** Come appaiono pannelli, widget e banner (ADR 0014). Liquid glass chiaro (il predefinito), Liquid glass scuro (lo stesso vetro velato di nero) o pannelli scuri pieni. */
@Serializable
enum class SurfaceKind { GLASS, GLASS_DARK, DARK }

/** La barra laterale: fascia nera sfumata, capsula di Liquid Glass chiaro o scuro. Non dipende dallo stile dei pannelli. */
@Serializable
enum class SidebarStyle { FADE, GLASS, GLASS_DARK }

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
    /** Salta da sola la sigla, senza premere OK (ADR 0020). */
    val autoSkip: Boolean = false,
    /** Salto automatico del riassunto; `null` solo nelle impostazioni salvate prima della 0.21.5, dove valeva [autoSkip]. */
    val autoSkipRecap: Boolean? = null,
    /** Salto automatico della fine (titoli di coda). */
    val autoSkipEnd: Boolean = false,
    /** Riconosce la sigla dall'audio mentre si guarda (ADR 0049): si indica una volta dal pannello «Salti». */
    val themeListen: Boolean = false,
    /** Sperimentale: cerca da sola il tratto che si ripete da un episodio all'altro. Vale solo con [themeListen]. */
    val themeAuto: Boolean = false,
    /** Con [themeListen], Dolby e DTS si decodificano nell'app: compressi non si possono ascoltare. */
    val themeDolby: Boolean = false,
    /** Quanto essere sicuri prima di mostrare «Salta»: indice in [it.ron1n.tvos.core.audio.Care]. */
    val themeCare: Int = 1,
    /** Passa da solo al prossimo episodio con il conto alla rovescia (ADR 0020). */
    val autoNext: Boolean = true,
    /** Quanto dura l'animazione (il riempimento) dei pulsanti «Salta» e «Prossimo episodio», in secondi; finita, il salto avviene da solo dove previsto. */
    val skipFillSeconds: Int = 8,
    /** Non più usato (0.20.9): la barra in Liquid Glass, chiara o scura come i pannelli. Ora c'è [sidebarStyle]; serve a [migrated]. */
    val sidebarGlass: Boolean = false,
    /** Lo stile della barra laterale; `null` solo nelle impostazioni salvate prima della 0.20.10. */
    val sidebarStyle: SidebarStyle? = null,
    /** «Prossimo episodio» esteso: con l'anteprima e il titolo dell'episodio, non solo stagione ed episodio. */
    val nextExtended: Boolean = false,
    /** Sfocatura del vetro del player che segue il video di continuo (frequenza adattiva); spenta: una copia ogni 3 s. */
    val liveBlur: Boolean = true,
    /** Anteprime sopra la barra di avanzamento mentre ci si sposta (ADR 0044). */
    val seekThumbs: Boolean = true,
    /** Comandi del player: 0 a sinistra con il tempo a destra sotto la barra, 1 al centro con i tempi alla fine del vetro. */
    val playerLayout: Int = 0,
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
    /** Non più usato: il fix del tasto Home (ADR 0007, 0041) dipende solo dal servizio di accessibilità acceso. */
    val homeFix: Boolean = false,
    /** «Forza tasto Home» (ADR 0042): il tasto Home apre sempre ron1n tvOS, col servizio di accessibilità acceso. */
    val forceHome: Boolean = true,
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
    /** «Continua a guardare» nell'hero: dopo qualche secondo riprende l'episodio in anteprima (al posto del trailer). */
    val heroEpisodePreview: Boolean = true,
    /** Dopo 10 s di anteprima senza tasti l'episodio passa al player a tutto schermo. */
    val heroAutoPlayer: Boolean = true,
    /** Il widget calcio si allarga sulle prossime partite da solo col focus (vero) o solo con OK (falso). */
    val sportAutoExpand: Boolean = true,
    /** Il meteo si allarga su domani e i giorni dopo da solo col focus (vero) o con OK (falso). */
    val weatherAutoExpand: Boolean = true,
    /** Colore del testo dei sottotitoli: indice in [SubtitleStyle.COLORS] (bianco, giallo, ciano, verde, grigio chiaro). */
    val subtitleColor: Int = 0,
    /** Sfondo dei sottotitoli: indice in [SubtitleStyle.BACKGROUNDS] (contorno, ombra, riquadro trasparente, riquadro pieno). */
    val subtitleBg: Int = 0,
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
    /** Il carosello delle pagine Film e Serie (chiave "MOVIE"/"SERIES"): la chiave di una riga di ron1n Metadata (o di un addon, senza); assente = di tendenza. */
    val carousels: Map<String, String> = emptyMap(),
    /** Le righe delle pagine Film e Serie (chiave "MOVIE"/"SERIES"): quali cataloghi degli addon e in che ordine (Impostazioni → Film e Serie). */
    val pageRows: Map<String, PageRows> = emptyMap(),
    /** Il layout del widget calcio della Home (vedi [it.ron1n.tvos.home.SportWidget]). */
    val footballStyle: String = "hero",
    /** Zoom dell'interfaccia in percentuale (card, testi, loghi più grandi): 100 = normale. */
    val uiZoom: Int = 100,
    /** La configurazione guidata è stata completata (o saltata). */
    val wizardDone: Boolean = false,
) {
    /** Se il prossimo episodio parte da solo: la scelta della serie ([own], «Titoli di coda» nel suo menu) vale più di quella generale. */
    fun startsNext(own: Boolean?): Boolean = own ?: autoNext

    /** Il salto automatico di un tratto ([it.ron1n.tvos.core.content.SkipSegment.kind]): sigla, riassunto o titoli di coda. */
    fun autoSkips(kind: String): Boolean = when (kind) {
        "recap" -> autoSkipRecap ?: autoSkip
        "outro", "movie-credits" -> autoSkipEnd
        else -> autoSkip
    }

    /**
     * Le scelte fatte con le versioni di prima, nel formato di adesso: la barra in vetro resta com'era, scura se lo erano i pannelli, e
     * il riassunto si salta da solo se si saltava insieme alla sigla.
     */
    fun migrated(): Settings = if (sidebarStyle != null && autoSkipRecap != null) this else copy(sidebarStyle = sidebarStyle ?: when {
        !sidebarGlass -> SidebarStyle.FADE
        surface == SurfaceKind.GLASS -> SidebarStyle.GLASS
        else -> SidebarStyle.GLASS_DARK
    }, autoSkipRecap = autoSkipRecap ?: autoSkip)
}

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
        val next = change(_state.value).migrated()
        if (next == _state.value) return
        _state.value = next
        scope.launch { store.edit { it[key] = json.encodeToString(Settings.serializer(), next) } }
    }

    private suspend fun load(): Settings {
        val raw = runCatching { store.data.first()[key] }.getOrNull() ?: return Settings().migrated()
        return runCatching { json.decodeFromString(Settings.serializer(), raw) }.getOrDefault(Settings()).migrated()
    }
}

/** Lo stile dei sottotitoli (Impostazioni → Player e pannello Sottotitoli del player). */
object SubtitleStyle {
    val COLORS = listOf(0xFFFFFFFF.toInt(), 0xFFFFE14D.toInt(), 0xFF66E0FF.toInt(), 0xFF7CF29A.toInt(), 0xFFD0D0D0.toInt())
    const val BACKGROUNDS = 4
    fun color(i: Int) = COLORS[i.mod(COLORS.size)]
}
