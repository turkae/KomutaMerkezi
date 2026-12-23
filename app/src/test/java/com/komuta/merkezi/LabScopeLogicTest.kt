package com.komuta.merkezi

import com.komuta.merkezi.data.labscope.LabScope
import com.komuta.merkezi.data.labscope.ScopeNetwork
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Android bağımsız, saf kapsam mantığı: CIDR eşleştirme ve SSID/IP kapsam kontrolü. */
class LabScopeLogicTest {

    @Test
    fun cidrIcindekiAdresEslesir() {
        assertTrue(LabScope.ipInCidr("192.168.1.42", "192.168.1.0/24"))
        assertTrue(LabScope.ipInCidr("192.168.1.0", "192.168.1.0/24"))
        assertTrue(LabScope.ipInCidr("192.168.1.255", "192.168.1.0/24"))
    }

    @Test
    fun cidrDisindakiAdresEslesmez() {
        assertFalse(LabScope.ipInCidr("192.168.2.1", "192.168.1.0/24"))
        assertFalse(LabScope.ipInCidr("10.0.0.1", "192.168.1.0/24"))
    }

    @Test
    fun darAralikTamSinirdaCalisir() {
        assertTrue(LabScope.ipInCidr("192.168.1.5", "192.168.1.5/32"))
        assertFalse(LabScope.ipInCidr("192.168.1.6", "192.168.1.5/32"))
    }

    @Test
    fun sifirOnekTumAdresleriKapsar() {
        assertTrue(LabScope.ipInCidr("8.8.8.8", "0.0.0.0/0"))
    }

    @Test
    fun bozukCidrVeyaIpFalseDoner() {
        assertFalse(LabScope.ipInCidr("192.168.1.1", "yanlış-biçim"))
        assertFalse(LabScope.ipInCidr("192.168.1.1", "192.168.1.0/33"))
        assertFalse(LabScope.ipInCidr("192.168.1.1", "192.168.1.0/-1"))
        assertFalse(LabScope.ipInCidr("999.1.1.1", "192.168.1.0/24"))
        assertFalse(LabScope.ipInCidr("192.168.1", "192.168.1.0/24"))
    }

    @Test
    fun ssidKapsamKontrolu() {
        val nets = listOf(ScopeNetwork("1", "Ev", "Ev Agim", null, 0L))
        assertTrue(LabScope.isSsidInScope(nets, "Ev Agim"))
        assertFalse(LabScope.isSsidInScope(nets, "Komsu Agi"))
        assertFalse(LabScope.isSsidInScope(emptyList(), "Ev Agim"))
        assertFalse(LabScope.isSsidInScope(nets, ""))
    }

    @Test
    fun ipKapsamKontroluYalnizCidrliAglarda() {
        val netsNoCidr = listOf(ScopeNetwork("1", "Ev", "Ev Agim", null, 0L))
        assertFalse(LabScope.isIpInScope(netsNoCidr, "192.168.1.5"))

        val netsCidr = listOf(ScopeNetwork("1", "Ev", "Ev Agim", "192.168.1.0/24", 0L))
        assertTrue(LabScope.isIpInScope(netsCidr, "192.168.1.5"))
        assertFalse(LabScope.isIpInScope(netsCidr, "10.0.0.5"))
    }
}
