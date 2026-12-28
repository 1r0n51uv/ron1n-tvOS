package it.ron1n.tvos.home

import it.ron1n.tvos.settings.RowPrefs

/** I moduli riga della home (ADR 0013). Le righe di contenuti arrivano dalla Fase 2. */
enum class RowType {
    /** Carosello di titoli consigliati. */
    BANNER,
    /** Continua a guardare (per ora con dati finti, veri dalla Fase 5). */
    CONTINUE,
    /** Dock delle app, "Altre app" e Impostazioni. */
    APPS,
    /** Ingressi HDMI e USB. Si nasconde da sola se la TV non ne ha. */
    SOURCES,
    /** Film in tendenza da TMDB. Si nasconde da sola finché non ci sono dati. */
    MOVIES,
    /** Serie in tendenza da TMDB. Si nasconde da sola finché non ci sono dati. */
    SERIES,
    /** Righe di consigli da un addon (Recommendr): «Per te» e i primi cataloghi tematici. */
    REC1, REC2, REC3, REC4, REC5, REC6, REC7, REC8, REC9, REC10, REC11, REC12, REC13, REC14, REC15, REC16, REC17, REC18, REC19, REC20, REC21, REC22, REC23, REC24, REC25, REC26, REC27, REC28, REC29, REC30,
    REC31, REC32, REC33, REC34, REC35, REC36, REC37, REC38, REC39, REC40, REC41, REC42, REC43, REC44, REC45, REC46, REC47, REC48, REC49, REC50,
    REC51, REC52, REC53, REC54, REC55, REC56, REC57, REC58, REC59, REC60,
    /** I preferiti (film e serie) della libreria. Si nasconde da sola se è vuota. */
    LIBRARY,
    /** I canali preferiti (IPTV). Si nasconde da sola se non ce ne sono. */
    CHANNELS,
    /** Cosa danno ora i canali preferiti (guida XMLTV). */
    ON_AIR,
    /** Episodi e film in uscita, e le prossime partite delle squadre preferite. */
    UPCOMING,
    /** Episodi usciti da poco delle serie seguite, non ancora visti. Non è una riga a sé nelle impostazioni: sta dove sta [ON_AIR]. */
    NEW_EPISODES,
}

/** Un layout è solo una lista ordinata di righe (ADR 0013). Resta solo il template moderno (ADR 0028): barra a sinistra, hero, widget a destra. */
data class HomeLayout(
    val id: String,
    val rows: List<RowType>,
    /** Altezza del banner in frazione dello schermo. */
    val bannerHeight: Float = 0.5f,
)

object HomeLayouts {
    /** Le righe dei cataloghi degli addon: stanno sempre unite in un blocco (che si sposta e si nasconde insieme). */
    val RECS = RowType.entries.filter { it.name.startsWith("REC") }

    // Le righe «Film/Serie in tendenza» (TMDB) sono tolte: duplicavano i cataloghi degli addon, che sono le righe di Nuvio.
    // Niente carosello: la prima riga è «Continua a guardare» con l'hero sopra; il carosello sta in Film e Serie (ADR 0036).
    val TV = HomeLayout("tv", listOf(RowType.CONTINUE, RowType.UPCOMING, RowType.ON_AIR, RowType.CHANNELS, RowType.LIBRARY) + RECS + listOf(RowType.APPS, RowType.SOURCES), bannerHeight = 0.60f)

    /** L'unica home: le alternative (Cinema, Widget, Scena) sono state tolte. */
    val DEFAULT = TV

    /**
     * Le righe da mostrare: l'ordine salvato dall'utente (le righe nuove del layout in fondo,
     * quelle sconosciute ignorate), senza le nascoste.
     */
    fun visibleRows(layout: HomeLayout, prefs: RowPrefs?): List<RowType> =
        orderedRows(layout, prefs).filterNot { prefs?.hidden?.contains(it.name) == true || (it in RECS && prefs?.hidden?.contains(RowType.REC1.name) == true) }

    /** «Nuovi episodi» prende il posto di «In onda ora» (che resta sopra solo durante un evento): la segue ovunque, nascosta con lei. */
    fun withNewEpisodes(rows: List<RowType>): List<RowType> = rows.flatMap { if (it == RowType.ON_AIR) listOf(it, RowType.NEW_EPISODES) else listOf(it) }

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
