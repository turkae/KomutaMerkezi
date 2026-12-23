package com.komuta.merkezi.data.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import com.komuta.merkezi.data.hardware.WifiNetwork
import java.net.Inet4Address

/**
 * Sahte ikiz ve araya girme (MITM) için pasif kontroller: telefonun tarama sonucu ve kendi bağlantı
 * ayarları okunur, hiçbir paket gönderilmez. Bulgular uyarıdır, kanıt değildir.
 */
object NetworkGuard {
    data class Finding(val warn: Boolean, val title: String, val detail: String = "")

    /** Bağlı WiFi ağının karşılaştırılan bilgileri (yalnız IPv4; IPv6 DNS'leri sık değişir). */
    data class Link(
        val ssid: String?,
        val gateway: String?,
        val dns: List<String>,
        val captivePortal: Boolean = false,
        val vpn: Boolean = false,
    ) {
        /** Referans olarak saklanan hâli. */
        fun encode() = "${gateway.orEmpty()}|${dns.sorted().joinToString(",")}"
    }

    /** Aynı ada sahip erişim noktalarında şüpheli farklar. */
    fun evilTwin(networks: List<WifiNetwork>): List<Finding> =
        networks.filter { it.ssid.isNotBlank() && !it.ssid.startsWith("<") }.groupBy { it.ssid }.mapNotNull { (ssid, list) ->
            if (list.size < 2) return@mapNotNull null
            val open = list.count { it.security == "AÇIK" }
            when {
                open in 1 until list.size -> Finding(true, "Sahte ikiz şüphesi: $ssid", "hem açık hem parolalı")
                // Aynı ağın erişim noktaları genelde aynı üreticidendir (MAC'in ilk 3 baytı)
                list.map { it.bssid.take(8).uppercase() }.distinct().size > 1 ->
                    Finding(false, "Farklı üretici: $ssid", "${list.size} erişim noktası")
                else -> null
            }
        }.sortedByDescending { it.warn }

    /** MAC'in "yerel yönetilen" biti: üretici atamalı değil, yazılımın seçtiği adres. */
    private fun locallyAdministered(bssid: String): Boolean =
        bssid.take(2).toIntOrNull(16)?.let { it and 0x02 != 0 } ?: false

    /**
     * Yayın (beacon) seli ve karma/Pineapple belirtileri. Ağ tabanlı (mesh) ve çok adlı kurumsal
     * erişim noktaları da benzer görünebilir; bu yüzden bulgu yalnız uyarıdır.
     */
    fun airspace(networks: List<WifiNetwork>): List<Finding> {
        val out = ArrayList<Finding>()
        val named = networks.filter { it.ssid.isNotBlank() && !it.ssid.startsWith("<") }
        val forged = named.filter { locallyAdministered(it.bssid) }.map { it.ssid }.distinct().size
        if (forged >= FLOOD_LIMIT) out += Finding(true, "Yayın seli şüphesi", "$forged ağ adı yazılım MAC'li")
        named.groupBy { it.bssid.uppercase() }.forEach { (bssid, list) ->
            val names = list.map { it.ssid }.distinct()
            if (names.size >= MULTI_SSID_LIMIT) out += Finding(true, "Tek vericiden ${names.size} ağ adı", bssid)
        }
        return out
    }

    private const val FLOOD_LIMIT = 12
    private const val MULTI_SSID_LIMIT = 3

    /** [baseline]: bu ağ için kullanıcının güvenli saydığı [Link.encode] değeri. */
    fun connection(link: Link?, baseline: String?): List<Finding> {
        if (link == null) return listOf(Finding(false, "WiFi bağlantısı yok"))
        val out = ArrayList<Finding>()
        if (link.captivePortal) out += Finding(true, "Giriş sayfası isteyen ağ", "parola girmeyin")
        if (baseline != null) {
            val parts = baseline.split('|')
            val gateway = parts.getOrElse(0) { "" }
            val dns = parts.getOrElse(1) { "" }.split(',').filter { it.isNotEmpty() }
            if (link.gateway.orEmpty() != gateway) out += Finding(true, "Ağ geçidi değişti", "$gateway → ${link.gateway}")
            if (link.dns.sorted() != dns) out += Finding(true, "DNS sunucusu değişti", link.dns.joinToString())
            if (out.none { it.warn }) out += Finding(false, "Referansla aynı", "geçit ve DNS")
        } else {
            out += Finding(false, "Referans kaydedilmemiş", "güvendiğiniz an kaydedin")
        }
        if (link.vpn) out += Finding(false, "VPN açık", "trafik tünelde")
        return out
    }

    @Suppress("DEPRECATION")
    fun read(context: Context): Link? {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return null
        val all = cm.allNetworks.mapNotNull { n -> cm.getNetworkCapabilities(n)?.let { n to it } }
        val vpn = all.any { it.second.hasTransport(NetworkCapabilities.TRANSPORT_VPN) }
        val (network, caps) = all.firstOrNull {
            it.second.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !it.second.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        } ?: return null
        val props = cm.getLinkProperties(network) ?: return null
        // Ağ adı konum izni ve açık konum ister; yoksa "<unknown ssid>" döner
        val ssid = (context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager)
            ?.connectionInfo?.ssid?.trim('"')?.takeIf { it.isNotBlank() && !it.startsWith("<") }
        return Link(
            ssid = ssid,
            gateway = props.routes.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }?.gateway?.hostAddress,
            dns = props.dnsServers.filterIsInstance<Inet4Address>().mapNotNull { it.hostAddress },
            captivePortal = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL),
            vpn = vpn,
        )
    }
}
