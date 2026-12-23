package com.komuta.merkezi.domain

/** Cyberdeck'e gelen tüm girişler: yön tuşları, mekanik klavye, ekrana dokunma. */
sealed interface DeckKey {
    data object Up : DeckKey
    data object Down : DeckKey
    data object Left : DeckKey
    data object Right : DeckKey
    data object Ok : DeckKey
    data object Back : DeckKey
    data object Home : DeckKey
    data object Esc : DeckKey
    data object Enter : DeckKey
    data object Backspace : DeckKey
    data class Text(val value: String) : DeckKey
    /** F1..F12 */
    data class Fn(val n: Int) : DeckKey
    /** Tab, Del, Home, End, PgUp, PgDn, AltTab, AltF4 */
    data class Special(val name: String) : DeckKey
    /** Ctrl+harf */
    data class Chord(val letter: String) : DeckKey
}

enum class DeckScreen(val title: String) {
    Home("ANA MENÜ"),
    Clock("SAAT"),
    ClockFace("SAAT / SİSTEM"),
    WifiMenu("WiFi"),
    WifiScan("WiFi TARAMA"),
    WifiChannels("KANAL ANALİZİ"),
    WifiAttacks("SALDIRI ARAÇLARI"),
    WifiDeauth("BAĞ. KESME"),
    WifiTwin("SAHTE İKİZ"),
    AttackDemo("DEMO"),
    FlipperWifiFiles("FLIPPER WiFi KAYITLARI"),
    Bluetooth("BLUETOOTH"),
    BluetoothScan("BT TARA"),
    BluetoothBonded("KAYITLI CİHAZLAR"),
    Remote("KUMANDA (FLIPPER)"),
    Infrared("KIZILÖTESİ"),
    InfraredCommands("HAZIR KOMUTLAR"),
    InfraredFavorites("IR FAVORİLER"),
    InfraredSweep("TOPLU TV KAPAT"),
    IrTypes("CİHAZ TÜRÜ"),
    IrCommands("IR KOMUTLAR"),
    IrCommand("IR GÖNDER"),
    IrAc("KLİMA"),
    IrLearn("ÖĞREN"),
    IrSaved("KAYITLI"),
    IrSavedFile("KUMANDA DOSYASI"),
    Rfid("RFID"),
    RfidRead("RFID / NFC"),
    Rfid125("125 kHz"),
    FlipperNfcFiles("FLIPPER NFC / RFID"),
    Games("OYUNLAR"),
    GameSnake("YILAN"),
    GamePong("PING PONG"),
    GameFlappy("FLAPPY"),
    GameCrossy("KARŞIYA GEÇ"),
    GameSpace("UZAY ARACI"),
    Torch("FENER"),
    SystemMenu("SİSTEM"),
    Settings("AYARLAR"),
    ClockSet("SAATİ AYARLA"),
    NotifyFilters("BİLDİRİM FİLTRELERİ"),
    WifiForget("WiFi UNUT"),
    ResetApp("SIFIRLA"),
    NetGuard("AĞ GÜVENLİĞİ"),
    FlipperManager("FLIPPER ZERO"),
    FlipperControl("FLIPPER KONTROL MERKEZİ"),
    FlipperLive("FLIPPER CANLI EKRAN"),
    FlipperFiles("FLIPPER DOSYALARI"),
    FlipperApps("FLIPPER UYGULAMALARI"),
    FlipperSubGhz("RADYO (FLIPPER)"),
    FlipperIButton("İBUTTON (FLIPPER)"),
    FlipperGpio("PİNLER (FLIPPER)"),
    Devboard("WiFi GELİŞTİRME KARTI"),
    Marauder("MARAUDER"),
    Terminal("TERMİNAL"),
    Inspect("CİHAZ İNCELEME"),
    Logs("SİSTEM GÜNLÜĞÜ"),
    Hex("HEX DUMP"),
    Security("GÜVENLİK"),
    Apps("UYGULAMALAR"),
    Errors("HATA RAPORU"),
    Notepad("NOT DEFTERİ"),
    Calculator("HESAP MAKİNESİ"),
    Planned("HENÜZ UYGULANMADI"),
}

/** Standby: tüm ekranlar kapalı. Booting: güç tuşuna basıldı, orta ekranda açılış. */
enum class Phase { Locked, Unlocking, Standby, Booting, Permissions, Running, ShuttingDown, Locking }
