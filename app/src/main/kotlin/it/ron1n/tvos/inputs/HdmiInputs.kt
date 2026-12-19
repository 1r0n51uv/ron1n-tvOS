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
    enum class Kind(val asset: String?) { SWITCH("sources/switch.webp"), PLAYSTATION("sources/ps5.jpg"), PC("sources/pc.jpg"), XBOX(null), APPLE_TV(null), SHIELD(null), CHROMECAST(null), OTHER(null) }

    /** [standby]: collegato ma spento (CEC); [name]: quello del dispositivo se lo dice, altrimenti dell'ingresso («HDMI 3»). */
    data class Device(val inputId: String, val port: Int, val name: String, val portLabel: String, val kind: Kind, val standby: Boolean)

    /** Le porte HDMI con qualcosa collegato, in ordine di porta. */
    fun connected(c: Context): List<Device> {
        val tm = c.getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager ?: return emptyList()
        val cec = runCatching { cecDevices(c) }.getOrDefault(emptyMap())
        return runCatching { tm.tvInputList }.getOrDefault(emptyList()).mapNotNull { info ->
            if (info.type != TvInputInfo.TYPE_HDMI || !info.isPassthroughInput || info.parentId != null || runCatching { info.isHidden(c) }.getOrDefault(false)) return@mapNotNull null
            val state = runCatching { tm.getInputState(info.id) }.getOrDefault(TvInputManager.INPUT_STATE_CONNECTED)
            if (state == TvInputManager.INPUT_STATE_DISCONNECTED) return@mapNotNull null
            val label = (runCatching { info.loadCustomLabel(c) }.getOrNull()?.toString()?.takeIf { it.isNotBlank() } ?: info.loadLabel(c)?.toString().orEmpty()).trim()
            val port = portOf(info.id, label)
            val dev = cec[port]
            val name = dev?.name?.takeIf { it.isNotBlank() } ?: label.ifEmpty { "HDMI $port" }
            Device(info.id, port, name, "HDMI $port", kindOf(name, label, dev?.vendor ?: -1), state == TvInputManager.INPUT_STATE_CONNECTED_STANDBY)
        }.sortedBy { it.port }
    }

    /** «HDMI 3» dal nome; altrimenti dall'id (MediaTek: …/HW2 = HDMI 1). */
    fun portOf(id: String, label: String): Int {
        Regex("""(\d+)""").find(label.substringAfter("HDMI", ""))?.value?.toIntOrNull()?.let { return it }
        Regex("""HW(\d+)$""").find(id)?.groupValues?.get(1)?.toIntOrNull()?.let { return (it - 1).coerceAtLeast(1) }
        return 0
    }

    /** Che dispositivo è, dal nome (del dispositivo o dell'ingresso) e dal produttore CEC. */
    fun kindOf(name: String, label: String, vendor: Int): Kind {
        val t = "$name $label".lowercase()
        return when {
            "switch" in t || "nintendo" in t || vendor == 0x0009BF -> Kind.SWITCH
            "playstation" in t || "ps5" in t || "ps4" in t || "ps3" in t -> Kind.PLAYSTATION
            "xbox" in t || vendor == 0x0050F2 -> Kind.XBOX
            "apple" in t || vendor == 0x0010FA -> Kind.APPLE_TV
            "shield" in t || vendor == 0x00044B -> Kind.SHIELD
            "chromecast" in t || "google tv" in t -> Kind.CHROMECAST
            "pc" == t.trim() || " pc" in " $t" || "computer" in t || "windows" in t || "mac" in t -> Kind.PC
            // Sony senza altro: più spesso una PlayStation.
            vendor == 0x080046 -> Kind.PLAYSTATION
            else -> Kind.OTHER
        }
    }

    data class Cec(val name: String, val vendor: Int)

    /**
     * Dal registro HDMI-CEC (`dumpsys hdmi_control`, serve il permesso DUMP): per porta il nome del dispositivo (<Set Osd Name>) e il
     * produttore (<Device Vendor Id>), dall'indirizzo fisico (<Report Physical Address>: 0x3000 = porta 3). Senza permesso: niente.
     */
    fun cecDevices(c: Context): Map<Int, Cec> {
        if (c.checkSelfPermission("android.permission.DUMP") != PackageManager.PERMISSION_GRANTED) return emptyMap()
        val text = Runtime.getRuntime().exec(arrayOf("dumpsys", "hdmi_control")).inputStream.bufferedReader().use { it.readText() }
        return parseCec(text)
    }

    fun parseCec(text: String): Map<Int, Cec> {
        val portByLogical = HashMap<Int, Int>(); val name = HashMap<Int, String>(); val vendor = HashMap<Int, Int>()
        // L'elenco dei dispositivi: «CEC: logical_address: 0x04 … vendor_id: 2495 display_name: Nintendo Switch … physical_address: 0x3000».
        Regex("""logical_address: 0x([0-9a-fA-F]+).*?vendor_id: (\d+) display_name: (.*?) power_status.*?physical_address: 0x([0-9a-fA-F]+)""").findAll(text).forEach { m ->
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
