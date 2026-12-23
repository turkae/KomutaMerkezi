package com.komuta.merkezi

import com.komuta.merkezi.data.marauder.LineAssembler
import com.komuta.merkezi.data.marauder.MarauderData
import com.komuta.merkezi.data.marauder.MarauderEvent
import com.komuta.merkezi.data.marauder.MarauderParser
import com.komuta.merkezi.data.marauder.MarauderRequests
import com.komuta.merkezi.data.marauder.MarauderTool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Örnekler `resources/marauder/` altındadır: gerçek kart kaydı değil, Marauder kaynağındaki
 * Serial.print biçimlerinden türetilmiştir (bkz. oradaki README).
 */
class MarauderParserTest {
    private fun bytes(name: String) = javaClass.getResourceAsStream("/marauder/$name.txt")!!.readBytes()

    /** [chunk] baytlık parçalarla besler: USB okumaları satır ortasında bölünür. */
    private fun run(
        name: String,
        stream: MarauderTool? = null,
        query: MarauderTool? = null,
        chunk: Int = 7,
    ): Pair<MarauderData, List<MarauderEvent>> {
        val assembler = LineAssembler()
        val parser = MarauderParser().also { it.stream = stream; it.query = query }
        val events = ArrayList<MarauderEvent>()
        val all = bytes(name)
        var at = 0
        while (at < all.size) {
            val part = all.copyOfRange(at, minOf(all.size, at + chunk))
            assembler.feed(part).forEach { line -> if (!line.corrupt) parser.parse(line.text)?.let(events::add) }
            at += chunk
        }
        return events.fold(MarauderData()) { d, e -> d.apply(e) } to events
    }

    @Test
    fun info() {
        val (d, _) = run("info", query = MarauderTool.INFO)
        assertEquals("Marauder", d.info["Firmware"])
        assertEquals("v1.22.0", d.info["Version"])
        assertEquals("Flipper Zero Dev Board", d.info["Hardware"])
        assertEquals("aa:bb:cc:00:11:22", d.info["Station MAC"])
        assertEquals("Not Connected", d.info["SD Card"])
    }

    @Test
    fun scanAllAgVeCihaz() {
        val (d, _) = run("scanall", stream = MarauderTool.SCAN_ALL)
        val home = d.networks.getValue("A4:2B:8C:01:02:03")
        assertEquals("Ev Agim", home.ssid)
        assertEquals(6, home.channel)
        assertEquals(-42, home.rssi)
        assertTrue(d.networks.getValue("10:20:30:40:50:60").hidden)
        assertEquals("A4:2B:8C:01:02:03", d.clients["3C:5A:B4:AA:BB:CC"])
        assertEquals("A4:2B:8C:01:02:03", d.clients["9C:B6:D0:11:22:33"])
    }

    @Test
    fun beacon() {
        val (d, _) = run("sniffbeacon", stream = MarauderTool.BEACONS)
        assertEquals(3, d.networks.size)
        assertEquals("Kafe 2G", d.networks.getValue("B8:27:EB:44:55:66").ssid)
        assertTrue(d.networks.getValue("10:20:30:40:50:60").hidden)
        assertEquals(mapOf(1 to 2, 13 to 1), d.channelUse)
    }

    @Test
    fun probe() {
        val (d, _) = run("sniffprobe", stream = MarauderTool.PROBES)
        assertEquals(2, d.probes.getValue("Ev Agim").count)
        assertEquals(2, d.probes.getValue("Ev Agim").clients.size)
        assertEquals(1, d.probes.getValue("").count)
    }

    @Test
    fun deauthVeSae() {
        val (d, _) = run("sniffdeauth", stream = MarauderTool.DEAUTH)
        assertEquals(2, d.deauthCount)
        assertEquals("3C:5A:B4:AA:BB:CC", d.recentDeauth.first().destination)
        val (s, _) = run("sniffsae", stream = MarauderTool.SAE)
        assertEquals(2, s.saeCount)
    }

    @Test
    fun paketSayaclari() {
        val (d, _) = run("sniffraw", stream = MarauderTool.RAW)
        assertEquals("120", d.counters["Mgmt"])
        assertEquals("340", d.counters["Data"])
        assertEquals("2", d.counters["EAPOL"])
        assertEquals("-90 … -30", d.counters["RSSI"])
    }

    @Test
    fun pmkidSayaclari() {
        val (d, _) = run("sniffpmkid", stream = MarauderTool.PMKID)
        assertEquals("9", d.counters["EAPOL"])
        assertEquals("2", d.counters["Complete EAPOL"])
        assertEquals("-88 … -29", d.counters["RSSI"])
    }

    @Test
    fun algilayicilar() {
        val (p, _) = run("sniffpinescan", stream = MarauderTool.PINESCAN)
        assertEquals("Free WiFi", p.pineapples.getValue("00:13:37:AA:BB:CC").ssid)
        assertEquals("SUSP_OUI", p.pineapples.getValue("00:13:37:AA:BB:CC").detection)
        val (m, _) = run("sniffmultissid", stream = MarauderTool.MULTISSID)
        assertEquals(4, m.multiSsid.getValue("02:11:22:33:44:55").count)
        val (w, _) = run("sniffpwn", stream = MarauderTool.PWN)
        assertEquals(7, w.pwnagotchis["deneme"])
    }

    /** Pineapple algılamasının ikinci yolu: firmware OUI eşleşmesi değil, şüpheli "tag + capability"
     * bayrağı üretince `DET: TAG+SUSP_CAP` yazar (kaynak: esp32marauder WiFiScan.cpp satır ~8578).
     * Önceki `algilayicilar()` testi yalnız `SUSP_OUI` yolunu kapsıyordu. */
    @Test
    fun pinescanEtiketVeYetenekBayragiDaAyristirilir() {
        val (p, _) = run("sniffpinescan_tagcap", stream = MarauderTool.PINESCAN)
        val e = p.pineapples.getValue("00:0C:43:11:22:33")
        assertEquals("TAG+SUSP_CAP", e.detection)
        assertEquals("Corp_Guest", e.ssid)
    }

    @Test
    fun listeler() {
        val (a, _) = run("list-a", query = MarauderTool.LIST_AP)
        assertEquals(listOf("Ev Agim", "Kafe 2G"), a.apList.map { it.ssid })
        assertEquals(listOf(0, 1), a.apList.map { it.index })
        assertEquals(11, a.apList[1].channel)

        val (c, _) = run("list-c", query = MarauderTool.LIST_CLIENTS)
        assertEquals(2, c.clientList.getValue("#0 Ev Agim").size)
        assertEquals(0, c.clientList.getValue("#1 Kafe 2G").size)

        val (p, _) = run("list-p", query = MarauderTool.LIST_PROBES)
        assertEquals(listOf("Ev Agim", "Ofis"), p.listEntries.map { it.text })

        val (i, _) = run("list-i", query = MarauderTool.LIST_IP)
        assertEquals(listOf("192.168.1.1", "192.168.1.34"), i.hostList.map { it.ip })
    }

    @Test
    fun supheliListeleriVeArp() {
        val (x, _) = run("list-x", query = MarauderTool.LIST_PINE)
        assertEquals(listOf("-40 Free WiFi"), x.listEntries.map { it.text })
        val (m, _) = run("list-m", query = MarauderTool.LIST_MULTI)
        assertEquals(listOf("-58 Airport", "-71 Hotel"), m.listEntries.map { it.text })
        val (a, _) = run("arpscan", stream = MarauderTool.ARP_SCAN)
        assertEquals(listOf("192.168.1.1", "192.168.1.34"), a.hosts)
    }

    @Test
    fun kartHataSatirlari() {
        val (d, events) = run("errors", query = MarauderTool.JOIN)
        assertEquals(3, events.count { it is MarauderEvent.BoardError })
        assertEquals("Bağlanılamadı (parola ya da sinyal)", d.join)
        assertEquals("You did not provide the proper args", d.boardError)
    }

    @Test
    fun agTanilama() {
        val (h, _) = run("pingscan", stream = MarauderTool.PING_SCAN)
        assertEquals(listOf("192.168.1.1", "192.168.1.34"), h.hosts)
        val (p, _) = run("portscan", stream = MarauderTool.PORT_SCAN)
        assertEquals(listOf(53, 80), p.openPorts.map { it.port })
        assertEquals(1000, p.portProgress?.port)
        val (j, _) = run("join", query = MarauderTool.JOIN)
        assertEquals("Bağlandı · kart IP: 192.168.1.50 · ağ geçidi 192.168.1.1", j.join)
    }

    @Test
    fun kanalVeHareket() {
        val (c, _) = run("channel", query = MarauderTool.SET_CHANNEL)
        assertEquals(11, c.channel)
        val (m, _) = run("csimotion", stream = MarauderTool.CSI_START)
        assertEquals("IDLE", m.csi?.state)
        assertEquals(3, m.csi?.motion)
        assertEquals(100, m.csi?.calibration)
        assertEquals("Ev Agim", m.csi?.ap)
    }

    @Test
    fun tekBaytlikParcalarAyniSonucuVerir() {
        assertEquals(run("scanall", stream = MarauderTool.SCAN_ALL, chunk = 1).first, run("scanall", stream = MarauderTool.SCAN_ALL, chunk = 4096).first)
    }

    @Test
    fun bozukVeTanimsizSatirlarSonucaKarismaz() {
        val assembler = LineAssembler(maxLine = 64)
        val noise = byteArrayOf(0x00, 0xFF.toByte(), 0x13, '\n'.code.toByte())
        assertTrue(assembler.feed(noise).single().corrupt)
        // Satır sonu gelmeyen akış belleği büyütmez
        assertTrue(assembler.feed(ByteArray(64) { 'x'.code.toByte() }).single().corrupt)
        // İkili paket bloğu atlanır, sonrasındaki satır okunur
        val block = "ok\r\n[BUF/BEGIN]".toByteArray() + byteArrayOf(1, 2, '\n'.code.toByte(), 3) + "[BUF/CLOSE]sonra\r\n".toByteArray()
        assertEquals(listOf("ok", "sonra"), assembler.feed(block).map { it.text })
        val parser = MarauderParser().also { it.stream = MarauderTool.BEACONS }
        listOf("rastgele yazı", "-50 Ch: x yanlış", "Name: tuzak", "[0] liste dışı", "").forEach { assertNull(it, parser.parse(it)) }
    }

    @Test
    fun parolaGonderimiVeSinirlar() {
        assertEquals("join -a 2 -p \"a b cdefg\"", MarauderRequests.join(2, "a b cdefg").line)
        assertEquals("join -a 2 -p 'a\"bcdefgh'", MarauderRequests.join(2, "a\"bcdefgh").line)
        assertTrue("parolasız hâli" !in MarauderRequests.join(2, "gizli-parola").secretShown)
        assertTrue(runCatching { MarauderRequests.join(0, "kisa") }.isFailure)
        assertTrue(runCatching { MarauderRequests.join(0, "satir\nsonu123") }.isFailure)
        assertTrue(runCatching { MarauderRequests.setChannel(15) }.isFailure)
        // Saldırı komutu üretilemez
        assertTrue(MarauderTool.entries.none { it.command.startsWith("attack") || it.command.startsWith("evilportal") || it.command.startsWith("karma") })
    }

    @Test
    fun v171AgVeCihazSatirlari() {
        val (d, _) = run("v171-scanall", stream = MarauderTool.SCAN_ALL)
        assertEquals(3, d.networks.size)
        assertEquals("Ev Agim", d.networks.getValue("A4:2B:8C:01:02:03").ssid)
        assertTrue(d.networks.getValue("10:20:30:40:50:60").hidden)
        // Ad gerçekten "AB CD" ile bitiyor: v1.7.1'de yetenek baytı diye kırpılmaz
        assertEquals("Kat 2 AB CD", d.networks.getValue("B8:27:EB:44:55:66").ssid)
        assertEquals(2, d.clients.size)
    }

    @Test
    fun v171BeaconProbeDeauth() {
        val (b, _) = run("v171-sniffbeacon", stream = MarauderTool.BEACONS)
        assertEquals(mapOf(1 to 2, 13 to 1), b.channelUse)
        assertEquals("Kafe 2G", b.networks.getValue("B8:27:EB:44:55:66").ssid)
        assertTrue(b.networks.getValue("10:20:30:40:50:60").hidden)

        val (p, _) = run("v171-sniffprobe", stream = MarauderTool.PROBES)
        assertEquals(2, p.probes.getValue("Ev Agim").clients.size)
        assertEquals(1, p.probes.getValue("").count)

        val (x, _) = run("v171-sniffdeauth", stream = MarauderTool.DEAUTH)
        assertEquals(2, x.deauthCount)
        assertEquals("FF:FF:FF:FF:FF:FF", x.recentDeauth.first().destination)
    }

    @Test
    fun v171KanalPwnagotchiVeListeDolu() {
        val parser = MarauderParser().also { it.query = MarauderTool.CHANNEL }
        assertEquals(MarauderEvent.Channel(6), parser.parse("Current channel: 6"))
        assertEquals(MarauderEvent.Channel(11), parser.parse("Set channel: 11"))
        parser.stream = MarauderTool.PWN
        assertNull(parser.parse("Pwnagotchi Name: deneme"))
        assertEquals(MarauderEvent.Pwnagotchi("deneme", 7), parser.parse("Pwnd Totals: 7"))
        // Liste doldu uyarısı akışın durduğu anlamına gelmez
        val full = parser.parse("Stopping PineScan detection until scan is restarted")
        assertTrue(full is MarauderEvent.BoardError && !full.fatal)
    }

    @Test
    fun v171deOlmayanKomutlar() {
        for (tool in listOf(MarauderTool.SAE, MarauderTool.ARP_SCAN, MarauderTool.LIST_PINE, MarauderTool.CSI_START)) {
            assertTrue(!tool.availableOn("v1.7.1"))
            assertTrue(tool.availableOn("v1.22.0"))
        }
        assertTrue(MarauderTool.DEAUTH.availableOn("v1.7.1"))
        assertTrue(MarauderTool.LIST_AP.availableOn(null))
    }
}
