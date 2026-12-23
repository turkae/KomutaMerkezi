package com.komuta.merkezi

import com.komuta.merkezi.data.settings.SettingsStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Kontrol Merkezi favorileri/son kullanılanları: SharedPreferences üzerinden kalıcılık. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SettingsStoreControlTest {
    private fun store() = SettingsStore(RuntimeEnvironment.getApplication())

    @Test
    fun favoriEklenirKaldirilirVeKalici() {
        val s1 = store()
        assertTrue(s1.controlFavorites.value.isEmpty())
        s1.toggleControlFavorite("NFC Oku")
        assertEquals(setOf("NFC Oku"), s1.controlFavorites.value)

        val s2 = store()
        assertEquals(setOf("NFC Oku"), s2.controlFavorites.value)

        s2.toggleControlFavorite("NFC Oku")
        assertTrue(s2.controlFavorites.value.isEmpty())
        assertTrue(store().controlFavorites.value.isEmpty())
    }

    @Test
    fun sonKullanilanEnBasaGelirVeTekrarEtmez() {
        val s = store()
        s.recordControlRecent("NFC Oku")
        s.recordControlRecent("Radyo Tara")
        s.recordControlRecent("NFC Oku")
        assertEquals(listOf("NFC Oku", "Radyo Tara"), s.controlRecents.value)
    }

    @Test
    fun sonKullanilanListesiSinirli() {
        val s = store()
        listOf("A", "B", "C", "D", "E", "F").forEach { s.recordControlRecent(it) }
        assertEquals(listOf("F", "E", "D", "C"), s.controlRecents.value)
        assertEquals(listOf("F", "E", "D", "C"), store().controlRecents.value)
    }
}
