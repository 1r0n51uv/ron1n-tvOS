package it.ron1n.tvos.plugins

import java.net.Proxy

/** Un sottotitolo dato da una fonte di plugin. */
data class PluginSubtitle(
    val id: String,
    val url: String,
    val lang: String,
    val addonName: String,
    val addonLogo: String? = null,
    val isStreamProvided: Boolean = false,
    val headers: Map<String, String>? = null,
    val label: String? = null,
)

/** Una fonte restituita da `getStreams` di un plugin (stesso formato di Nuvio). */
data class LocalScraperResult(
    val title: String,
    val name: String? = null,
    val url: String,
    val quality: String? = null,
    val size: String? = null,
    val language: String? = null,
    val provider: String? = null,
    val type: String? = null,
    val seeders: Int? = null,
    val peers: Int? = null,
    val infoHash: String? = null,
    val headers: Map<String, String>? = null,
    val subtitles: List<PluginSubtitle> = emptyList(),
    val audioDelayMs: Int? = null,
    val audioDelayLanguage: String? = null,
    val clearKeys: String? = null,
)
