package it.ron1n.tvos.core.device

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceProfileTest {

    private fun features(vararg f: String): (String) -> Boolean = { it in f }

    @Test fun `Fire TV dalla feature o dal produttore`() {
        assertEquals(DeviceType.FIRE_TV, DeviceProfile.classify(features("amazon.hardware.fire_tv"), "Xiaomi"))
        assertEquals(DeviceType.FIRE_TV, DeviceProfile.classify(features(), "Amazon"))
    }

    @Test fun `Google TV serve leanback e la feature Google`() {
        val f = features("android.software.leanback", "com.google.android.feature.GOOGLE_EXPERIENCE")
        assertEquals(DeviceType.GOOGLE_TV, DeviceProfile.classify(f, "Sony"))
    }

    @Test fun `Android TV con il solo leanback`() {
        assertEquals(DeviceType.ANDROID_TV, DeviceProfile.classify(features("android.software.leanback"), "TCL"))
    }

    @Test fun `telefono o tablet`() {
        assertEquals(DeviceType.OTHER, DeviceProfile.classify(features(), "Google"))
    }

    @Test fun `il profilo della TV di riferimento nel log`() {
        val p = DeviceProfile(
            DeviceType.FIRE_TV, "Amazon", "AFTBR92D74", "11", 30, listOf("armeabi-v7a", "armeabi"), 1780,
            VideoSupport(avc = true, hevc = true, hdr10 = true), AudioSupport(),
        )
        val lines = p.describe()
        assertEquals("Dispositivo: Fire OS, Amazon AFTBR92D74", lines[0])
        assertEquals("Android: 11 (API 30), ABI: armeabi-v7a,armeabi", lines[1])
        assertTrue(lines.contains("Video: H.264, HEVC, HDR10"))
        assertTrue(lines.contains("Audio passthrough: nessuno"))
        assertTrue(p.isFireTv)
    }
}
