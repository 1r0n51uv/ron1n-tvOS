package it.ron1n.tvos.phone

import it.ron1n.tvos.content.AddonRepository
import it.ron1n.tvos.content.SourcesRepository
import it.ron1n.tvos.core.server.HttpRequest
import it.ron1n.tvos.core.server.HttpResponse
import it.ron1n.tvos.iptv.IptvRepository
import it.ron1n.tvos.iptv.XtreamAccount
import it.ron1n.tvos.settings.AppSettings
import it.ron1n.tvos.widgets.WeatherRepository
import kotlinx.coroutines.runBlocking

/**
 * Il pannello web, come il «configura dal telefono» di Nuvio: un'unica pagina servita dalla TV
 * con profilo (nome, città, squadra), addon, repository di plugin e IPTV. Chi scrive col telefono
 * non deve digitare col telecomando; ogni campo compilato si applica subito sulla TV.
 */
class WebPanel(
    private val context: android.content.Context,
    private val plugins: it.ron1n.tvos.plugins.PluginManager,
    private val settings: AppSettings,
    private val weather: WeatherRepository,
    private val sources: SourcesRepository,
    private val addons: AddonRepository,
    private val iptv: IptvRepository,
    /** Con l'account Nuvio collegato addon e plugin si gestiscono in Nuvio: da qui non si cambiano. */
    private val readOnlyAddons: () -> Boolean = { false },
    private val onChange: () -> Unit,
) {
    private fun asset(n: String) = context.assets.open("web/$n").bufferedReader().use { it.readText() }
    private fun json(o: String) = HttpResponse(body = o, contentType = "application/json; charset=utf-8")
    private fun q(s: String) = kotlinx.serialization.json.JsonPrimitive(s).toString()

    /** Le pagine di Nuvio (addon e repository di plugin) riusate così come sono: qui solo le risposte alle loro chiamate. */
    private fun api(req: HttpRequest): HttpResponse? {
        val urls = { kotlin.runCatching {
            (kotlinx.serialization.json.Json.parseToJsonElement(req.body) as kotlinx.serialization.json.JsonObject)["urls"]
                ?.let { (it as kotlinx.serialization.json.JsonArray).map { e -> (e as kotlinx.serialization.json.JsonPrimitive).content.trim() } }.orEmpty()
        }.getOrDefault(emptyList()) }
        return when {
            req.method == "GET" && req.path == "/addons" -> HttpResponse(body = asset("addons.html"))
            req.method == "GET" && req.path == "/plugins" -> HttpResponse(body = asset("repos.html"))
            req.method == "GET" && req.path == "/api/state" -> { runBlocking { addons.refresh() }
                json("""{"addons":[${addons.installedAll().joinToString(",") { """{"url":${q(it.baseUrl)},"name":${q(it.name)},"description":${q(it.version)}}""" }}],"catalogs":[],"collections":[],"disabledCollectionKeys":[],"followAddonsOrder":false}""") }
            req.method == "GET" && req.path == "/api/repositories" ->
                json("[" + plugins.repos().joinToString(",") { """{"url":${q(it.url)},"name":${q(it.name)},"description":${q("${it.scrapers.size} plugin")}}""" } + "]")
            req.method == "POST" && (req.path == "/api/addons" || req.path == "/api/repositories") && readOnlyAddons() ->
                HttpResponse(status = 403, body = """{"error":"Gestiti dall'account Nuvio: modificali nell'app Nuvio"}""", contentType = "application/json; charset=utf-8")
            req.method == "POST" && req.path == "/api/addons" -> {
                val want = urls().map(it.ron1n.tvos.core.content.StremioAddonClient::normalize)
                val have = addons.installedAll().map { it.baseUrl }
                want.filter { it !in have }.forEach { u -> runBlocking { sources.add(u) } }
                have.filter { it !in want && !addons.isDefault(it) }.forEach { addons.remove(it) }
                settings.edit { st -> st.copy(addons = want.filter { !addons.isDefault(it) }) }
                onChange(); json("""{"status":"pending_confirmation","id":"a"}""")
            }
            req.method == "POST" && req.path == "/api/repositories" -> {
                val want = urls()
                val have = plugins.repos().map { it.url }
                want.filter { it !in have }.forEach { u -> runBlocking { plugins.addRepo(u) } }
                have.filter { it !in want }.forEach { plugins.removeRepo(it) }
                onChange(); json("""{"status":"pending_confirmation","id":"p"}""")
            }
            req.method == "GET" && req.path.startsWith("/api/status/") -> json("""{"status":"confirmed"}""")
            else -> null
        }
    }

    fun handle(req: HttpRequest): HttpResponse {
        api(req)?.let { return it }
        if (req.method != "POST") return HttpResponse(body = page())
        val f = req.form
        val msg = when (req.path) {
            "/profile" -> {
                val name = f["name"].orEmpty().trim(); val city = f["city"].orEmpty().trim(); val team = f["team"].orEmpty().trim()
                val place = if (city.isNotEmpty()) runCatching { runBlocking { weather.search(city) }.firstOrNull() }.getOrNull() else null
                settings.edit { s ->
                    s.copy(userName = if (name.isNotEmpty()) name else s.userName,
                        weatherPlace = place ?: s.weatherPlace,
                        footballTeams = if (team.isNotEmpty()) team.split(',').map { it.trim() }.filter { it.isNotEmpty() } else s.footballTeams)
                }
                if (city.isNotEmpty() && place == null) "Città non trovata" else "Profilo salvato"
            }
            "/addon" -> runBlocking { sources.add(f["value"].orEmpty().trim()) }.fold({ "Aggiunto: $it" }, { "Non riesco a leggere questo indirizzo" })
            "/iptv" -> {
                val server = f["server"].orEmpty().trim(); val user = f["user"].orEmpty().trim(); val pass = f["pass"].orEmpty()
                if (server.isEmpty()) "Manca il server" else {
                    val ok = runBlocking { if (user.isEmpty()) iptv.setM3u(server) else iptv.setXtream(XtreamAccount(server, user, pass)) }
                    f["xmltv"]?.trim()?.takeIf { it.isNotEmpty() }?.let { iptv.setExtraXmltv(it) }
                    if (ok) "IPTV salvato" else "IPTV: accesso non riuscito"
                }
            }
            "/xmltv" -> { iptv.setExtraXmltv(f["value"].orEmpty().trim()); "Guida salvata" }
            else -> ""
        }
        onChange()
        return HttpResponse(body = page(msg))
    }

    private fun page(msg: String = ""): String {
        val s = settings.current
        fun v(x: String) = esc(x)
        val iptvState = iptv.account()?.let { "Xtream · ${it.host} · ${it.user}" } ?: iptv.m3uUrl()?.let { "M3U" } ?: "non configurato"
        return """<!doctype html><html lang="it"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>ron1n tvOS</title><style>body{font-family:system-ui;margin:0;padding:20px;background:#0e1222;color:#f2f4f8;max-width:560px;margin:auto}
h1{font-size:22px}h2{font-size:17px;margin:28px 0 4px;color:#9ec1ff}input,button{font-size:17px;padding:13px;border-radius:12px;border:0;width:100%;box-sizing:border-box;margin-top:10px}
input{background:#1b2136;color:#f2f4f8}button{background:#6ea8fe;color:#0e1222;font-weight:600}.m{margin:14px 0;padding:12px;border-radius:12px;background:#1d3a2a;color:#9df0b8}small{color:#8a93a8}</style></head><body>
<h1>ron1n tvOS</h1>${if (msg.isNotEmpty()) "<div class='m'>${v(msg)}</div>" else ""}
<h2>Profilo</h2><form method="post" action="/profile"><input name="name" placeholder="Il tuo nome" value="${v(s.userName)}">
<input name="city" placeholder="Città (meteo)" value="${v(s.weatherPlace?.name.orEmpty())}"><input name="team" placeholder="Squadre (separate da virgola)" value="${v(s.footballTeams.joinToString(", "))}"><button>Salva</button></form>
<h2>Addon e plugin</h2><form method="get" action="/addons"><button>Gestisci addon</button></form><form method="get" action="/plugins"><button>Gestisci repository di plugin</button></form>
<h2>IPTV</h2><small>Ora: ${v(iptvState)}</small><form method="post" action="/iptv"><input name="server" placeholder="Server Xtream o indirizzo M3U" autocapitalize="off">
<input name="user" placeholder="Utente (vuoto per M3U)" autocapitalize="off"><input name="pass" type="password" placeholder="Password"><input name="xmltv" placeholder="Guida XMLTV (facoltativa)" autocapitalize="off"><button>Salva IPTV</button></form>
<small><br>Il collegamento a Nuvio si fa dalla TV (Impostazioni → Contenuti).</small></body></html>"""
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
