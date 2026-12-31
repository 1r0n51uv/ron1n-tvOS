package it.ron1n.tvos.inputs

import android.content.Context
import android.content.pm.PackageManager
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import android.os.Handler
import android.os.Looper

/**
 * I dispositivi collegati alle porte HDMI della TV (0.19.2), per il widget della Home: dalle API di Android l'elenco degli ingressi
 * e se sono collegati (con l'avviso quando cambia); che dispositivo è (Switch, PS5, Xbox, PC…) dal nome dell'ingresso e, se l'app
 * ha il permesso DUMP (si dà via adb), dal registro HDMI-CEC: nome del dispositivo e produttore, porta per porta.
 */
object HdmiInputs {
    /**
     * Che dispositivo è: la foto se c'è ([asset]), altrimenti una tessera col colore del marchio ([color]) e l'icona ([icon]).
     * [title] è il nome da mostrare nel menu per sceglierlo a mano.
     */
    enum class Kind(val asset: String?, val color: Int, val icon: Int, val title: String) {
        PS5("sources/ps5.jpg", 0xFF003791.toInt(), it.ron1n.tvos.R.drawable.ic_gamepad, "PlayStation 5"),
        PS4("sources/playstation.png", 0xFF003791.toInt(), it.ron1n.tvos.R.drawable.ic_gamepad, "PlayStation 4"),
        XBOX(null, 0xFF107C10.toInt(), it.ron1n.tvos.R.drawable.ic_gamepad, "Xbox"),
        SWITCH("sources/switch.png", 0xFFE60012.toInt(), it.ron1n.tvos.R.drawable.ic_gamepad, "Nintendo Switch"),
        PC("sources/windows.png", 0xFF1C2A44.toInt(), it.ron1n.tvos.R.drawable.ic_computer, "PC"),
        MAC(null, 0xFF4A4F57.toInt(), it.ron1n.tvos.R.drawable.ic_computer, "Mac"),
        APPLE_TV(null, 0xFF1C1C1E.toInt(), it.ron1n.tvos.R.drawable.ic_tv, "Apple TV"),
        SHIELD(null, 0xFF76B900.toInt(), it.ron1n.tvos.R.drawable.ic_tv, "NVIDIA Shield"),
        CHROMECAST(null, 0xFF4285F4.toInt(), it.ron1n.tvos.R.drawable.ic_cast, "Chromecast / Google TV"),
        FIRE_TV(null, 0xFFFF9900.toInt(), it.ron1n.tvos.R.drawable.ic_tv, "Fire TV"),
        DECODER(null, 0xFF6B21A8.toInt(), it.ron1n.tvos.R.drawable.ic_satellite, "Decoder (Sky, Tivùsat…)"),
        BLURAY(null, 0xFF1F4E9C.toInt(), it.ron1n.tvos.R.drawable.ic_disc, "Blu-ray / DVD"),
        AUDIO(null, 0xFF3F3F46.toInt(), it.ron1n.tvos.R.drawable.ic_speaker, "Soundbar / Amplificatore"),
        OTHER(null, 0xFF2A2D35.toInt(), it.ron1n.tvos.R.drawable.ic_input, "Altro"),
    }

    /** [standby]: collegato ma spento (CEC); [name]: quello del dispositivo se lo dice, altrimenti dell'ingresso («HDMI 3»). */
    data class Device(val inputId: String, val port: Int, val name: String, val portLabel: String, val kind: Kind, val standby: Boolean)

    private fun prefs(c: Context) = c.getSharedPreferences("hdmi", Context.MODE_PRIVATE)

    /** Il tipo e il nome scelti a mano per un ingresso (tenendo premuto il quadrato); null = automatico. */
    fun setOverride(c: Context, inputId: String, kind: Kind?, name: String?) {
        prefs(c).edit().apply {
            if (kind == null) remove("kind:$inputId") else putString("kind:$inputId", kind.name)
            if (name == null) remove("name:$inputId") else putString("name:$inputId", name)
        }.apply()
    }

    fun overrideKind(c: Context, inputId: String): Kind? = prefs(c).getString("kind:$inputId", null)?.let { n -> Kind.entries.firstOrNull { it.name == n } }

    /**
     * Le porte HDMI con qualcosa collegato, in ordine di porta. Le TV MediaTek (Fire TV Edition) danno «standby» anche alle porte
     * vuote: un ingresso in standby si mostra solo se il dispositivo è nell'elenco CEC attuale (non basta la cronologia dei messaggi,
     * che ricorda anche quelli staccati da giorni).
     */
    fun connected(c: Context): List<Device> {
        val tm = c.getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager ?: return emptyList()
        val dump = runCatching { cecDump(c) }.getOrDefault("")
        val cec = parseCec(dump)
        val live = liveCecPorts(dump)
        // Un ingresso che non si legge (eccezioni dei servizi del produttore) si salta, non fa fallire l'elenco.
        return runCatching { tm.tvInputList }.getOrDefault(emptyList()).mapNotNull { info -> runCatching {
            if (info.type != TvInputInfo.TYPE_HDMI || !info.isPassthroughInput || info.parentId != null || runCatching { info.isHidden(c) }.getOrDefault(false)) return@runCatching null
            val state = runCatching { tm.getInputState(info.id) }.getOrDefault(TvInputManager.INPUT_STATE_CONNECTED)
            if (state == TvInputManager.INPUT_STATE_DISCONNECTED) return@runCatching null
            val label = (runCatching { info.loadCustomLabel(c) }.getOrNull()?.toString()?.takeIf { it.isNotBlank() } ?: info.loadLabel(c)?.toString().orEmpty()).trim()
            val port = portOf(info.id, label)
            if (state == TvInputManager.INPUT_STATE_CONNECTED_STANDBY && port !in live) return@runCatching null
            val dev = cec[port]
            val auto = dev?.name?.takeIf { it.isNotBlank() } ?: label.ifEmpty { "HDMI $port" }
            val kind = overrideKind(c, info.id) ?: kindOf(auto, label, dev?.vendor ?: -1)
            // Senza un nome vero (solo «HDMI 3») si mostra quello del tipo riconosciuto.
            val name = prefs(c).getString("name:${info.id}", null) ?: if (auto.startsWith("HDMI", true) && kind != Kind.OTHER) kind.title else auto
            Device(info.id, port, name, "HDMI $port", kind, state == TvInputManager.INPUT_STATE_CONNECTED_STANDBY)
        }.getOrNull() }.sortedBy { it.port }
    }

    /** «HDMI 3» dal nome; altrimenti dall'id (MediaTek: …/HW2 = HDMI 1). */
    fun portOf(id: String, label: String): Int {
        Regex("""(\d+)""").find(label.substringAfter("HDMI", ""))?.value?.toIntOrNull()?.let { return it }
        Regex("""HW(\d+)$""").find(id)?.groupValues?.get(1)?.toIntOrNull()?.let { return (it - 1).coerceAtLeast(1) }
        return 0
    }

    /** Che dispositivo è, dal nome (del dispositivo o dell'ingresso) e dal produttore CEC. */
    fun kindOf(name: String, label: String, vendor: Int): Kind {
        val t = " ${"$name $label".lowercase()} "
        return when {
            "ps5" in t || "playstation 5" in t || "playstation5" in t -> Kind.PS5
            "ps4" in t || "playstation 4" in t || "playstation4" in t || "ps3" in t -> Kind.PS4
            "playstation" in t -> Kind.PS5
            "switch" in t || "nintendo" in t || vendor == 0x0009BF -> Kind.SWITCH
            "xbox" in t || vendor == 0x0050F2 -> Kind.XBOX
            "apple tv" in t || "appletv" in t || vendor == 0x0010FA -> Kind.APPLE_TV
            "mac" in t.split(' ') || "macbook" in t || "imac" in t -> Kind.MAC
            "shield" in t || vendor == 0x00044B -> Kind.SHIELD
            "chromecast" in t || "google tv" in t -> Kind.CHROMECAST
            "fire tv" in t || "firetv" in t -> Kind.FIRE_TV
            "sky" in t || "decoder" in t || "tivù" in t || "tivu" in t || "stb" in t.split(' ') || "set-top" in t -> Kind.DECODER
            "blu-ray" in t || "bluray" in t || "dvd" in t || "bdp" in t -> Kind.BLURAY
            "soundbar" in t || "sonos" in t || "avr" in t.split(' ') || "receiver" in t || "amplif" in t -> Kind.AUDIO
            " pc " in t || "computer" in t || "windows" in t || "desktop" in t || "laptop" in t -> Kind.PC
            // Sony senza altro: più spesso una PlayStation.
            vendor == 0x080046 -> Kind.PS5
            else -> Kind.OTHER
        }
    }

    data class Cec(val name: String, val vendor: Int)

    /**
     * Dal registro HDMI-CEC (`dumpsys hdmi_control`, serve il permesso DUMP): per porta il nome del dispositivo (<Set Osd Name>) e il
     * produttore (<Device Vendor Id>), dall'indirizzo fisico (<Report Physical Address>: 0x3000 = porta 3). Senza permesso: niente.
     */
    fun cecDump(c: Context): String {
        if (c.checkSelfPermission("android.permission.DUMP") != PackageManager.PERMISSION_GRANTED) return ""
        val p = Runtime.getRuntime().exec(arrayOf("dumpsys", "hdmi_control"))
        return try { p.inputStream.bufferedReader().use { it.readText() } } finally { p.destroy() }
    }

    private val deviceLine = Regex("""logical_address: 0x([0-9a-fA-F]+).*?vendor_id: (\d+) display_name: (.*?) power_status.*?physical_address: 0x([0-9a-fA-F]+)""")

    /** Le porte con un dispositivo nell'elenco CEC attuale («CEC devices»), esclusa la TV. */
    fun liveCecPorts(text: String): Set<Int> = deviceLine.findAll(text).mapNotNull { m ->
        val la = m.groupValues[1].toInt(16); val pa = m.groupValues[4].toInt(16)
        if (la == 0 || pa == 0) null else pa shr 12
    }.toSet()

    fun parseCec(text: String): Map<Int, Cec> {
        val portByLogical = HashMap<Int, Int>(); val name = HashMap<Int, String>(); val vendor = HashMap<Int, Int>()
        // L'elenco dei dispositivi: «CEC: logical_address: 0x04 … vendor_id: 2495 display_name: Nintendo Switch … physical_address: 0x3000».
        deviceLine.findAll(text).forEach { m ->
            val la = m.groupValues[1].toInt(16); val pa = m.groupValues[4].toInt(16)
            if (la == 0 || pa == 0) return@forEach
            portByLogical[la] = pa shr 12; vendor[la] = m.groupValues[2].toInt(); name[la] = m.groupValues[3].trim()
        }
        // I messaggi ricevuti: sorgente nel primo nibble.
        Regex("""\[R] [^\n]*message=<([^>]+)> ([0-9A-Fa-f:]+)""").findAll(text).forEach { m ->
            val bytes = m.groupValues[2].split(':').mapNotNull { it.toIntOrNull(16) }
            if (bytes.size < 2) return@forEach
            val src = bytes[0] shr 4
            if (src == 0 || src == 15) return@forEach
            when (bytes[1]) {
                0x84 -> if (bytes.size >= 4) { val pa = (bytes[2] shl 8) or bytes[3]; if (pa != 0) portByLogical[src] = pa shr 12 }
                0x87 -> if (bytes.size >= 5) vendor[src] = (bytes[2] shl 16) or (bytes[3] shl 8) or bytes[4]
                0x47 -> if (bytes.size >= 3) name[src] = bytes.drop(2).map { it.toChar() }.joinToString("").trim()
            }
        }
        val out = HashMap<Int, Cec>()
        portByLogical.forEach { (la, port) -> if (port > 0) out[port] = Cec(name[la].orEmpty(), vendor[la] ?: -1) }
        return out
    }

    /** Chiama [onChange] quando un dispositivo si collega o si stacca (o cambia stato); torna la funzione per smettere. */
    fun watch(c: Context, onChange: () -> Unit): () -> Unit {
        val tm = c.getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager ?: return {}
        val cb = object : TvInputManager.TvInputCallback() {
            override fun onInputStateChanged(inputId: String, state: Int) = onChange()
            override fun onInputAdded(inputId: String) = onChange()
            override fun onInputRemoved(inputId: String) = onChange()
            override fun onInputUpdated(inputId: String) = onChange()
        }
        runCatching { tm.registerCallback(cb, Handler(Looper.getMainLooper())) }
        return { runCatching { tm.unregisterCallback(cb) } }
    }
}
