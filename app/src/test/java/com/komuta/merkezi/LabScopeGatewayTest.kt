package com.komuta.merkezi

import com.komuta.merkezi.data.labscope.LabScopeGateway
import com.komuta.merkezi.data.labscope.LabScopeStore
import com.komuta.merkezi.data.marauder.MarauderRequests
import com.komuta.merkezi.data.marauder.MarauderSession
import com.komuta.merkezi.data.marauder.MarauderStatus
import com.komuta.merkezi.data.marauder.MarauderTiming
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * LabScopeGateway: JOIN/PORT_SCAN'de kapsam kontrolü, denetim kaydı, oturum kimliği, bağlantı
 * kopmasında güvenli durdurma ve art arda tekrar edilen istekler altında sızıntı olmaması.
 * (LabScopeStore Context gerektirdiği için Robolectric kullanılır; MarauderSession'ın kendisi
 * [MarauderSessionTest]'teki gibi sahte seri hatla, Context'siz çalışır.)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LabScopeGatewayTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val fake = FakeMarauder()
    private val session = MarauderSession(
        scope, fake,
        MarauderTiming(replyTimeoutMs = 200, idleGapMs = 10, reconnectDelayMs = 20, reconnectAttempts = 3, waitDeviceMs = 2_000),
    )
    private val store = LabScopeStore(RuntimeEnvironment.getApplication())
    private val gateway = LabScopeGateway(session, store)

    @After
    fun tearDown() = scope.cancel()

    private fun await(what: (com.komuta.merkezi.data.marauder.MarauderState) -> Boolean) = runBlocking {
        withTimeout(5_000) { session.state.first(what) }
    }

    private fun connect() {
        session.connect()
        await { it.status == MarauderStatus.CONNECTED }
    }

    // --- Kapsam kontrolü ---

    @Test
    fun kapsamDisiAgaJoinEngellenirHicbirSeyGitmez() {
        connect()
        fake.sent.clear()
        val result = gateway.joinNetwork(0, "Komsu Agi", "parola123")
        assertTrue(result is LabScopeGateway.Result.Blocked)
        assertTrue(fake.sent.none { it.startsWith("join") })
        assertEquals(1, store.audit.value.size)
        assertEquals(com.komuta.merkezi.data.labscope.AuditResult.BLOCKED, store.audit.value.first().result)
    }

    @Test
    fun kapsamdakiAgaJoinGonderilir() {
        connect()
        store.addNetwork("Ev", "Ev Agim", null)
        fake.sent.clear()
        val result = gateway.joinNetwork(0, "Ev Agim", "parola123")
        assertTrue(result is LabScopeGateway.Result.Sent)
        await { it.data.join?.startsWith("Bağlandı") == true } // gönderim asenkron: yankı/yanıt gelene kadar bekle
        assertTrue(fake.sent.any { it.startsWith("join -a 0") })
        assertEquals(com.komuta.merkezi.data.labscope.AuditResult.SENT, store.audit.value.first().result)
    }

    @Test
    fun kapsamDisiIpyePortScanEngellenir() {
        connect()
        fake.sent.clear()
        val result = gateway.portScan(0, "10.0.0.5")
        assertTrue(result is LabScopeGateway.Result.Blocked)
        assertTrue(fake.sent.none { it.startsWith("portscan") })
    }

    @Test
    fun yalnizSsidKapsaminiIpIcinYetmez() {
        connect()
        store.addNetwork("Ev", "Ev Agim", null) // cidr yok
        fake.sent.clear()
        val result = gateway.portScan(0, "192.168.1.5")
        assertTrue("SSID kapsamı tek başına PORT_SCAN'i açmamalı", result is LabScopeGateway.Result.Blocked)
    }

    @Test
    fun kapsamdakiCidrdekiIpyePortScanGonderilir() {
        connect()
        store.addNetwork("Ev", "Ev Agim", "192.168.1.0/24")
        fake.sent.clear()
        val result = gateway.portScan(2, "192.168.1.50")
        assertTrue(result is LabScopeGateway.Result.Sent)
        await { it.running == com.komuta.merkezi.data.marauder.MarauderTool.PORT_SCAN }
        assertTrue(fake.sent.any { it.startsWith("portscan -a -t 2") })
    }

    // --- Pasif/aktif ayrımı: pasif komutlar kapsamdan bağımsız her zaman gider ve denetlenir ---

    @Test
    fun pasifKomutKapsamsizGiderAmaDenetlenir() {
        connect()
        fake.sent.clear()
        gateway.sendPassive(MarauderRequests.simple(com.komuta.merkezi.data.marauder.MarauderTool.BEACONS))
        await { it.data.networks.isNotEmpty() }
        assertTrue(fake.sent.any { it == "sniffbeacon" })
        assertEquals(com.komuta.merkezi.data.labscope.AuditResult.SENT, store.audit.value.first().result)
    }

    // --- Bağlantı kopması: güvenli durdurma ---

    @Test
    fun baglantiYokkenJoinVePortScanEngellenirHicbirSeyGitmez() {
        // connect() çağrılmadı: state.linked baştan false
        val r1 = gateway.joinNetwork(0, "Ev Agim", "parola123")
        val r2 = gateway.portScan(0, "10.0.0.1")
        assertTrue(r1 is LabScopeGateway.Result.Blocked)
        assertTrue(r2 is LabScopeGateway.Result.Blocked)
        assertTrue(fake.sent.isEmpty())
    }

    @Test
    fun baglantiKopunceSonrakiJoinGuvenleEngellenir() {
        connect()
        store.addNetwork("Ev", "Ev Agim", null)
        fake.unplug()
        await { it.status != MarauderStatus.CONNECTED }
        fake.sent.clear()
        val result = gateway.joinNetwork(0, "Ev Agim", "parola123")
        assertTrue("Kopuk hatta kapsamdaki ağ bile olsa gönderilmemeli", result is LabScopeGateway.Result.Blocked)
        assertTrue(fake.sent.isEmpty())
    }

    // --- Art arda tekrar eden istekler (10 dokunuş): sızıntı yok, kayıt tutarlı ---

    @Test
    fun artArda10DokunusKapsamDisindaHicbiriGitmez() {
        connect()
        fake.sent.clear()
        repeat(10) { gateway.joinNetwork(0, "Komsu Agi", "parola123") }
        assertTrue(fake.sent.none { it.startsWith("join") })
        assertEquals(10, store.audit.value.count { it.result == com.komuta.merkezi.data.labscope.AuditResult.BLOCKED })
    }

    @Test
    fun artArda10DokunusKapsamdaTekSeferSozdizimselJoinGonderilebilir() {
        connect()
        store.addNetwork("Ev", "Ev Agim", null)
        fake.sent.clear()
        // Üretimde ilk JOIN başarıyla gidince ekran parola alanını kapatır; burada katmanın kendisi
        // her çağrıda bağımsız karar verdiğini doğruluyoruz (MarauderSession zaten tek-komut kilidini uygular)
        val results = (1..10).map { gateway.joinNetwork(0, "Ev Agim", "parola123") }
        assertTrue(results.all { it is LabScopeGateway.Result.Sent })
        assertEquals(10, store.audit.value.count { it.result == com.komuta.merkezi.data.labscope.AuditResult.SENT })
    }

    // --- Oturum kimliği: kopup yeniden bağlanma yeni kimlik verir, denetim kaydına yansır ---

    @Test
    fun oturumKimligiKopupYenidenBaglanincaDegisirDenetimeYansir() {
        connect()
        store.addNetwork("Ev", "Ev Agim", null)
        gateway.joinNetwork(0, "Ev Agim", "parola123")
        await { it.data.join?.startsWith("Bağlandı") == true }
        val firstSession = store.audit.value.first().sessionId

        fake.unplug()
        await { it.status != MarauderStatus.CONNECTED }
        connect()
        gateway.joinNetwork(0, "Ev Agim", "parola456")
        await { it.data.join?.startsWith("Bağlandı") == true }
        val secondSession = store.audit.value.first().sessionId

        assertTrue(secondSession > firstSession)
    }
}
