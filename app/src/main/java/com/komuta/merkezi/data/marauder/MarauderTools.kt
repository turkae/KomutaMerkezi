package com.komuta.merkezi.data.marauder

/**
 * ESP32 Marauder seri komutları. Kaynak: justcallmekoko/ESP32Marauder v1.22.0 (commit 5534e23) ve
 * v1.7.1 etiketi, CommandLine.cpp / CommandLine.h. Yalnız dinleme, algılama, listeleme ve kendi ağında tanılama
 * komutları vardır; yayın yapan saldırı komutları (attack, evilportal, karma, ...) gönderilmez.
 */
enum class MarauderGroup(val title: String) {
    DISCOVERY("KEŞİF"),
    LISTEN("DİNLEME"),
    DETECT("ALGILAMA"),
    ANALYSIS("ANALİZ"),
    NETWORK("AĞ TANILAMA"),
    LISTS("LİSTELER"),
    BOARD("KART"),
}

enum class MarauderTool(
    /** Karta gönderilen satır. Parametreli araçlarda komutun başı. */
    val command: String,
    val title: String,
    val about: String,
    val group: MarauderGroup,
    /** Sürekli çalışır; "stopscan" ile durur. */
    val stream: Boolean = false,
    /** Kartın önce boşta olması gerekir (Marauder meşgulken bu komutu yok sayar). */
    val needsIdle: Boolean = stream,
) {
    SCAN_ALL("scanall", "Ağ ve cihaz tara", "Erişim noktaları ve onlara bağlı cihazlar", MarauderGroup.DISCOVERY, true),
    BEACONS("sniffbeacon", "Ağ yayınlarını dinle", "Beacon: ağ adı, kanal, sinyal", MarauderGroup.DISCOVERY, true),
    PROBES("sniffprobe", "Aranan ağları dinle", "Cihazların hangi ağ adlarını aradığı", MarauderGroup.LISTEN, true),
    SAE("sniffsae", "WPA3 el sıkışmasını izle", "SAE commit çerçeveleri (yalnız dinleme)", MarauderGroup.LISTEN, true),
    PMKID("sniffpmkid", "WPA2 el sıkışmasını izle (PMKID)", "EAPOL çerçeve sayacı (yalnız dinleme, deauth göndermez)", MarauderGroup.LISTEN, true),
    RAW("sniffraw", "Paket analizi", "Yönetim, veri, beacon, probe, deauth sayaçları", MarauderGroup.ANALYSIS, true),
    DEAUTH("sniffdeauth", "Bağlantı kesme saldırısı algıla", "Deauth / ayrılma çerçevelerini izler", MarauderGroup.DETECT, true),
    PINESCAN("sniffpinescan", "Pineapple cihazı algıla", "Sahte erişim noktası cihazı belirtileri", MarauderGroup.DETECT, true),
    MULTISSID("sniffmultissid", "Sahte ikiz belirtisi algıla", "Tek cihazdan çok sayıda ağ adı", MarauderGroup.DETECT, true),
    PWN("sniffpwn", "Pwnagotchi algıla", "Yakındaki pwnagotchi cihazları", MarauderGroup.DETECT, true),
    PING_SCAN("pingscan", "Ağdaki cihazları bul (ping)", "Önce kendi ağınıza bağlanın", MarauderGroup.NETWORK, true),
    ARP_SCAN("arpscan", "Ağdaki cihazları bul (ARP)", "Önce kendi ağınıza bağlanın", MarauderGroup.NETWORK, true),
    LEAVE("stopscan -f", "Ağdan ayrıl", "Kartın WiFi bağlantısını keser", MarauderGroup.NETWORK),
    LIST_AP("list -a", "Ağ listesi", "Numaralı liste (bağlanmak için gerekli)", MarauderGroup.LISTS),
    LIST_CLIENTS("list -c", "Cihaz listesi", "Ağlara göre bağlı cihazlar", MarauderGroup.LISTS),
    LIST_PROBES("list -p", "Aranan ağ listesi", "Dinlemede toplanan ağ adları", MarauderGroup.LISTS),
    LIST_PINE("list -x", "Pineapple listesi", "Algılanan şüpheli cihazlar", MarauderGroup.LISTS),
    LIST_MULTI("list -m", "Sahte ikiz listesi", "Çok ağ adlı cihazlar", MarauderGroup.LISTS),
    LIST_IP("list -i", "IP listesi", "Ağda bulunan adresler", MarauderGroup.LISTS),
    CLEAR_AP("clearlist -a", "Ağ listesini temizle", "Karttaki listeyi siler", MarauderGroup.LISTS),
    CLEAR_STATIONS("clearlist -c", "Cihaz listesini temizle", "Karttaki listeyi siler", MarauderGroup.LISTS),
    CHANNEL("channel", "Kanalı göster", "Kartın dinlediği WiFi kanalı", MarauderGroup.ANALYSIS),
    CSI_STATUS("csimotion status", "Hareket algılama durumu", "Sinyal değişiminden hareket skoru", MarauderGroup.ANALYSIS),
    CSI_RECALIBRATE("csimotion recalibrate", "Hareketi yeniden ayarla", "30 saniye hareketsiz bekleyin", MarauderGroup.ANALYSIS),
    INFO("info", "Kart bilgisi", "Sürüm, donanım, MAC adresleri", MarauderGroup.BOARD),
    REBOOT("reboot", "Kartı yeniden başlat", "Devboard yeniden açılır", MarauderGroup.BOARD),

    // Parametreli araçlar (ekrandan bir ağ / adres seçilerek gönderilir)
    JOIN("join", "Ağa bağlan", "Kendi ağınıza parola ile", MarauderGroup.NETWORK, needsIdle = true),
    PORT_SCAN("portscan", "Açık portları tara", "Seçilen kendi cihazınızda", MarauderGroup.NETWORK, stream = true),
    CSI_START("csimotion start", "Hareket algılamayı başlat", "Seçilen ağın sinyaliyle", MarauderGroup.ANALYSIS, stream = true),
    SET_CHANNEL("channel", "Kanalı ayarla", "1-14 arası", MarauderGroup.ANALYSIS, needsIdle = true),
    ;

    /** Bu sürümdeki firmware'de komut var mı. v1.7.x kaynağında aşağıdakiler yoktur (sessizce yok sayılır). */
    fun availableOn(version: String?): Boolean = version?.startsWith("v1.7.") != true || this !in missingOnV17

    companion object {
        private val missingOnV17 by lazy {
            setOf(SAE, ARP_SCAN, LIST_PROBES, LIST_PINE, LIST_MULTI, CSI_STATUS, CSI_RECALIBRATE, CSI_START)
        }

        /** Parametresiz, listede düğme olarak gösterilen araçlar. */
        val buttons: List<MarauderTool> = entries.filter { it != JOIN && it != PORT_SCAN && it != CSI_START && it != SET_CHANNEL }
    }
}

/** Gönderilecek tek komut satırı. [secretShown] kayıtta görünecek (parolasız) hâlidir. */
data class MarauderRequest(val tool: MarauderTool, val line: String, val secretShown: String = line)

object MarauderRequests {
    fun simple(tool: MarauderTool) = MarauderRequest(tool, tool.command)

    fun setChannel(channel: Int): MarauderRequest {
        require(channel in 1..14) { "Kanal 1-14 arası olmalı" }
        return MarauderRequest(MarauderTool.SET_CHANNEL, "channel -s $channel")
    }

    /** `list -a` numarasıyla ağa bağlanır. Marauder parolayı kartta saklar. */
    fun join(apIndex: Int, password: String): MarauderRequest {
        require(apIndex >= 0) { "Geçersiz ağ numarası" }
        require(password.length in 8..63) { "Parola 8-63 karakter olmalı" }
        require(password.none { it == '\r' || it == '\n' }) { "Parola satır sonu içeremez" }
        // Marauder ayrıştırıcısı tırnak/kesme işaretini gruplayıcı sayar; ikisi birden gönderilemez
        val quoted = when {
            !password.contains('"') -> "\"$password\""
            !password.contains('\'') -> "'$password'"
            else -> throw IllegalArgumentException("Parolada hem \" hem ' var: karta bu yolla gönderilemiyor")
        }
        return MarauderRequest(MarauderTool.JOIN, "join -a $apIndex -p $quoted", "join -a $apIndex -p ••••••")
    }

    fun portScan(ipIndex: Int): MarauderRequest {
        require(ipIndex >= 0) { "Geçersiz adres numarası" }
        return MarauderRequest(MarauderTool.PORT_SCAN, "portscan -a -t $ipIndex")
    }

    fun csiStart(apIndex: Int): MarauderRequest {
        require(apIndex >= 0) { "Geçersiz ağ numarası" }
        return MarauderRequest(MarauderTool.CSI_START, "csimotion start $apIndex")
    }
}
