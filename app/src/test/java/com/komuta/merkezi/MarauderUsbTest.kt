package com.komuta.merkezi

import android.content.pm.PackageManager
import com.komuta.merkezi.data.marauder.MarauderLinkListener
import com.komuta.merkezi.data.marauder.UsbMarauderOpener
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Gerçek USB katmanının yalnız "cihaz takılı değil" yolu; aktarım gerçek donanım ister. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MarauderUsbTest {
    @Test
    fun cihazYokkenIzinIstenmezAnlasilirHataVerilir() {
        val app = RuntimeEnvironment.getApplication()
        // OTG donanımı olan bir telefon simüle edilir; aksi hâlde ayrı (ve burada test edilmeyen) donanım hatası gelir
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_USB_HOST, true)
        val opener = UsbMarauderOpener(app)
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

    /** OTG donanımı olmayan telefonda "kabloyu tak" yerine dürüst, donanım kısıtını açıklayan hata verilir. */
    @Test
    fun otgDesteklemeyenTelefondaAnlasilirDonanimHatasiVerilir() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_USB_HOST, false)
        val opener = UsbMarauderOpener(app)
        val listener = object : MarauderLinkListener {
            override fun onBytes(bytes: ByteArray, length: Int) {}
            override fun onClosed(reason: String) {}
        }
        val error = runCatching { runBlocking { opener.open(listener) } }.exceptionOrNull()
        assertTrue("$error", error?.message.orEmpty().contains("OTG"))
    }
}
