package com.komuta.merkezi

import com.komuta.merkezi.data.marauder.MarauderRequests
import com.komuta.merkezi.data.marauder.MarauderSession
import com.komuta.merkezi.data.marauder.MarauderState
import com.komuta.merkezi.data.marauder.MarauderStatus
import com.komuta.merkezi.data.marauder.MarauderTiming
import com.komuta.merkezi.data.marauder.MarauderTool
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
import org.junit.Assert.assertTrue
import org.junit.Test

class MarauderSessionTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val fake = FakeMarauder()
    private val session = MarauderSession(scope, fake, MarauderTiming(replyTimeoutMs = 200, idleGapMs = 10, reconnectDelayMs = 20, reconnectAttempts = 3))

    @After
    fun tearDown() = scope.cancel()

    private fun await(what: (MarauderState) -> Boolean): MarauderState = runBlocking {
        withTimeout(5_000) { session.state.first(what) }
    }

    private fun connect() {
        session.connect()
        await { it.status == MarauderStatus.CONNECTED }
    }

    @Test
    fun baglanincaSurumDogrulanir() {
        connect()
        assertEquals(listOf("stopscan", "info"), fake.sent.toList())
        assertEquals("Marauder v1.22.0", session.state.value.message)
    }

    @Test
    fun yanitsizKartBagliSayilmaz() {
        fake.silent = true
        session.connect()
        val s = await { it.status == MarauderStatus.NO_RESPONSE }
        assertEquals(MarauderSession.NO_REPLY, s.message)
        assertEquals(2, fake.sent.count { it == "info" })
    }

    @Test
    fun acilamayanHatHataVerir() {
        fake.failOpen = "USB seri cihaz bulunamadı"
        session.connect()
        assertEquals("USB seri cihaz bulunamadı", await { it.status == MarauderStatus.ERROR }.message)
    }

    @Test
    fun taramaOncesiDurdurulurVeSonucGelir() {
        connect()
        fake.sent.clear()
        session.send(MarauderRequests.simple(MarauderTool.BEACONS))
        val s = await { it.running == MarauderTool.BEACONS && it.data.networks.isNotEmpty() }
        assertEquals(listOf("stopscan", "sniffbeacon"), fake.sent.toList())
        assertEquals("Ev Agim", s.data.networks.values.single().ssid)

        session.stop()
        await { it.running == null }
        assertEquals("stopscan", fake.sent.last())
    }

    @Test
    fun yankiGelmezseZamanAsimi() {
        connect()
        fake.silent = true
        session.send(MarauderRequests.simple(MarauderTool.LIST_AP))
        val s = await { it.status == MarauderStatus.NO_RESPONSE }
        assertEquals(null, s.running)
    }

    @Test
    fun parolaKayitlardaGorunmez() {
        connect()
        session.send(MarauderRequests.join(0, "cok-gizli-parola"))
        val s = await { it.data.join?.startsWith("Bağlandı") == true }
        assertTrue(fake.sent.any { "cok-gizli-parola" in it })
        assertFalse(s.log.any { "cok-gizli-parola" in it.text })
        assertTrue(s.log.any { "••••••" in it.text })
    }

    @Test
    fun kopuncaYenidenBaglanir() {
        connect()
        session.send(MarauderRequests.simple(MarauderTool.BEACONS))
        await { it.running == MarauderTool.BEACONS }
        fake.unplug()
        val s = await { it.status == MarauderStatus.CONNECTED && fake.opens == 2 }
        assertEquals(null, s.running)
        // Toplanan sonuçlar kopmada silinmez
        assertEquals(1, s.data.networks.size)
    }

    @Test
    fun geriGelmeyenKabloBaglantiYokGosterir() {
        connect()
        fake.failOpen = "cihaz yok"
        fake.unplug()
        await { it.status == MarauderStatus.DISCONNECTED && it.message == "USB kablosu çıkarıldı" }
    }

    @Test
    fun izinReddindeYenidenDenenmez() {
        connect()
        fake.denyOpen = true
        fake.unplug()
        await { it.status == MarauderStatus.ERROR }
        Thread.sleep(150) // üç yeniden deneme süresinden uzun
        assertEquals(2, fake.attempts)
        assertEquals(MarauderStatus.ERROR, session.state.value.status)
    }

    @Test
    fun bagliDegilkenKomutGitmez() {
        session.send(MarauderRequests.simple(MarauderTool.BEACONS))
        assertEquals("Önce karta bağlanın", session.state.value.message)
        assertTrue(fake.sent.isEmpty())
    }
}
