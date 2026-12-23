package com.komuta.merkezi

import com.komuta.merkezi.data.hardware.FlipperIrSender
import com.komuta.merkezi.data.hardware.IrPreset
import org.junit.Assert.assertEquals
import org.junit.Test

class FlipperIrFileTest {
    @Test
    fun resmiIrDosyaBicimiUretilir() {
        val file = FlipperIrSender.irFile(
            listOf(IrPreset("Samsung", 0x07, 0x02, "Samsung32"), IrPreset("Sony", 0x01, 0x15, "SIRC"), IrPreset("TCL", 0xC7EA, 0xE817, "NECext")),
        )
        assertEquals(
            "Filetype: IR signals file\nVersion: 1\n" +
                "#\nname: K0\ntype: parsed\nprotocol: Samsung32\naddress: 07 00 00 00\ncommand: 02 00 00 00\n" +
                "#\nname: K1\ntype: parsed\nprotocol: SIRC\naddress: 01 00 00 00\ncommand: 15 00 00 00\n" +
                "#\nname: K2\ntype: parsed\nprotocol: NECext\naddress: EA C7 00 00\ncommand: 17 E8 00 00\n",
            file,
        )
    }
}
