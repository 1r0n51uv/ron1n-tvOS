package it.ron1n.tvos.inputs

// Preso da tvOS-Launcher (1r0n51uv/tvOS-Launcher@3190b16, src/com/techgenius/tvoslauncher/Inputs.java):
// elenco degli ingressi dal TV input framework, ordine, nomi, USB e apertura. Tolti per ora
// rinomina/nascondi ingressi (dopo l'MVP, ADR 0008).

import android.content.Context
import android.content.Intent
import android.media.tv.TvContract
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import android.os.Environment
import android.os.storage.StorageManager
import it.ron1n.tvos.core.device.DeviceProfile
import java.util.Locale

/** Un ingresso della TV: HDMI, AV, antenna o una chiavetta USB. */
data class Input(
    val id: String,
    val label: String,
    val type: Int,
    val passthrough: Boolean,
    val usb: Boolean = false,
)

/** Gli ingressi della TV e il cambio ingresso (ADR 0008, 0015). Un box senza ingressi ne ha zero. */
class Inputs(private val context: Context, private val profile: DeviceProfile) {

    /** Gli ingressi, HDMI per primi e antenna per ultima, poi le chiavette USB. Da chiamare fuori dal main. */
    fun list(): List<Input> {
        val tm = runCatching { context.getSystemService(Context.TV_INPUT_SERVICE) as TvInputManager? }.getOrNull()
            ?: return emptyList()
        val infos = runCatching { tm.tvInputList }.getOrNull() ?: return emptyList()
        val seen = HashSet<String>()
        val out = ArrayList<Input>()
        for (info in infos) {
            runCatching {
                if (info.isHidden(context) || info.parentId != null) return@runCatching
                val passthrough = info.isPassthroughInput
                val type = info.type
                if (!passthrough && type != TvInputInfo.TYPE_TUNER) return@runCatching
                // Le antenne valide sono quelle di sistema: le app IPTV registrano finti tuner.
                if (!passthrough && !isSystemTuner(info)) return@runCatching
                val id = info.id
                if (id.isNullOrEmpty() || !seen.add(id)) return@runCatching
                val custom = info.loadCustomLabel(context)?.toString()
                val label = if (!custom.isNullOrBlank()) custom else tidy(info.loadLabel(context)?.toString().orEmpty(), type)
                out += Input(id, label, type, passthrough)
            }
        }
        out.sortWith(compareBy<Input> { rank(it.type) }.thenBy { it.label.lowercase(Locale.ROOT) })
        if (out.isNotEmpty()) out += usbDrives()
        return out
    }

    /** Porta la TV sull'ingresso. Falso se nessuna app lo sa mostrare. */
    fun open(input: Input): Boolean {
        if (input.usb) return openUsb()
        // Fire OS: solo le app firmate Amazon possono aprire il suo player HDMI, e Live TV apre le
        // impostazioni invece dell'ingresso. Lì l'ingresso lo mostriamo noi a tutto schermo.
        if (input.passthrough && profile.isFireTv) return SourcePlayerActivity.start(context, input.id, input.label)
        val uri = if (input.passthrough) TvContract.buildChannelUriForPassthroughInput(input.id)
        else TvContract.buildChannelsUriForInput(input.id)
        val view = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, if (input.passthrough) TvContract.Channels.CONTENT_ITEM_TYPE else TvContract.Channels.CONTENT_TYPE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        preferTvApp(view)
        if (start(view)) return true
        if (start(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) return true
        // Android 7 e TV OEM (MStar, MediaTek) vogliono Channels.CONTENT_URI o l'app TV con EXTRA_INPUT_ID.
        if (!input.passthrough && start(
                Intent(Intent.ACTION_VIEW, TvContract.Channels.CONTENT_URI)
                    .putExtra(TvInputInfo.EXTRA_INPUT_ID, input.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        ) return true
        val pkg = runCatching {
            (context.getSystemService(Context.TV_INPUT_SERVICE) as TvInputManager).getTvInputInfo(input.id)?.serviceInfo?.packageName
        }.getOrNull() ?: return false
        val launch = launchIntent(pkg) ?: return false
        return start(launch.putExtra(TvInputInfo.EXTRA_INPUT_ID, input.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Un dispositivo del widget HDMI: come [open]; se il lettore della TV non lo mostra lo si mostra da sé. */
    fun open(d: HdmiInputs.Device): Boolean =
        open(Input(d.inputId, d.name, TvInputInfo.TYPE_HDMI, passthrough = true)) || SourcePlayerActivity.start(context, d.inputId, d.name)

    private fun openUsb(): Boolean {
        for (pkg in USB_APPS) {
            val l = launchIntent(pkg) ?: continue
            return start(l.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        return false
    }

    private fun launchIntent(pkg: String): Intent? =
        context.packageManager.getLeanbackLaunchIntentForPackage(pkg) ?: context.packageManager.getLaunchIntentForPackage(pkg)

    private fun start(i: Intent): Boolean = runCatching { context.startActivity(i) }.isSuccess

    /** Se più app sanno mostrare l'ingresso (Fire TV: Live TV e il player HbbTV) sceglie quella della TV. */
    private fun preferTvApp(i: Intent) {
        runCatching {
            val apps = context.packageManager.queryIntentActivities(i, 0)
            if (apps.size < 2) return
            apps.firstOrNull { it.activityInfo.packageName.lowercase(Locale.ROOT).contains("livetv") }
                ?.let { i.setClassName(it.activityInfo.packageName, it.activityInfo.name) }
        }
    }

    private fun usbDrives(): List<Input> = runCatching {
        val sm = context.getSystemService(StorageManager::class.java)
        sm.storageVolumes.filter { it.isRemovable && it.state == Environment.MEDIA_MOUNTED }.map { v ->
            val d = v.getDescription(context)
            Input("usb:${v.uuid}", if (d.isNullOrEmpty()) "USB" else "USB · $d", TvInputInfo.TYPE_OTHER, false, usb = true)
        }
    }.getOrDefault(emptyList())

    private fun isSystemTuner(info: TvInputInfo): Boolean {
        if (info.id?.contains("/HW") == true) return true
        return runCatching {
            val pkg = info.serviceInfo?.packageName ?: return false
            if (isVirtualChannelApp(pkg)) return false
            val flags = context.packageManager.getApplicationInfo(pkg, 0).flags
            flags and (android.content.pm.ApplicationInfo.FLAG_SYSTEM or android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
        }.getOrDefault(false)
    }

    companion object {
        /** App per sfogliare una chiavetta USB, in ordine di preferenza. */
        val USB_APPS = listOf(
            "com.droidlogic.mediacenter", "com.droidlogic.FileBrower", "com.yunfang.files", "nextapp.fx",
            "com.android.documentsui",
        )

        private val VIRTUAL_APPS = listOf(
            "google.android.videos", "google.android.youtube", "pluto", "plex", "haystack", "xumo", "mitv",
            "patchwall", "videolan", "vlc", "kodi", "tivimate", "iptv", "netflix", "amazon", "disney", "spotify",
            "twitch", "hulu", "tubi", "rakuten", "stremio", "jellyfin", "emby", "smarttube",
        )

        fun isVirtualChannelApp(pkg: String): Boolean = pkg.lowercase(Locale.ROOT).let { p -> VIRTUAL_APPS.any { it in p } }

        fun rank(type: Int): Int = when (type) {
            TvInputInfo.TYPE_HDMI -> 0
            TvInputInfo.TYPE_DISPLAY_PORT -> 1
            TvInputInfo.TYPE_COMPONENT -> 2
            TvInputInfo.TYPE_COMPOSITE -> 3
            TvInputInfo.TYPE_SCART -> 4
            TvInputInfo.TYPE_SVIDEO -> 5
            TvInputInfo.TYPE_VGA, TvInputInfo.TYPE_DVI -> 6
            TvInputInfo.TYPE_TUNER -> 9
            else -> 7
        }

        /** "HDMI1" → "HDMI 1"; i tuner generici si chiamano "TV". */
        fun tidy(raw: String, type: Int): String {
            val s = raw.trim()
            if (type == TvInputInfo.TYPE_TUNER) {
                val u = s.uppercase(Locale.ROOT)
                return if (s.isEmpty() || u == "TV" || "LIVE TV" in u || "BUILT-IN" in u || "TUNER" in u) "TV" else s
            }
            if (s.isEmpty()) return when (type) {
                TvInputInfo.TYPE_HDMI -> "HDMI"
                TvInputInfo.TYPE_SCART -> "SCART"
                TvInputInfo.TYPE_COMPOSITE -> "AV"
                TvInputInfo.TYPE_COMPONENT -> "Component"
                TvInputInfo.TYPE_SVIDEO -> "S-Video"
                TvInputInfo.TYPE_VGA -> "VGA"
                else -> "Ingresso"
            }
            return s.replace(Regex("^([A-Za-z]+)(\\d+)$"), "$1 $2")
        }
    }
}
