package it.ron1n.tvos.inputs

import org.junit.Assert.assertEquals
import org.junit.Test

class HdmiInputsTest {
    @Test fun `dal registro CEC della Fire TV - Switch su HDMI 3`() {
        val dump = """
    CEC devices:
      CEC: logical_address: 0x00 device_type: 0 vendor_id: 7173227 display_name: Fire TV power_status: 0 physical_address: 0x0000 port_id: -1
  CEC message history:
    [R] time=2026-12-17 23:18:58 message=<Report Physical Address> 4F:84:30:00:04
    [S] time=2026-12-17 23:18:58 message=<Give Osd Name> 04:46
    [R] time=2026-12-17 23:18:59 message=<Device Vendor Id> 4F:87:00:09:BF
"""
        val cec = HdmiInputs.parseCec(dump)
        assertEquals(0x0009BF, cec[3]?.vendor)
        assertEquals(HdmiInputs.Kind.SWITCH, HdmiInputs.kindOf("HDMI 3", "HDMI 3", cec[3]!!.vendor))
    }

    @Test fun `nome del dispositivo dal messaggio Set Osd Name e porta dall'id MediaTek`() {
        // «PS5» in esadecimale da un dispositivo all'indirizzo logico 4, porta 2.
        val dump = "[R] time=x message=<Report Physical Address> 4F:84:20:00:04\n[R] time=x message=<Set Osd Name> 40:47:50:53:35\n"
        val cec = HdmiInputs.parseCec(dump)
        assertEquals("PS5", cec[2]?.name)
        assertEquals(HdmiInputs.Kind.PS5, HdmiInputs.kindOf(cec[2]!!.name, "HDMI 2", -1))
        assertEquals(HdmiInputs.Kind.PS4, HdmiInputs.kindOf("PlayStation 4", "HDMI 1", -1))
        assertEquals(HdmiInputs.Kind.PC, HdmiInputs.kindOf("PC", "HDMI 1", -1))
        assertEquals(HdmiInputs.Kind.DECODER, HdmiInputs.kindOf("Sky Q", "HDMI 2", -1))
        assertEquals(1, HdmiInputs.portOf("com.mediatek.tis/.HdmiInputService/HW2", ""))
        assertEquals(3, HdmiInputs.portOf("x", "HDMI 3"))
    }

    @Test fun `in standby conta solo l'elenco CEC attuale, non la cronologia`() {
        val dump = """
    CEC devices:
      CEC: logical_address: 0x00 device_type: 0 vendor_id: 7173227 display_name: Fire TV power_status: 0 physical_address: 0x0000 port_id: -1
      CEC: logical_address: 0x04 device_type: 4 vendor_id: 2495 display_name: Nintendo Switch power_status: 1 physical_address: 0x2000 port_id: 2
  CEC message history:
    [R] time=2026-12-17 23:18:58 message=<Report Physical Address> 4F:84:30:00:04
"""
        assertEquals(setOf(2), HdmiInputs.liveCecPorts(dump))
        assertEquals(emptySet<Int>(), HdmiInputs.liveCecPorts("[R] time=x message=<Report Physical Address> 4F:84:30:00:04\n"))
    }
}
