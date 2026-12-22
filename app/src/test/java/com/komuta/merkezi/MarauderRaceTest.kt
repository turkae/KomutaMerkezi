package com.komuta.merkezi

import com.komuta.merkezi.data.marauder.MarauderRequests
import com.komuta.merkezi.data.marauder.MarauderSession
import com.komuta.merkezi.data.marauder.MarauderState
import com.komuta.merkezi.data.marauder.MarauderStatus
import com.komuta.merkezi.data.marauder.MarauderTiming
import com.komuta.merkezi.data.marauder.MarauderTool
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

/** Yarış durumları: kesme, art arda dokunma, kopma anında yanıt, yeniden bağlanma. */
class MarauderRaceTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val fake = FakeMarauder()
    private val session = newSession(fake)

    private fun newSession(card: FakeMarauder) = MarauderSession(
        scope, card,
        MarauderTiming(replyTimeoutMs = 300, idleGapMs = 5, reconnectDelayMs = 20, reconnectAttempts = 3, waitDeviceMs = 5_000),
    )

    @After
    fun tearDown() = scope.cancel()

    private fun await(s: MarauderSession = session, what: (MarauderState) -> Boolean): MarauderState = runBlocking {
        withTimeout(5_000) { s.state.first(what) }
    }

    private fun connect(s: MarauderSession = session) {
        s.connect()
        await(s) { it.status == MarauderStatus.CONNECTED && !it.busy }
    }

    private fun eventually(what: () -> Boolean) {
        val until = System.currentTimeMillis() + 3_000
        while (!what()) {
            if (System.currentTimeMillis() > until) throw AssertionError("beklenen durum oluşmadı")
            Thread.sleep(5)
        }
    }

    private fun together(vararg actions: () -> Unit) {
        val go = CountDownLatch(1)
        val threads = actions.map { a -> thread { go.await(); a() } }
        go.countDown()
        threads.forEach { it.join(5_000) }
    }

    @Test
    fun onDokunusTekKomutGonderir() {
        connect()
        fake.silent = true
        fake.sent.clear()
        repeat(10) { session.send(MarauderRequests.simple(MarauderTool.BEACONS)) }
        await { !it.busy }
        // Kart durdurmayı onaylamadı: asıl komut da gönderilmez, kuyrukta tekrar kalmaz
        assertEquals(listOf("stopscan"), fake.sent.toList())
        Thread.sleep(400)
        assertEquals(1, fake.sent.size)

        // Aynı anda 10 iş parçacığından: komut yankı beklerken hepsi gelir
        fake.sent.clear()
        together(*Array(10) { { session.send(MarauderRequests.simple(MarauderTool.LIST_AP)) } })
        await { !it.busy }
        Thread.sleep(400)
        assertEquals(listOf("list -a"), fake.sent.toList())
    }

    @Test
    fun devamEdenYazmaKesmeyiBekletmezSonrasindaYazilmaz() {
        connect()
        fake.sent.clear()
        val gate = CountDownLatch(1)
        fake.writeGate = gate
        session.send(MarauderRequests.simple(MarauderTool.BEACONS))
        eventually { session.state.value.log.any { it.outgoing && it.text == "stopscan" && session.state.value.busy } }
        val started = System.currentTimeMillis()
        session.disconnect()
        assertTrue(System.currentTimeMillis() - started < 500)
        gate.countDown()
        eventually { fake.closes == 1 }
        Thread.sleep(100)
        // En fazla kesmeden önce başlamış yazma tamamlanır; arkasından asıl komut gelmez
        assertFalse("sniffbeacon" in fake.sent)
        assertEquals(MarauderStatus.DISCONNECTED, session.state.value.status)
        assertNull(session.state.value.running)
        assertNull(session.state.value.message)
    }

    @Test
    fun eskiPortKapanmadanYenisiAcilmaz() {
        connect()
        fake.closeDelayMs = 150
        session.disconnect()
        session.connect()
        await { it.status == MarauderStatus.CONNECTED && !it.busy }
        assertEquals(listOf("open", "close", "open"), fake.events.toList())
    }

    @Test
    fun baglantiSurerkenKomutAlinmaz() {
        val gate = CompletableDeferred<Unit>()
        fake.gate = gate
        session.connect()
        await { it.status == MarauderStatus.PERMISSION }
        session.send(MarauderRequests.simple(MarauderTool.BEACONS))
        session.stop()
        assertTrue(session.state.value.message!!.startsWith("Bağlantı sürüyor"))
        assertTrue(fake.sent.isEmpty())
        gate.complete(Unit)
        await { it.status == MarauderStatus.CONNECTED && !it.busy }
        assertEquals(listOf("stopscan", "info"), fake.sent.toList())
    }

    @Test
    fun onBaglanVeKesTekSeferCalisir() {
        together(*Array(10) { { session.connect() } })
        await { it.status == MarauderStatus.CONNECTED }
        assertEquals(1, fake.opens)
        together(*Array(10) { { session.disconnect() } })
        eventually { fake.closes == 1 }
        Thread.sleep(100)
        assertEquals(1, fake.closes)
        assertEquals(MarauderStatus.DISCONNECTED, session.state.value.status)
    }

    @Test
    fun kesmeSirasindaKomutGonderilirse() {
        repeat(40) { round ->
            val card = FakeMarauder()
            val s = newSession(card)
            connect(s)
            together(
                { repeat(5) { s.send(MarauderRequests.simple(MarauderTool.BEACONS)) } },
                { if (round % 2 == 0) Thread.yield(); s.disconnect() },
            )
            // Kesme döndükten sonra yeni yazma başlamaz
            Thread.sleep(3)
            val written = card.sent.size
            Thread.sleep(20)
            s.send(MarauderRequests.simple(MarauderTool.LIST_AP))
            assertEquals("tur $round", written, card.sent.size)
            val state = s.state.value
            assertEquals(MarauderStatus.DISCONNECTED, state.status)
            assertFalse(state.busy)
            assertNull(state.running)
            eventually { card.closes == 1 }
        }
    }

    @Test
    fun kesilenKomutunZamanAsimiSonradanDurumuBozmaz() {
        connect()
        fake.silent = true
        session.send(MarauderRequests.simple(MarauderTool.LIST_AP))
        await { it.busy }
        session.disconnect()
        assertFalse(session.state.value.busy)
        Thread.sleep(500) // yankı süresinden uzun
        assertEquals(MarauderStatus.DISCONNECTED, session.state.value.status)
        assertNull(session.state.value.message)
    }

    @Test
    fun kopmadaGecikenYanitYokSayilirVeKomutTekrarlanmaz() {
        connect()
        fake.silent = true
        fake.sent.clear()
        session.send(MarauderRequests.simple(MarauderTool.LIST_AP))
        eventually { "list -a" in fake.sent }
        val old = fake.listener!!
        fake.present = false
        fake.unplug()
        await { it.status == MarauderStatus.WAITING_DEVICE && !it.busy }
        val late = "#list -a\r\n[0][CH:6] Gec Kalan -40\r\n".toByteArray()
        old.onBytes(late, late.size)
        assertTrue(session.state.value.data.apList.isEmpty())
        assertNull(session.state.value.running)

        fake.silent = false
        fake.present = true
        val s = await { it.status == MarauderStatus.CONNECTED && !it.busy }
        assertTrue(s.message!!, s.message!!.endsWith("yarım kalan komut tekrar gönderilmedi"))
        assertEquals(1, fake.sent.count { it == "list -a" })
        assertEquals(2, fake.opens)
        // Eski bağlantıdan hâlâ bayt gelse de yeni oturuma karışmaz
        old.onBytes(late, late.size)
        old.onClosed("eski hat")
        assertTrue(session.state.value.data.apList.isEmpty())
        assertEquals(MarauderStatus.CONNECTED, session.state.value.status)
    }

    @Test
    fun yankidanOncekiSatirYeniKomutaYazilmaz() {
        connect()
        // Önceki "list -a" cevabından geç kalan satır, "list -p" yankısından önce gelir
        fake.beforeEcho = { line -> if (line == "list -p") "[0][CH:6] Eski Ag -40\r\n" else null }
        fake.script = { line -> if (line == "list -p") "[0] Aranan\r\n" else null }
        session.send(MarauderRequests.simple(MarauderTool.LIST_PROBES))
        val s = await { !it.busy }
        assertEquals(listOf("Aranan"), s.data.listEntries.map { it.text })
    }

    @Test
    fun komutlarSirasiylaGider() {
        connect()
        fake.sent.clear()
        listOf(MarauderTool.BEACONS, MarauderTool.LIST_AP, MarauderTool.PROBES).forEach {
            session.send(MarauderRequests.simple(it))
            await { s -> !s.busy }
        }
        assertEquals(listOf("stopscan", "sniffbeacon", "list -a", "stopscan", "sniffprobe"), fake.sent.toList())
        assertEquals(MarauderTool.PROBES, session.state.value.running)
    }
}
