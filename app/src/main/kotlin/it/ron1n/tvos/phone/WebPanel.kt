package it.ron1n.tvos.phone

import it.ron1n.tvos.core.server.HttpRequest
import it.ron1n.tvos.core.server.HttpResponse
import it.ron1n.tvos.iptv.IptvRepository
import it.ron1n.tvos.iptv.XtreamAccount
import kotlinx.coroutines.runBlocking

/**
 * Il pannello web, come il «configura dal telefono» di Nuvio: una pagina servita dalla TV solo per la lista IPTV
 * (account Xtream, link M3U e guida XMLTV), così il link lungo non si digita col telecomando. Il resto (profilo, addon,
 * plugin) si fa dalla TV o arriva dall'account Nuvio.
 */
class WebPanel(
    private val iptv: IptvRepository,
    private val onChange: () -> Unit,
) {
    fun handle(req: HttpRequest): HttpResponse {
        if (req.method != "POST") return HttpResponse(body = page())
        val f = req.form
        val msg = when (req.path) {
            "/iptv" -> {
                val server = f["server"].orEmpty().trim(); val user = f["user"].orEmpty().trim(); val pass = f["pass"].orEmpty()
                if (server.isEmpty()) "Manca il server o il link" else {
                    val ok = runBlocking {
                        when {
                            // Server + utente + password: del server conta solo schema, host e porta.
                            user.isNotEmpty() -> iptv.setXtream(XtreamAccount(XtreamAccount.origin(server) ?: server, user, pass))
                            // Solo il link: se è di un server Xtream (get.php?username=…&password=…) diventa l'account, altrimenti è una playlist M3U.
                            else -> iptv.setM3u(server)
                        }
                    }
                    f["xmltv"]?.trim()?.takeIf { it.isNotEmpty() }?.let { iptv.setExtraXmltv(it) }
                    if (ok) "IPTV salvato" else "IPTV: accesso non riuscito"
                }
            }
            "/riserve" -> { iptv.setBackupHosts(f["value"].orEmpty()); "Server di riserva salvati: ${iptv.backupHosts().size}" }
            "/xmltv" -> { iptv.setExtraXmltv(f["value"].orEmpty().trim()); "Guida salvata" }
            else -> ""
        }
        onChange()
        return HttpResponse(body = page(msg))
    }

    private fun page(msg: String = ""): String {
        val iptvState = iptv.account()?.let { "Xtream · ${it.host} · ${it.user}" } ?: iptv.m3uUrl()?.let { "M3U" } ?: "non configurato"
        return """<!doctype html><html lang="it"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>ron1n tvOS · IPTV</title><style>body{font-family:system-ui;margin:0;padding:20px;background:#0e1222;color:#f2f4f8;max-width:560px;margin:auto}
h1{font-size:22px}h2{font-size:17px;margin:28px 0 4px;color:#9ec1ff}input,button{font-size:17px;padding:13px;border-radius:12px;border:0;width:100%;box-sizing:border-box;margin-top:10px}
input{background:#1b2136;color:#f2f4f8}button{background:#6ea8fe;color:#0e1222;font-weight:600}.m{margin:14px 0;padding:12px;border-radius:12px;background:#1d3a2a;color:#9df0b8}small{color:#8a93a8}</style></head><body>
<h1>ron1n tvOS</h1>${if (msg.isNotEmpty()) "<div class='m'>${esc(msg)}</div>" else ""}
<h2>Lista IPTV</h2><small>Ora: ${esc(iptvState)}</small><form method="post" action="/iptv"><input name="server" placeholder="Link M3U o server Xtream" autocapitalize="off" autocorrect="off">
<input name="user" placeholder="Utente (vuoto con il link M3U)" autocapitalize="off" autocorrect="off"><input name="pass" type="password" placeholder="Password"><input name="xmltv" placeholder="Guida XMLTV (facoltativa)" autocapitalize="off"><button>Salva IPTV</button></form>
<small><br>Basta incollare il link M3U del fornitore (…/get.php?username=…&amp;password=…): server, utente e password si leggono da lì.</small>${if (iptv.account() != null) backupForm() else ""}</body></html>"""
    }

    private fun backupForm() = """<h2>Server di riserva</h2><small>Altri indirizzi dello stesso fornitore, separati da virgole: si usano quando quello principale non risponde.</small>
<form method="post" action="/riserve"><input name="value" value="${esc(iptv.backupHosts().joinToString(", "))}" placeholder="http://server2.com, http://server3.com:8080" autocapitalize="off" autocorrect="off"><button>Salva riserve</button></form>"""

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
