package com.komuta.merkezi.data.marauder

/**
 * Karttan gelen satırdan çıkarılan anlamlı olay. Biçimler Marauder v1.7.1 (kullanıcının kartı) ve
 * v1.22.0 kaynaklarındaki Serial.print satırlarıdır; v1.7.1 ağ satırlarına "RSSI: " / "BSSID: " ekler.
 */
sealed interface MarauderEvent {
    data class Echo(val command: String) : MarauderEvent
    data class Started(val text: String) : MarauderEvent
    data object Stopped : MarauderEvent
    data class Network(val bssid: String, val ssid: String, val channel: Int, val rssi: Int, val hidden: Boolean) : MarauderEvent
    data class Client(val station: String, val bssid: String) : MarauderEvent
    data class Probe(val client: String, val ssid: String, val channel: Int, val rssi: Int) : MarauderEvent
    data class DeauthFrame(val source: String, val destination: String, val channel: Int, val rssi: Int) : MarauderEvent
    data class SaeCommit(val source: String, val destination: String, val length: Int) : MarauderEvent
    data class Pineapple(val mac: String, val channel: Int, val rssi: Int, val detection: String, val ssid: String) : MarauderEvent
    data class MultiSsid(val mac: String, val channel: Int, val rssi: Int, val count: Int, val ssid: String) : MarauderEvent
    data class Pwnagotchi(val name: String, val pwned: Int?) : MarauderEvent
    data class Counter(val key: String, val value: String) : MarauderEvent
    data class Info(val key: String, val value: String) : MarauderEvent

    /** `list -a` satırı: [index] bağlanma ve CSI komutlarında kullanılır. */
    data class ApEntry(val index: Int, val channel: Int, val ssid: String, val rssi: Int) : MarauderEvent
    data class ClientGroup(val apIndex: Int, val ssid: String) : MarauderEvent
    data class ClientEntry(val apIndex: Int, val index: Int, val station: String) : MarauderEvent
    data class ListEntry(val list: MarauderTool, val index: Int, val text: String) : MarauderEvent
    data class Host(val ip: String) : MarauderEvent
    /** `list -i` satırı: [index] port taramasında kullanılır. */
    data class HostEntry(val index: Int, val ip: String) : MarauderEvent
    data class OpenPort(val ip: String, val port: Int) : MarauderEvent
    data class PortProgress(val ip: String, val port: Int) : MarauderEvent
    data class Channel(val channel: Int) : MarauderEvent
    data class Join(val state: JoinState, val value: String = "") : MarauderEvent
    data class Csi(val state: String, val motion: Int, val reliability: Int, val calibration: Int, val ap: String) : MarauderEvent
    data class CsiStarted(val ap: String, val channel: Int) : MarauderEvent
    /** [fatal]: kart komutu uygulamadı (çalışan akış yok). */
    data class BoardError(val text: String, val fatal: Boolean) : MarauderEvent
}

enum class JoinState { CONNECTING, FAILED, IP, GATEWAY }

/**
 * Satır ayrıştırıcı. Bazı satırlar (ör. "[0] ad", "Channel: 6", sonunda yetenek baytı olan ağ satırı) birden
 * çok komutta benzer göründüğü için çalışan akış komutu [stream] ve son sorgu [query] ayrı tutulur.
 */
class MarauderParser {
    @Volatile var stream: MarauderTool? = null
        set(value) {
            field = value
            pwnName = null
        }

    @Volatile var query: MarauderTool? = null
        set(value) {
            field = value
            listApIndex = -1
        }

    private var pwnName: String? = null
    private var listApIndex = -1

    fun parse(line: String): MarauderEvent? {
        val s = line.trim()
        if (s.isEmpty()) return null
        if (s.startsWith("#")) return MarauderEvent.Echo(s.substring(1))
        if (s.startsWith("Starting") || s.startsWith("Scanning for APs")) return MarauderEvent.Started(s)
        // "Liste doldu" uyarıları "Stopping ..." ile başlar ama akış sürer: durdurma sayılmaz
        if (LIST_FULL.any(s::contains)) return MarauderEvent.BoardError(s, fatal = false)
        if (s.startsWith("Stopping ")) return MarauderEvent.Stopped
        if (FATAL_ERRORS.any(s::startsWith)) return MarauderEvent.BoardError(s, fatal = true)
        if (s.startsWith("CSI motion is not running") || s.startsWith("There are no saved")) {
            return MarauderEvent.BoardError(s, fatal = false)
        }

        join(s)?.let { return it }
        sniff(s)?.let { return it }
        csi(s)?.let { return it }
        when (stream) {
            MarauderTool.RAW, MarauderTool.PMKID -> counter(s)
            MarauderTool.PING_SCAN, MarauderTool.ARP_SCAN -> IP.matchEntire(s)?.let { MarauderEvent.Host(it.value) }
            MarauderTool.PORT_SCAN -> port(s)
            else -> null
        }?.let { return it }
        return when (query) {
            MarauderTool.INFO -> info(s)
            MarauderTool.LIST_AP -> apEntry(s)
            MarauderTool.LIST_CLIENTS -> clientList(s)
            MarauderTool.LIST_PROBES, MarauderTool.LIST_PINE, MarauderTool.LIST_MULTI -> listEntry(s)
            MarauderTool.LIST_IP -> listEntry(s)?.takeIf { IP.matches(it.text) }?.let { MarauderEvent.HostEntry(it.index, it.text) }
            MarauderTool.CHANNEL, MarauderTool.SET_CHANNEL -> CHANNEL_LINE.matchEntire(s)?.groupValues?.get(1)?.toInt()
                ?.takeIf { it in 1..196 }?.let(MarauderEvent::Channel)
            else -> null
        }
    }

    private fun sniff(s: String): MarauderEvent? {
        STATION_AP_FIRST.matchEntire(s)?.destructured?.let { (ap, sta) -> return MarauderEvent.Client(mac(sta), mac(ap)) }
        STATION_STA_FIRST.matchEntire(s)?.destructured?.let { (sta, ap) -> return MarauderEvent.Client(mac(sta), mac(ap)) }
        BEACON.matchEntire(s)?.destructured?.let { (rssi, ch, bssid, rest) ->
            // Yetenek baytlarını yalnız yeni sürümlerin ön eksiz satırı sonuna ekler
            return network(mac(bssid), rest, ch.toInt(), rssi.toInt(), capabilityTail = !s.startsWith("RSSI: "))
        }
        PROBE.matchEntire(s)?.destructured?.let { (rssi, ch, client, ssid) ->
            return MarauderEvent.Probe(mac(client), ssid.trim(), ch.toInt(), rssi.toInt())
        }
        DEAUTH.matchEntire(s)?.destructured?.let { (rssi, ch, src, dst) ->
            return MarauderEvent.DeauthFrame(mac(src), mac(dst), ch.toInt(), rssi.toInt())
        }
        SAE.matchEntire(s)?.destructured?.let { (src, dst, len) -> return MarauderEvent.SaeCommit(mac(src), mac(dst), len.toInt()) }
        PINE.matchEntire(s)?.destructured?.let { (m, ch, rssi, det, ssid) ->
            return MarauderEvent.Pineapple(mac(m), ch.toInt(), rssi.toInt(), det.trim(), ssid.trim())
        }
        MULTI.matchEntire(s)?.destructured?.let { (m, ch, rssi, n, ssid) ->
            return MarauderEvent.MultiSsid(mac(m), ch.toInt(), rssi.toInt(), n.toInt(), ssid.trim())
        }
        if (stream == MarauderTool.PWN) {
            PWN_NAME.matchEntire(s)?.let {
                pwnName = it.groupValues[1].trim()
                return null
            }
            val name = pwnName
            val total = if (name == null) null else PWN_TOTAL.matchEntire(s)
            if (name != null && total != null) {
                pwnName = null
                return MarauderEvent.Pwnagotchi(name, total.groupValues[1].trim().toIntOrNull())
            }
        }
        return null
    }

    /**
     * "ESSID:" sonrası. Yeni sürümlerde `scanall` satırının sonuna beacon yetenek baytları ("11 04") eklenir
     * (v1.7.1 bunları ayrı "Beacon:" satırına yazar). Gizli ağda ad yerine BSSID yazılır.
     */
    private fun network(bssid: String, rest: String, channel: Int, rssi: Int, capabilityTail: Boolean): MarauderEvent.Network {
        var name = rest
        if (capabilityTail && stream == MarauderTool.SCAN_ALL) name = name.replace(CAPABILITY_BYTES, "")
        name = name.filter { it >= ' ' }.trim()
        val hidden = name.isEmpty() || name.equals(bssid, ignoreCase = true)
        return MarauderEvent.Network(bssid, if (hidden) "" else name, channel, rssi, hidden)
    }

    private fun join(s: String): MarauderEvent? = when {
        s.startsWith("Connecting to WiFi") -> MarauderEvent.Join(JoinState.CONNECTING)
        s.startsWith("Could not connect to WiFi") -> MarauderEvent.Join(JoinState.FAILED)
        s.startsWith("IP address: ") -> MarauderEvent.Join(JoinState.IP, s.removePrefix("IP address: "))
        s.startsWith("Gateway: ") -> MarauderEvent.Join(JoinState.GATEWAY, s.removePrefix("Gateway: "))
        else -> null
    }

    private fun csi(s: String): MarauderEvent? {
        CSI_START.find(s)?.destructured?.let { (ap, ch) -> return MarauderEvent.CsiStarted(ap, ch.toInt()) }
        if (!s.startsWith("CSI motion | ")) return null
        val fields = s.removePrefix("CSI motion | ").split(" | ").mapNotNull {
            val i = it.indexOf('=')
            if (i <= 0) null else it.substring(0, i) to it.substring(i + 1)
        }.toMap()
        return MarauderEvent.Csi(
            state = fields["state"] ?: return null,
            motion = fields["motion"]?.toIntOrNull() ?: return null,
            reliability = fields["reliability"]?.toIntOrNull() ?: 0,
            calibration = fields["calibration"]?.removeSuffix("%")?.toIntOrNull() ?: 0,
            ap = fields["AP"]?.trim('"').orEmpty(),
        )
    }

    private fun info(s: String): MarauderEvent? {
        val i = s.indexOf(':')
        if (i <= 0) return null
        val key = s.substring(0, i).trim()
        if (key !in INFO_KEYS) return null
        return MarauderEvent.Info(key, s.substring(i + 1).trim())
    }

    private fun counter(s: String): MarauderEvent? {
        COUNTER.matchEntire(s)?.destructured?.let { (k, v) -> return MarauderEvent.Counter(k, v) }
        RSSI_RANGE.matchEntire(s)?.destructured?.let { (lo, hi) -> return MarauderEvent.Counter("RSSI", "$lo … $hi") }
        return null
    }

    private fun apEntry(s: String): MarauderEvent? = AP_ENTRY.matchEntire(s)?.destructured?.let { (i, ch, ssid, rssi) ->
        MarauderEvent.ApEntry(i.toInt(), ch.toInt(), ssid.trim(), rssi.toInt())
    }

    private fun clientList(s: String): MarauderEvent? {
        CLIENT_GROUP.matchEntire(s)?.destructured?.let { (i, ssid, _) ->
            listApIndex = i.toInt()
            return MarauderEvent.ClientGroup(listApIndex, ssid.trim())
        }
        CLIENT_ENTRY.matchEntire(s)?.destructured?.let { (i, m) ->
            if (listApIndex >= 0) return MarauderEvent.ClientEntry(listApIndex, i.toInt(), mac(m))
        }
        return null
    }

    private fun listEntry(s: String): MarauderEvent.ListEntry? = LIST_ENTRY.matchEntire(s)?.destructured?.let { (i, text) ->
        MarauderEvent.ListEntry(query ?: MarauderTool.LIST_PROBES, i.toInt(), text.trim())
    }

    private fun port(s: String): MarauderEvent? {
        PORT_PROGRESS.matchEntire(s)?.destructured?.let { (ip, p) -> return MarauderEvent.PortProgress(ip, p.toInt()) }
        OPEN_PORT.matchEntire(s)?.destructured?.let { (ip, p) -> return MarauderEvent.OpenPort(ip, p.toInt()) }
        return null
    }

    private fun mac(s: String) = s.uppercase()

    private companion object {
        val FATAL_ERRORS = listOf("Invalid AP index", "You did not provide", "You did not specify", "CSI motion start failed")
        val LIST_FULL = listOf("List Full - Cannot add more", "detection until scan is restarted")
        const val SIGNAL = """(?:RSSI: )?(-?\d+) Ch: (\d+)"""
        const val MAC = "([0-9a-fA-F]{2}(?::[0-9a-fA-F]{2}){5})"
        val STATION_AP_FIRST = Regex("""\d+: ap: $MAC -> sta: $MAC""")
        val STATION_STA_FIRST = Regex("""\d+: sta: $MAC -> ap: $MAC""")
        val BEACON = Regex("""$SIGNAL (?:BSSID: )?$MAC (?:ESSID Len: \d+ )?ESSID:(.*)""")
        val CAPABILITY_BYTES = Regex("""\s+[0-9A-F]{2} [0-9A-F]{2}\s*$""")
        val PROBE = Regex("""$SIGNAL Client: $MAC Requesting:(.*)""")
        val DEAUTH = Regex("""$SIGNAL (?:BSSID: )?$MAC -> $MAC""")
        val CHANNEL_LINE = Regex("""(?:(?:Current|Set) channel: )?(\d{1,3})""")
        val PWN_NAME = Regex("""(?:Pwnagotchi )?Name: (.*)""")
        val PWN_TOTAL = Regex("""Pwnd (?:#|Totals): (.*)""")
        val SAE = Regex("""$MAC -> $MAC(?: ACT: [0-9A-F ]*?)? Frame Len: (\d+)""")
        val PINE = Regex("""MAC: $MAC CH: (\d+) RSSI: (-?\d+) DET: (.*?) SSID:(.*)""")
        val MULTI = Regex("""MAC: $MAC CH: (\d+) RSSI: (-?\d+) SSIDs: (\d+) SSID:(.*)""")
        val CSI_START = Regex("""^CSI motion started: AP="(.*)" BSSID=\S+ channel=(\d+)""")
        val INFO_KEYS = setOf("Firmware", "Version", "Hardware", "FCC ID", "App partition", "ESP-IDF", "WSL Bypass", "Station MAC", "AP MAC", "SD Card", "SD Card Size")
        val COUNTER = Regex("""(Mgmt|Data|Channel|Beacon|Probe Req|Probe Res|Deauth|EAPOL|Complete EAPOL): (\d+)""")
        val RSSI_RANGE = Regex("""RSSI: (-?\d+) - (-?\d+)""")
        val AP_ENTRY = Regex("""\[(\d+)]\[CH:(\d+)] (.*) (-?\d+)(?: \(selected\))?""")
        val CLIENT_GROUP = Regex("""\[(\d+)] (.*) (-?\d+):""")
        val CLIENT_ENTRY = Regex("""\[(\d+)] $MAC(?: \(selected\))?""")
        val LIST_ENTRY = Regex("""\[(\d+)] (.+)""")
        val IP = Regex("""(?:\d{1,3}\.){3}\d{1,3}""")
        val OPEN_PORT = Regex("""((?:\d{1,3}\.){3}\d{1,3}): (\d{1,5})""")
        val PORT_PROGRESS = Regex("""Checking IP: (\S+) Port: (\d+)""")
    }
}
