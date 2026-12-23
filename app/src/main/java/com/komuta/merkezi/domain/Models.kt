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
    FlipperWifiFiles("FLIPPER WiFi KAYITLARI"),
    Bluetooth("BLUETOOTH"),
    BluetoothScan("BT TARA"),
    BluetoothBonded("KAYITLI CİHAZLAR"),
    Remote("KAYITLI KUMANDALAR"),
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
    NfcWrite("NDEF YAZ"),
    NfcHistory("OKUMA GEÇMİŞİ"),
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
    ClockSet("FLIPPER SAATİ"),
    NotifyFilters("BİLDİRİM FİLTRELERİ"),
    WifiForget("WiFi UNUT"),
    ResetApp("SIFIRLA"),
    NetGuard("SALDIRI TESPİTİ"),
    FlipperHub("FLIPPER"),
    FlipperManager("FLIPPER BAĞLANTI"),
    FlipperDevice("FLIPPER CİHAZ"),
    FlipperNfc("NFC"),
    FlipperRfid("125 kHz RFID"),
    FlipperRadio("SUB-GHz"),
    FlipperIr("KIZILÖTESİ (FLIPPER)"),
    FlipperIButtonMenu("iBUTTON"),
    FlipperUsb("USB"),
    FlipperWifi("WiFi KARTI"),
    FlipperRfidFiles("125 kHz KARTLARI"),
    FlipperBadUsb("BADUSB BETİKLERİ"),
    FlipperLive("FLIPPER CANLI EKRAN"),
    FlipperFiles("FLIPPER DOSYALARI"),
    FlipperApps("FLIPPER UYGULAMALARI"),
    FlipperSubGhz("RADYO (FLIPPER)"),
    FlipperIButton("İBUTTON (FLIPPER)"),
    FlipperGpio("PİNLER (FLIPPER)"),
    Devboard("WiFi GELİŞTİRME KARTI"),
    Marauder("MARAUDER"),
    FlipperAttackTools("SALDIRI ARAÇLARI"),
    Terminal("TERMİNAL"),
    Inspect("CİHAZ İNCELEME"),
    Logs("SİSTEM GÜNLÜĞÜ"),
    Hex("HEX DUMP"),
    Security("GÜVENLİK"),
    Apps("UYGULAMALAR"),
    Errors("HATA RAPORU"),
    Notepad("NOT DEFTERİ"),
    Calculator("HESAP MAKİNESİ"),
}

/** Standby: tüm ekranlar kapalı. Booting: güç tuşuna basıldı, orta ekranda açılış. */
enum class Phase { Locked, Unlocking, Standby, Booting, Permissions, Running, ShuttingDown, Locking }
