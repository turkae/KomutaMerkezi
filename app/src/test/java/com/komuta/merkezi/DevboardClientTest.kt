package com.komuta.merkezi

import com.komuta.merkezi.data.devboard.DevboardClient
import com.komuta.merkezi.flipper.FlipperRpc
import com.komuta.merkezi.ui.screens.swipeKey
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DevboardClientTest {
    private val fake = FakeDevboard()
    private val client = DevboardClient(RuntimeEnvironment.getApplication(), fake.httpPort, fake.uartPort)
        .apply { host = "127.0.0.1" }

    @After
    fun tearDown() = fake.close()

    @Test
    fun bilgiVeAglarOkunur() = runBlocking {
        val info = client.info()
        assertEquals("0.4.1", info.version)
        assertEquals("192.168.2.1", info.ip)
        assertEquals("DE:AD:BE:EF:00:01", info.mac)
        assertEquals(listOf("Yakin", "Uzak"), client.networks().map { it.ssid })
    }

    @Test
    fun ledHizVeAyarlarYazilir() = runBlocking {
        client.led(255, 0, 0)
        assertEquals("/api/v1/gpio/led", fake.posts.last().first)
        client.setBaudRate(115200)
        assertEquals(115200, client.baudRate())
        val settings = client.settings()
        client.saveSettings(settings.copy(wifiMode = "STA", staSsid = "Ev", staPass = "parola123"))
        assertEquals("STA", fake.credentials.getString("wifi_mode"))
        assertEquals("iamwitcher", fake.credentials.getString("ap_pass"))
    }

    @Test
    fun gecersizAyarKartaGonderilmez() = runBlocking {
        val settings = client.settings()
        assertNotNull(settings.copy(apPass = "kisa").problem())
        assertNotNull(settings.copy(staSsid = "a".repeat(200)).problem())
        assertNull(settings.problem())
        val error = runCatching { client.saveSettings(settings.copy(apPass = "kisa")) }.exceptionOrNull()
        assertNotNull(error)
        assertEquals(0, fake.posts.size)
    }

    @Test
    fun internetAdresineBaglanmaz() = runBlocking {
        client.host = "8.8.8.8"
        val error = runCatching { client.info() }.exceptionOrNull()
        assertEquals("Yalnız yerel ağdaki kart adresi kullanılabilir", error?.message)
    }

    @Test
    fun seriPorttanYazilanGeriGelir() = runBlocking {
        val session = client.openUart()
        val received = StringBuilder()
        val reader = thread { session.readLoop { synchronized(received) { received.append(it) } } }
        session.sendLine("merhaba")
        val deadline = System.currentTimeMillis() + 3000
        while (synchronized(received) { !received.contains("merhaba") } && System.currentTimeMillis() < deadline) Thread.sleep(20)
        session.close()
        reader.join(3000)
        assertEquals("merhaba\r\n", received.toString())
    }

    @Test
    fun kaydirmaYonTusunaDonusur() {
        assertEquals(FlipperRpc.InputKey.RIGHT, swipeKey(100f, 10f, 40f))
        assertEquals(FlipperRpc.InputKey.LEFT, swipeKey(-100f, 10f, 40f))
        assertEquals(FlipperRpc.InputKey.DOWN, swipeKey(5f, 90f, 40f))
        assertEquals(FlipperRpc.InputKey.UP, swipeKey(5f, -90f, 40f))
        assertNull(swipeKey(10f, 10f, 40f))
    }
}
