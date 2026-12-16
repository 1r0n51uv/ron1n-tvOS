package it.ron1n.tvos.core.device

/** Che tipo di TV è (ADR 0007): i fix specifici si attivano solo dove servono. */
enum class DeviceType(val label: String) {
    FIRE_TV("Fire OS"),
    GOOGLE_TV("Google TV"),
    ANDROID_TV("Android TV"),
    OTHER("Android"),
}

/** Il dispositivo su cui gira l'app, letto una volta all'avvio. */
data class DeviceProfile(
    val type: DeviceType,
    val manufacturer: String,
    val model: String,
    val androidRelease: String,
    val sdk: Int,
    val abis: List<String>,
    val totalRamMb: Long,
    val video: VideoSupport,
    val audio: AudioSupport,
) {
    val isFireTv: Boolean get() = type == DeviceType.FIRE_TV

    /** Le righe che vanno in testa al log. */
    fun describe(): List<String> = listOf(
        "Dispositivo: ${type.label}, $manufacturer $model",
        "Android: $androidRelease (API $sdk), ABI: ${abis.joinToString(",")}",
        "RAM: $totalRamMb MB",
        "Video: " + flags(
            "H.264" to video.avc, "HEVC" to video.hevc, "VP9" to video.vp9, "AV1" to video.av1,
            "HDR10" to video.hdr10, "HDR10+" to video.hdr10Plus, "HLG" to video.hlg,
            "Dolby Vision" to video.dolbyVision,
        ),
        "Audio passthrough: " + flags(
            "AC3" to audio.ac3, "E-AC3" to audio.eac3, "DTS" to audio.dts, "TrueHD" to audio.trueHd,
        ),
    )

    private fun flags(vararg pairs: Pair<String, Boolean>): String =
        pairs.filter { it.second }.joinToString(", ") { it.first }.ifEmpty { "nessuno" }

    companion object {
        /**
         * Le funzionalità di sistema che distinguono le piattaforme.
         * Fire TV: `amazon.hardware.fire_tv`; Google TV: `com.google.android.feature.GOOGLE_EXPERIENCE`
         * su un dispositivo leanback; Android TV: `android.software.leanback`.
         */
        fun classify(hasFeature: (String) -> Boolean, manufacturer: String): DeviceType = when {
            hasFeature("amazon.hardware.fire_tv") || manufacturer.equals("Amazon", ignoreCase = true) -> DeviceType.FIRE_TV
            hasFeature("android.software.leanback") &&
                hasFeature("com.google.android.feature.GOOGLE_EXPERIENCE") -> DeviceType.GOOGLE_TV
            hasFeature("android.software.leanback") -> DeviceType.ANDROID_TV
            else -> DeviceType.OTHER
        }
    }
}

data class VideoSupport(
    val avc: Boolean = false,
    val hevc: Boolean = false,
    val vp9: Boolean = false,
    val av1: Boolean = false,
    val dolbyVision: Boolean = false,
    val hdr10: Boolean = false,
    val hdr10Plus: Boolean = false,
    val hlg: Boolean = false,
)

data class AudioSupport(
    val ac3: Boolean = false,
    val eac3: Boolean = false,
    val dts: Boolean = false,
    val trueHd: Boolean = false,
)
