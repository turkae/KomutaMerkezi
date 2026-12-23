package com.komuta.merkezi.data.ir

/** Evrensel kütüphanedeki düğme adlarıyla eşlenen komutlar (Flipper `assets` dosyalarındaki adlar). */
enum class IrFunction(val label: String, val libraryName: String) {
    Power("Aç/Kapat", "Power"),
    VolumeUp("Ses +", "Vol_up"),
    VolumeDown("Ses -", "Vol_dn"),
    Mute("Sessiz", "Mute"),
    ChannelNext("Kanal +", "Ch_next"),
    ChannelPrev("Kanal -", "Ch_prev"),
}

private val tvFunctions = IrFunction.entries.toList()

/**
 * AION "CİHAZ TÜRÜ" listesi. Videoda 24 türün yalnız ilk 6'sı göründü; kalanlar tahmin edilmez.
 * [libraryFiles] boşsa Flipper'ın evrensel kütüphanesinde bu tür yoktur (kendi kumandanızı öğretmek gerekir).
 */
enum class IrDeviceType(val label: String, val libraryFiles: List<String>, val functions: List<IrFunction>) {
    Tv("TV", listOf("tv.ir"), tvFunctions),
    AirConditioner("Klima", emptyList(), emptyList()),
    SmartTv("Akıllı TV", listOf("tv.ir"), tvFunctions),
    Projector(
        "Projeksiyon cihazı", listOf("projector.ir", "projectors.ir"),
        listOf(IrFunction.Power, IrFunction.VolumeUp, IrFunction.VolumeDown, IrFunction.Mute),
    ),
    Satellite("Uydu alıcısı", emptyList(), emptyList()),
    AndroidTvBox("Android TV kutusu", emptyList(), emptyList()),
    ;

    /** Favori ve "çalışan sinyal" kaydı anahtarı. */
    fun key(f: IrFunction) = "$name/${f.name}"

    companion object {
        const val VIDEO_TOTAL = 24

        fun parseKey(key: String): Pair<IrDeviceType, IrFunction>? {
            val (t, f) = key.split('/').takeIf { it.size == 2 } ?: return null
            val type = entries.firstOrNull { it.name == t } ?: return null
            val fn = IrFunction.entries.firstOrNull { it.name == f } ?: return null
            return type to fn
        }
    }
}
