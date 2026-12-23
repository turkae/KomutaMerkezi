package com.komuta.merkezi

import com.komuta.merkezi.data.labscope.AuditResult
import com.komuta.merkezi.data.labscope.LabScopeStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** SharedPreferences destekli kalıcılık: cihaz envanteri, kapsam ağları, denetim kaydı. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LabScopeStoreTest {

    @Test
    fun cihazEklenirVeKaliciligaUygunKaydedilir() {
        val ctx = RuntimeEnvironment.getApplication()
        val store1 = LabScopeStore(ctx)
        store1.addDevice("S23 Ultra", "AA:BB:CC:DD:EE:FF", "test telefonum")

        // Yeni bir örnek aynı SharedPreferences dosyasını okur: gerçek kalıcılık doğrulanır
        val store2 = LabScopeStore(ctx)
        assertEquals(1, store2.devices.value.size)
        val d = store2.devices.value.single()
        assertEquals("S23 Ultra", d.label)
        assertEquals("AA:BB:CC:DD:EE:FF", d.mac)
        assertEquals("test telefonum", d.note)
    }

    @Test
    fun cihazSilinirVeKaliciOlarakKaybolur() {
        val ctx = RuntimeEnvironment.getApplication()
        val store1 = LabScopeStore(ctx)
        store1.addDevice("Geçici", "11:22:33:44:55:66")
        val id = store1.devices.value.single().id
        store1.removeDevice(id)

        val store2 = LabScopeStore(ctx)
        assertTrue(store2.devices.value.isEmpty())
    }

    @Test
    fun agCidrsizSadeceSsidKapsar() {
        val ctx = RuntimeEnvironment.getApplication()
        val store = LabScopeStore(ctx)
        store.addNetwork("Ev", "Ev Agim", null)
        assertTrue(store.isSsidInScope("Ev Agim"))
        assertFalse(store.isIpInScope("192.168.1.5"))
    }

    @Test
    fun agCidrliSsidVeIpBirlikteKapsar() {
        val ctx = RuntimeEnvironment.getApplication()
        val store = LabScopeStore(ctx)
        store.addNetwork("Lab", "LabAgi", "10.10.10.0/24")
        assertTrue(store.isSsidInScope("LabAgi"))
        assertTrue(store.isIpInScope("10.10.10.77"))
        assertFalse(store.isIpInScope("10.10.11.5"))
    }

    @Test
    fun agSilinirVeKaliciOlarakKaybolur() {
        val ctx = RuntimeEnvironment.getApplication()
        val store1 = LabScopeStore(ctx)
        store1.addNetwork("Lab", "LabAgi", "10.10.10.0/24")
        val id = store1.networks.value.single().id

        val store2 = LabScopeStore(ctx)
        store2.removeNetwork(id)

        val store3 = LabScopeStore(ctx)
        assertTrue(store3.networks.value.isEmpty())
    }

    @Test
    fun denetimKaydiKaliciVeSiniriKorur() {
        val ctx = RuntimeEnvironment.getApplication()
        val store1 = LabScopeStore(ctx)
        repeat(5) { i -> store1.addAudit(1, "join", "join -a $i", "ssid$i", AuditResult.SENT) }

        val store2 = LabScopeStore(ctx)
        assertEquals(5, store2.audit.value.size)
        // en yeni en başta
        assertEquals("ssid4", store2.audit.value.first().target)

        store2.clearAudit()
        val store3 = LabScopeStore(ctx)
        assertTrue(store3.audit.value.isEmpty())
    }

    @Test
    fun denetimKaydiSinirAsilincaEskisiDuser() {
        val ctx = RuntimeEnvironment.getApplication()
        val store = LabScopeStore(ctx)
        repeat(LabScopeStore.AUDIT_LIMIT + 20) { i -> store.addAudit(1, "join", "x", "t$i", AuditResult.SENT) }
        assertEquals(LabScopeStore.AUDIT_LIMIT, store.audit.value.size)
        // en yeni kayıt hâlâ başta ve kaybolmamış
        assertEquals("t${LabScopeStore.AUDIT_LIMIT + 19}", store.audit.value.first().target)
    }
}
