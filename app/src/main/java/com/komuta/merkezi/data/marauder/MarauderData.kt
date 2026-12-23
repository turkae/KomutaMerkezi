package com.komuta.merkezi.data.marauder

/** Karttan gelen olaylardan biriken sonuçlar. Yalnız gerçek satırlardan dolar; örnek veri yoktur. */
data class MarauderData(
    val networks: Map<String, SeenNetwork> = emptyMap(),
    /** İstasyon MAC -> bağlı olduğu BSSID. */
    val clients: Map<String, String> = emptyMap(),
    val probes: Map<String, SeenProbe> = emptyMap(),
    val deauthCount: Int = 0,
    val recentDeauth: List<MarauderEvent.DeauthFrame> = emptyList(),
    val saeCount: Int = 0,
    val pineapples: Map<String, MarauderEvent.Pineapple> = emptyMap(),
    val multiSsid: Map<String, MarauderEvent.MultiSsid> = emptyMap(),
    val pwnagotchis: Map<String, Int?> = emptyMap(),
    val counters: Map<String, String> = emptyMap(),
    val info: Map<String, String> = emptyMap(),
    val apList: List<MarauderEvent.ApEntry> = emptyList(),
    /** `list -c` sonucu: ağ adı -> cihaz MAC'leri. */
    val clientList: Map<String, List<String>> = emptyMap(),
    val listEntries: List<MarauderEvent.ListEntry> = emptyList(),
    val hosts: List<String> = emptyList(),
    val hostList: List<MarauderEvent.HostEntry> = emptyList(),
    val openPorts: List<MarauderEvent.OpenPort> = emptyList(),
    val portProgress: MarauderEvent.PortProgress? = null,
    val channel: Int? = null,
    val join: String? = null,
    val csi: MarauderEvent.Csi? = null,
    val boardError: String? = null,
) {
    /** Kanal -> görülen ağ sayısı (beacon dinlemesi ve liste birlikte). */
    val channelUse: Map<Int, Int>
        get() = (if (networks.isNotEmpty()) networks.values.map { it.channel } else apList.map { it.channel })
            .groupingBy { it }.eachCount().toSortedMap()

    /** Aynı adlı birden çok BSSID: sahte ikiz olabilir (ya da aynı ağın birden çok erişim noktası). */
    val duplicateNames: Map<String, List<SeenNetwork>>
        get() = networks.values.filter { !it.hidden }.groupBy { it.ssid }.filterValues { it.size > 1 }

    fun apply(e: MarauderEvent): MarauderData = when (e) {
        is MarauderEvent.Network -> {
            val old = networks[e.bssid]
            val ssid = e.ssid.ifEmpty { old?.ssid.orEmpty() }
            copy(networks = bounded(networks, e.bssid, SeenNetwork(e.bssid, ssid, e.channel, e.rssi, ssid.isEmpty(), (old?.seen ?: 0) + 1)))
        }
        is MarauderEvent.Client -> copy(clients = bounded(clients, e.station, e.bssid))
        is MarauderEvent.Probe -> {
            val old = probes[e.ssid]
            val seen = SeenProbe(e.ssid, (old?.count ?: 0) + 1, (old?.clients.orEmpty() + e.client).take(32).toSet(), e.rssi)
            copy(probes = bounded(probes, e.ssid, seen))
        }
        is MarauderEvent.DeauthFrame -> copy(deauthCount = deauthCount + 1, recentDeauth = (listOf(e) + recentDeauth).take(30))
        is MarauderEvent.SaeCommit -> copy(saeCount = saeCount + 1)
        is MarauderEvent.Pineapple -> copy(pineapples = bounded(pineapples, e.mac, e))
        is MarauderEvent.MultiSsid -> copy(multiSsid = bounded(multiSsid, e.mac, e))
        is MarauderEvent.Pwnagotchi -> copy(pwnagotchis = bounded(pwnagotchis, e.name, e.pwned))
        is MarauderEvent.Counter -> copy(counters = counters + (e.key to e.value))
        is MarauderEvent.Info -> copy(info = info + (e.key to e.value))
        is MarauderEvent.ApEntry -> copy(apList = (apList.filter { it.index != e.index } + e).sortedBy { it.index })
        is MarauderEvent.ClientGroup -> copy(clientList = clientList + (groupKey(e.apIndex, e.ssid) to emptyList()))
        is MarauderEvent.ClientEntry -> {
            val key = clientList.keys.firstOrNull { it.startsWith("#${e.apIndex} ") } ?: groupKey(e.apIndex, "")
            copy(clientList = clientList + (key to (clientList[key].orEmpty() + e.station).distinct()))
        }
        is MarauderEvent.ListEntry -> copy(listEntries = listEntries + e)
        is MarauderEvent.Host -> if (e.ip in hosts) this else copy(hosts = (hosts + e.ip).takeLast(LIMIT))
        is MarauderEvent.HostEntry -> copy(hostList = hostList.filter { it.index != e.index } + e)
        is MarauderEvent.OpenPort -> if (e in openPorts) this else copy(openPorts = (openPorts + e).takeLast(LIMIT))
        is MarauderEvent.PortProgress -> copy(portProgress = e)
        is MarauderEvent.Channel -> copy(channel = e.channel)
        is MarauderEvent.Join -> copy(
            join = when (e.state) {
                JoinState.CONNECTING -> "Bağlanılıyor…"
                JoinState.FAILED -> "Bağlanılamadı (parola ya da sinyal)"
                JoinState.IP -> "Bağlandı · kart IP: ${e.value}"
                JoinState.GATEWAY -> "${join.orEmpty()} · ağ geçidi ${e.value}"
            },
        )
        is MarauderEvent.Csi -> copy(csi = e)
        is MarauderEvent.CsiStarted -> copy(csi = MarauderEvent.Csi("ayarlanıyor", 0, 0, 0, e.ap))
        is MarauderEvent.BoardError -> copy(boardError = e.text)
        is MarauderEvent.Echo, is MarauderEvent.Started, MarauderEvent.Stopped -> this
    }

    /** Sorgu yeniden gönderilirken eski cevabın yerine yenisi yazılsın diye ilgili alanı boşaltır. */
    fun clearedFor(tool: MarauderTool): MarauderData = when (tool) {
        MarauderTool.LIST_AP -> copy(apList = emptyList(), boardError = null)
        MarauderTool.LIST_CLIENTS -> copy(clientList = emptyMap(), boardError = null)
        MarauderTool.LIST_PROBES, MarauderTool.LIST_PINE, MarauderTool.LIST_MULTI -> copy(listEntries = emptyList(), boardError = null)
        MarauderTool.LIST_IP -> copy(hostList = emptyList(), boardError = null)
        MarauderTool.INFO -> copy(info = emptyMap(), boardError = null)
        MarauderTool.RAW, MarauderTool.PMKID -> copy(counters = emptyMap(), boardError = null)
        MarauderTool.PORT_SCAN -> copy(openPorts = emptyList(), portProgress = null, boardError = null)
        MarauderTool.JOIN -> copy(join = null, boardError = null)
        MarauderTool.CLEAR_AP -> copy(networks = emptyMap(), apList = emptyList(), boardError = null)
        MarauderTool.CLEAR_STATIONS -> copy(clients = emptyMap(), clientList = emptyMap(), boardError = null)
        else -> copy(boardError = null)
    }

    private fun groupKey(index: Int, ssid: String) = "#$index $ssid"

    /** Uzun dinlemede bellek dolmasın: en fazla [LIMIT] kayıt tutulur (en eskisi düşer). */
    private fun <V> bounded(map: Map<String, V>, key: String, value: V): Map<String, V> {
        val next = LinkedHashMap(map)
        next[key] = value
        if (next.size > LIMIT) next.remove(next.keys.first())
        return next
    }

    companion object {
        const val LIMIT = 300
    }
}

data class SeenNetwork(val bssid: String, val ssid: String, val channel: Int, val rssi: Int, val hidden: Boolean, val seen: Int)

data class SeenProbe(val ssid: String, val count: Int, val clients: Set<String>, val rssi: Int)
