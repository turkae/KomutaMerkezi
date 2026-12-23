package com.komuta.merkezi.data.marauder

/**
 * Algılama sonuçlarının ne anlama geldiği, firmware'in gerçek ölçütlerine göre (v1.7.1
 * `WiFiScan.cpp`: `pineScanSnifferCallback`, `multiSSIDSnifferCallback`, `deauthSnifferCallback`).
 * Satırlar küçük ekrana sığacak kadar kısa tutulur.
 */
object MarauderExplain {
    /** `WiFiScan::suspicious_vendors` (üretici adı ve firmware'in hangi durumda şüpheli saydığı). */
    private val vendors = mapOf(
        "00:C0:CA" to "Alfa (açık ağda)",
        "00:13:37" to "Orient Power (Pineapple MK7)",
        "1C:BF:CE" to "Shenzhen Century (açık ağda)",
        "0C:EF:AF" to "IEEE kayıt bloğu (açık ağda)",
        "02:C0:CA" to "Hak5 (parolalı ağda)",
        "02:13:37" to "Hak5 (parolalı ağda)",
        "00:0A:00" to "MediaTek",
        "00:0C:43" to "MediaTek",
        "00:0C:E7" to "MediaTek",
        "00:17:A5" to "MediaTek",
        "9C:EF:D5" to "Panda Wireless",
        "9C:E5:D5" to "Panda Wireless",
        "DE:AD:BE" to "Atanmamış / uydurma adres",
    )

    fun vendor(mac: String): String? = vendors[mac.take(8).uppercase()]

    fun pineapple(detection: String, mac: String): List<String> = when (detection) {
        "SUSP_OUI" -> listOf(
            "Neden: MAC üreticisi şüpheli listede",
            vendor(mac) ?: "üretici kodu ${mac.take(8)}",
            "Sıradan cihazlar da bu çipi kullanabilir",
        )
        "TAG+SUSP_CAP" -> listOf(
            "Neden: beacon olağandışı sade",
            "(yalnız ad+kanal; bazı saldırı araçları)",
        )
        else -> listOf("Neden: firmware belirtmedi ($detection)")
    }

    val multiSsid = listOf(
        "Aynı MAC 3+ farklı ad yayınlıyor",
        "Karma/Pineapple benzeri cihazlarda görülür",
        "Modemler genelde her ada ayrı MAC verir",
    )

    val deauth = listOf(
        "Kopma ve deauth ayrımı yapılamaz (firmware)",
        "Tek tük çerçeve normaldir; yoğunluk şüpheli",
    )

    val pmkid = listOf(
        "Biri bu kanalda bir ağa bağlanıyor demektir",
        "Çerçeve şifreyi çözmez, yalnız sayılır",
        "Anahtar verisi bu ekranda işlenmez/gösterilmez",
    )
}
