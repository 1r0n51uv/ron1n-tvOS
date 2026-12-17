package it.ron1n.tvos.home

import it.ron1n.tvos.settings.RowPrefs

/** I moduli riga della home (ADR 0013). Le righe di contenuti arrivano dalla Fase 2. */
enum class RowType {
    /** Carosello di titoli consigliati. */
    BANNER,
    /** Orologio grande con data e meteo, al posto del banner nel layout "Scena". */
    CLOCK,
    /** Continua a guardare (per ora con dati finti, veri dalla Fase 5). */
    CONTINUE,
    /** Dock delle app, "Altre app" e Impostazioni. */
    APPS,
    /** Widget Meteo e Calcio. */
    WIDGETS,
    /** Ingressi HDMI e USB. Si nasconde da sola se la TV non ne ha. */
    SOURCES,
    /** Film in tendenza da TMDB. Si nasconde da sola finché non ci sono dati. */
    MOVIES,
    /** Serie in tendenza da TMDB. Si nasconde da sola finché non ci sono dati. */
    SERIES,
    /** Righe di consigli da un addon (Recommendr): «Per te» e i primi cataloghi tematici. */
    REC1, REC2, REC3, REC4, REC5, REC6, REC7, REC8, REC9, REC10, REC11, REC12,
    /** I preferiti (film e serie) della libreria. Si nasconde da sola se è vuota. */
    LIBRARY,
    /** I canali preferiti (IPTV). Si nasconde da sola se non ce ne sono. */
    CHANNELS,
    /** Cosa danno ora i canali preferiti (guida XMLTV). */
    ON_AIR,
    /** Episodi nuovi e in uscita delle serie seguite. */
    UPCOMING,
}

/** Un layout è solo una lista ordinata di righe (ADR 0013). */
data class HomeLayout(
    val id: String,
    val rows: List<RowType>,
    /** Altezza del banner in frazione dello schermo. */
    val bannerHeight: Float = 0.5f,
    /** Orologio piccolo in alto a destra. */
    val smallClock: Boolean = true,
    /** Barra a sinistra, widget a destra e icone in alto: il template della home (ADR 0028). */
    val chrome: Boolean = false,
)

object HomeLayouts {
    /** Il template: barra a sinistra, banner \"In riproduzione\", Continua a guardare e app; widget a destra. */
    /** Le righe dei cataloghi degli addon: stanno sempre unite in un blocco (che si sposta e si nasconde insieme). */
    val RECS = RowType.entries.filter { it.name.startsWith("REC") }

    val TV = HomeLayout("tv", listOf(RowType.BANNER, RowType.CONTINUE, RowType.UPCOMING, RowType.ON_AIR, RowType.CHANNELS, RowType.LIBRARY) + RECS + listOf(RowType.MOVIES, RowType.SERIES, RowType.APPS, RowType.SOURCES), bannerHeight = 0.60f, smallClock = false, chrome = true)

    /** Banner grande in alto, poi app, widget e sorgenti. */
    val CINEMA = HomeLayout("cinema", listOf(RowType.BANNER, RowType.APPS, RowType.WIDGETS, RowType.SOURCES))

    /** Banner più basso, widget subito sotto, poi app. */
    val WIDGET = HomeLayout(
        "widget", listOf(RowType.BANNER, RowType.WIDGETS, RowType.APPS, RowType.SOURCES), bannerHeight = 0.36f,
    )

    /** Come la Night Scene del launcher: orologio grande al posto del banner, poi app e widget. */
    val SCENE = HomeLayout(
        "scena", listOf(RowType.CLOCK, RowType.APPS, RowType.WIDGETS, RowType.SOURCES, RowType.BANNER),
        bannerHeight = 0.36f, smallClock = false,
    )

    val ALL = listOf(TV, CINEMA, WIDGET, SCENE)
    val DEFAULT = TV

    fun byId(id: String): HomeLayout = ALL.firstOrNull { it.id == id } ?: DEFAULT

    /**
     * Le righe da mostrare: l'ordine salvato dall'utente (le righe nuove del layout in fondo,
     * quelle sconosciute ignorate), senza le nascoste.
     */
    fun visibleRows(layout: HomeLayout, prefs: RowPrefs?): List<RowType> =
        orderedRows(layout, prefs).filterNot { prefs?.hidden?.contains(it.name) == true || (it in RECS && prefs?.hidden?.contains(RowType.REC1.name) == true) }

    /** L'ordine con il blocco dei cataloghi dopo REC1 (le altre posizioni REC si ricavano sempre da lì). */
    fun orderedRows(layout: HomeLayout, prefs: RowPrefs?): List<RowType> =
        collapsedRows(layout, prefs).flatMap { if (it == RowType.REC1) RECS else listOf(it) }

    /** Come [orderedRows] ma con il blocco dei cataloghi come una voce sola (REC1): è quello che si mostra e si sposta nelle impostazioni. */
    fun collapsedRows(layout: HomeLayout, prefs: RowPrefs?): List<RowType> {
        val saved = prefs?.order.orEmpty().mapNotNull { name -> layout.rows.firstOrNull { it.name == name } }.filter { it !in RECS || it == RowType.REC1 }
        val rest = layout.rows.filter { it !in saved && (it !in RECS || it == RowType.REC1) }
        // Un ordine salvato prima dei 12 cataloghi può non avere REC1 ma altre REC: il blocco resta dove stava la prima REC.
        return saved.distinct() + rest
    }

    /** Sposta [row] di [delta] posizioni tra quelle visibili; le nascoste restano dove sono. */
    fun move(layout: HomeLayout, prefs: RowPrefs?, row: RowType, delta: Int): RowPrefs {
        val all = collapsedRows(layout, prefs).toMutableList()
        val visible = all.filterNot { prefs?.hidden?.contains(it.name) == true }
        val from = visible.indexOf(row)
        val to = (from + delta).coerceIn(0, visible.lastIndex)
        if (from < 0 || from == to) return prefs ?: RowPrefs()
        val other = visible[to]
        val i = all.indexOf(row)
        val j = all.indexOf(other)
        all[i] = other
        all[j] = row
        return RowPrefs(all.map { it.name }, prefs?.hidden.orEmpty())
    }

    fun hide(layout: HomeLayout, prefs: RowPrefs?, row: RowType): RowPrefs =
        RowPrefs(collapsedRows(layout, prefs).map { it.name }, prefs?.hidden.orEmpty() + row.name)

    /** Nasconde la riga se è visibile, la rimostra se è nascosta. */
    fun toggleHidden(layout: HomeLayout, prefs: RowPrefs?, row: RowType): RowPrefs {
        val hidden = prefs?.hidden.orEmpty()
        return RowPrefs(collapsedRows(layout, prefs).map { it.name }, if (row.name in hidden) hidden - row.name else hidden + row.name)
    }
}
