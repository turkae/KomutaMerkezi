package com.komuta.merkezi.ui.inspect3d

/** Doku kırpımları: referans görsellerin 1125x2000 koordinat uzayındaki dikdörtgenleri. */
data class TexRect(val asset: String, val l: Float, val t: Float, val r: Float, val b: Float)

object TexRects {
    const val ART_LOCKED = "art_locked"
    const val ART_DECK = "art_deck"
    /** Kulp ve mandalları temizlenmiş ön yüz (art_locked kopyası). */
    const val ART_FRONT = "art_front"

    fun of(t: Tex): TexRect? = when (t) {
        Tex.NONE -> null
        Tex.CARBON -> TexRect(ART_LOCKED, 165f, 1106f, 295f, 1185f)
        Tex.LID_TOP -> TexRect(ART_LOCKED, 52f, 190f, 1076f, 856f)
        Tex.LID_FRONT -> TexRect(ART_LOCKED, 60f, 836f, 1075f, 959f)
        Tex.BASE_FRONT -> TexRect(ART_FRONT, 60f, 959f, 1075f, 1300f)
        Tex.LID_INNER_SCREENS -> TexRect(ART_DECK, 20f, 176f, 1107f, 671f)
        Tex.KEYDECK -> TexRect(ART_DECK, 39f, 671f, 1087f, 1048f)
    }
}
