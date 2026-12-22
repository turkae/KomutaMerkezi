package com.komuta.merkezi

import com.komuta.merkezi.data.marauder.MarauderLinkListener
import com.komuta.merkezi.data.marauder.UsbMarauderOpener
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Gerçek USB katmanının yalnız "cihaz takılı değil" yolu; aktarım gerçek donanım ister. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MarauderUsbTest {
    @Test
    fun cihazYokkenIzinIstenmezAnlasilirHataVerilir() {
        val opener = UsbMarauderOpener(RuntimeEnvironment.getApplication())
        assertFalse(opener.devicePresent())
        var asked = false
        val listener = object : MarauderLinkListener {
            override fun onBytes(bytes: ByteArray, length: Int) {}
            override fun onPermissionPrompt() { asked = true }
            override fun onClosed(reason: String) {}
        }
        val error = runCatching { runBlocking { opener.open(listener) } }.exceptionOrNull()
        assertTrue("$error", error?.message.orEmpty().startsWith("USB seri cihaz bulunamadı"))
        assertFalse(asked)
    }
}
