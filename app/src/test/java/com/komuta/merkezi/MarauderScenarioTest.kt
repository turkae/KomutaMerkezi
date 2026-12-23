package com.komuta.merkezi

import com.komuta.merkezi.data.marauder.MarauderData
import com.komuta.merkezi.data.marauder.MarauderRequest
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Uygulamanın gönderebildiği HER komut için beş senaryo: başarılı, kart hatası, boş yanıt,
 * beklenmeyen çıktı, yanıtsızlık. Kart sahtedir; cevaplar kaynaktan türetilmiş biçimlerdir.
 */
class MarauderScenarioTest {
    /** Başarılı cevap ve o cevaptan sonra verinin neyi içermesi gerektiği. */
    private class Case(val request: MarauderRequest, val reply: String, val ok: (MarauderData) -> Boolean)

    private fun file(name: String) = javaClass.getResourceAsStream("/marauder/$name.txt")!!.readBytes().toString(Charsets.UTF_8)

    private fun simple(tool: MarauderTool, reply: String, ok: (MarauderData) -> Boolean) = Case(MarauderRequests.simple(tool), reply, ok)

    private val nothingButCleared: (MarauderData) -> Boolean = { it == MarauderData(info = it.info) }

    private val cases = listOf(
        simple(MarauderTool.SCAN_ALL, file("scanall")) { it.networks.size == 2 && it.clients.size == 2 },
        simple(MarauderTool.BEACONS, file("sniffbeacon")) { it.networks.size == 3 },
        simple(MarauderTool.PROBES, file("sniffprobe")) { it.probes["Ev Agim"]?.count == 2 },
        simple(MarauderTool.SAE, file("sniffsae")) { it.saeCount == 2 },
        simple(MarauderTool.PMKID, file("sniffpmkid")) { it.counters["Complete EAPOL"] == "2" },
        simple(MarauderTool.RAW, file("sniffraw")) { it.counters["Mgmt"] == "120" },
        simple(MarauderTool.DEAUTH, file("sniffdeauth")) { it.deauthCount == 2 },
        simple(MarauderTool.PINESCAN, file("sniffpinescan")) { it.pineapples.size == 1 },
        simple(MarauderTool.MULTISSID, file("sniffmultissid")) { it.multiSsid.size == 1 },
        simple(MarauderTool.PWN, file("sniffpwn")) { it.pwnagotchis["deneme"] == 7 },
        simple(MarauderTool.PING_SCAN, file("pingscan")) { it.hosts.size == 2 },
        simple(MarauderTool.ARP_SCAN, file("arpscan")) { it.hosts.size == 2 },
        simple(MarauderTool.LEAVE, "Stopping WiFi tran/recv\r\n", nothingButCleared),
        simple(MarauderTool.LIST_AP, file("list-a")) { it.apList.size == 2 },
        simple(MarauderTool.LIST_CLIENTS, file("list-c")) { it.clientList.size == 2 },
        simple(MarauderTool.LIST_PROBES, file("list-p")) { it.listEntries.size == 2 },
        simple(MarauderTool.LIST_PINE, file("list-x")) { it.listEntries.size == 1 },
        simple(MarauderTool.LIST_MULTI, file("list-m")) { it.listEntries.size == 2 },
        simple(MarauderTool.LIST_IP, file("list-i")) { it.hostList.size == 2 },
        simple(MarauderTool.CLEAR_AP, "", nothingButCleared),
        simple(MarauderTool.CLEAR_STATIONS, "", nothingButCleared),
        simple(MarauderTool.CHANNEL, "6\r\n") { it.channel == 6 },
        simple(MarauderTool.CSI_STATUS, file("csimotion")) { it.csi?.motion == 3 },
        simple(MarauderTool.CSI_RECALIBRATE, "CSI motion recalibration started; keep still for 30 seconds\r\n", nothingButCleared),
        simple(MarauderTool.INFO, file("info")) { it.info["Version"] == "v1.22.0" },
        simple(MarauderTool.REBOOT, "", nothingButCleared),
        Case(MarauderRequests.join(0, "parola123"), file("join")) { it.join?.startsWith("Bağlandı") == true },
        Case(MarauderRequests.portScan(0), file("portscan")) { it.openPorts.size == 2 },
        Case(MarauderRequests.csiStart(0), file("csimotion")) { it.csi?.ap == "Ev Agim" },
        Case(MarauderRequests.setChannel(11), file("channel")) { it.channel == 11 },
    )

    /** Kartı bağlar, [reply] cevabını kurar, komutu gönderir ve [done] olana kadar bekler. */
    private fun run(
        case: Case,
        reply: String?,
        done: (MarauderState) -> Boolean = { !it.busy },
    ): Pair<MarauderState, FakeMarauder> {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val fake = FakeMarauder()
            val session = MarauderSession(scope, fake, MarauderTiming(replyTimeoutMs = 150, idleGapMs = 2))
            return runBlocking {
                session.connect()
                withTimeout(5_000) { session.state.first { it.status == MarauderStatus.CONNECTED && !it.busy } }
                if (reply == null) fake.silent = true
                else fake.script = { line -> if (line == case.request.line) reply else null }
                session.send(case.request)
                withTimeout(5_000) { session.state.first(done) } to fake
            }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun herAracIcinSenaryoVar() {
        assertEquals(MarauderTool.entries.toSet(), cases.map { it.request.tool }.toSet())
    }

    @Test
    fun basariliYanit() = cases.forEach { c ->
        val (s, fake) = run(c, c.reply)
        val name = c.request.tool.name
        assertTrue("$name gönderilmedi", c.request.line in fake.sent)
        assertEquals(name, MarauderStatus.CONNECTED, s.status)
        assertTrue("$name veri: ${s.data}", c.ok(s.data))
        assertEquals(name, c.request.tool.takeIf { it.stream }, s.running)
    }

    @Test
    fun kartHatasi() = cases.forEach { c ->
        val (s, _) = run(c, "You did not provide the proper args\r\n")
        val name = c.request.tool.name
        assertEquals(name, "You did not provide the proper args", s.data.boardError)
        assertTrue("$name: ${s.message}", s.message!!.startsWith("Kart hatası"))
        assertNull("$name çalışıyor görünmemeli", s.running)
    }

    @Test
    fun bosYanit() = cases.forEach { c ->
        val (s, _) = run(c, "")
        val name = c.request.tool.name
        assertEquals(name, MarauderStatus.CONNECTED, s.status)
        assertTrue("$name veri: ${s.data}", nothingButCleared(s.data))
        assertEquals(name, c.request.tool.takeIf { it.stream }, s.running)
    }

    @Test
    fun beklenmeyenCikti() = cases.forEach { c ->
        val junk = "rastgele cikti\r\n### \$\$\$\r\n-- Ch: bozuk\r\n12345 abc\r\n\u0000\u0007gurultu\r\nMAC: yarim\r\n"
        val (s, _) = run(c, junk)
        val name = c.request.tool.name
        assertEquals(name, MarauderStatus.CONNECTED, s.status)
        assertTrue("$name veri: ${s.data}", nothingButCleared(s.data))
        assertNull(name, s.data.boardError)
    }

    @Test
    fun yanitsizlik() = cases.forEach { c ->
        val (s, _) = run(c, null) { it.status == MarauderStatus.NO_RESPONSE && !it.busy }
        val name = c.request.tool.name
        assertEquals(name, MarauderSession.NO_REPLY, s.message)
        assertNull(name, s.running)
    }
}
