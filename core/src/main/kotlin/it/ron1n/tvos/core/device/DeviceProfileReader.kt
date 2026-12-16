package it.ron1n.tvos.core.device

import android.app.ActivityManager
import android.content.Context
import android.hardware.display.DisplayManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.MediaCodecList
import android.os.Build
import android.view.Display

/** Legge il [DeviceProfile] dal sistema. Ogni lettura è protetta: un dato mancante non blocca l'avvio. */
class DeviceProfileReader(private val context: Context) {

    fun read(): DeviceProfile {
        val pm = context.packageManager
        return DeviceProfile(
            type = DeviceProfile.classify({ pm.hasSystemFeature(it) }, Build.MANUFACTURER.orEmpty()),
            manufacturer = Build.MANUFACTURER.orEmpty(),
            model = Build.MODEL.orEmpty(),
            androidRelease = Build.VERSION.RELEASE.orEmpty(),
            sdk = Build.VERSION.SDK_INT,
            abis = Build.SUPPORTED_ABIS.toList(),
            totalRamMb = totalRamMb(),
            video = safe(VideoSupport()) { video() },
            audio = safe(AudioSupport()) { audio() },
        )
    }

    private fun totalRamMb(): Long = safe(0L) {
        val am = context.getSystemService(ActivityManager::class.java)
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        info.totalMem / (1024 * 1024)
    }

    private fun video(): VideoSupport {
        val decoders = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .filter { !it.isEncoder }
            .flatMap { it.supportedTypes.toList() }
            .map { it.lowercase() }
            .toSet()
        val hdr = safe(IntArray(0)) {
            context.getSystemService(DisplayManager::class.java)
                .getDisplay(Display.DEFAULT_DISPLAY)?.hdrCapabilities?.supportedHdrTypes ?: IntArray(0)
        }
        return VideoSupport(
            avc = "video/avc" in decoders,
            hevc = "video/hevc" in decoders,
            vp9 = "video/x-vnd.on2.vp9" in decoders,
            av1 = "video/av01" in decoders,
            dolbyVision = "video/dolby-vision" in decoders || Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION in hdr,
            hdr10 = Display.HdrCapabilities.HDR_TYPE_HDR10 in hdr,
            hdr10Plus = Build.VERSION.SDK_INT >= 29 && Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS in hdr,
            hlg = Display.HdrCapabilities.HDR_TYPE_HLG in hdr,
        )
    }

    private fun audio(): AudioSupport {
        val am = context.getSystemService(AudioManager::class.java)
        val encodings = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .filter { it.type == AudioDeviceInfo.TYPE_HDMI || it.type == AudioDeviceInfo.TYPE_HDMI_ARC }
            .flatMap { it.encodings.toList() }
            .toSet()
        return AudioSupport(
            ac3 = AudioFormat.ENCODING_AC3 in encodings,
            eac3 = AudioFormat.ENCODING_E_AC3 in encodings,
            dts = AudioFormat.ENCODING_DTS in encodings,
            trueHd = Build.VERSION.SDK_INT >= 28 && AudioFormat.ENCODING_DOLBY_TRUEHD in encodings,
        )
    }

    private inline fun <T> safe(fallback: T, block: () -> T): T =
        try { block() } catch (_: Throwable) { fallback }
}
