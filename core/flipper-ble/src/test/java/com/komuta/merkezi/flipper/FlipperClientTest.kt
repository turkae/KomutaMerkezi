package com.komuta.merkezi.flipper

import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** [FlipperClient], resmi yazılım davranışını taklit eden sahte Flipper'a karşı (Android 12 ve 14 yolları). */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [FakeGattShadow::class], sdk = [31, 34])
class FlipperClientTest {
    private lateinit var scope: CoroutineScope
    private lateinit var client: FlipperClient

    @Before
    fun setUp() {
        FakeFlipper.reset()
        val context: Context = RuntimeEnvironment.getApplication()
        val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
        shadowOf(adapter).setEnabled(true)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        client = FlipperClient(context, scope)
    }

    @After
    fun tearDown() {
        client.disconnect()
        scope.cancel()
    }

    private suspend fun connectReady() {
        client.connect("80:E1:26:00:00:01", "Flipper Testo")
        withTimeout(15_000) { client.state.first { it.status == FlipperStatus.READY || it.status == FlipperStatus.ERROR } }
        assertEquals(client.events.value.joinToString("\n"), FlipperStatus.READY, client.state.value.status)
    }

    @Test
    fun baglanirVeBilgileriOkur() = runBlocking {
        connectReady()
        val info = withTimeout(10_000) { client.info.first { it != null } }!!
        assertArrayEquals(BluetoothGattDescriptor.ENABLE_INDICATION_VALUE, FakeFlipper.txCccd)
        assertEquals("1.3.4", info.firmwareVersion)
        assertEquals("Testo", info.hardwareName)
        assertEquals("1.20.0", info.radioStack)
        assertEquals(87, info.batteryPercent)
        assertEquals("şarjda", info.batteryState)
        assertEquals("27", info.batteryTemp)
        assertNotNull(info.sdTotal)
        assertTrue(client.byteCounts.value.second > 0)
        assertEquals(0, FakeFlipper.violations)
        assertEquals(1, FakeFlipper.connectCount)
    }

    @Test
    fun akisDenetimiAsilmaz() = runBlocking {
        FakeFlipper.mtu = 185
        connectReady()
        val start = System.currentTimeMillis()
        client.list("/ext/" + "a".repeat(3000))
        repeat(40) { client.pressKey(FlipperRpc.InputKey.DOWN) }
        client.list("/ext/" + "b".repeat(5000))
        assertEquals(0, FakeFlipper.violations)
        assertTrue("yavaş: ${client.events.value}", System.currentTimeMillis() - start < 12_000)
        assertTrue(client.events.value.none { it.contains("akış denetimi") })
    }

    @Test
    fun uzunDizinToplamSureyeTakilmaz() = runBlocking {
        connectReady()
        withTimeout(10_000) { client.info.first { it != null } }
        FakeFlipper.listFrames = 60
        FakeFlipper.listFrameDelayMs = 200 // toplam 12 sn > 10 sn
        assertEquals(60, client.list("/ext").size)
    }

    @Test
    fun ekranAkisiTekrarIstenebilir() = runBlocking {
        connectReady()
        client.startScreenStream()
        assertEquals(1024, withTimeout(3000) { client.screenFrames.first() }.data.size)
        client.startScreenStream() // ikinci istek "zaten açık" hatası vermemeli
        assertEquals(1024, withTimeout(3000) { client.screenFrames.first() }.data.size)
        client.stopScreenStream()
        assertTrue(!FakeFlipper.streaming)
    }

    @Test
    fun ikinciIrDosyasiDaYuklenir() = runBlocking {
        connectReady()
        client.openInfraredRemote("/ext/infrared/a.ir")
        client.pressInfraredButton("Power")
        client.openInfraredRemote("/ext/infrared/b.ir")
        client.pressInfraredButton("Mute")
        assertEquals(listOf("/ext/infrared/a.ir:Power", "/ext/infrared/b.ir:Mute"), FakeFlipper.buttons.toList())
    }

    @Test
    fun elleAcikUygulamaKapatilipYenisiAcilir() = runBlocking {
        connectReady()
        FakeFlipper.appOpen = "Infrared"
        FakeFlipper.rpcApp = false
        FakeFlipper.backsNeeded = 2
        client.startApp("GPIO")
        assertEquals("GPIO", FakeFlipper.appOpen)
    }

    @Test
    fun yanitGelmeyenBaglantiYenidenKurulur() = runBlocking {
        FakeFlipper.muteConnections = 1
        connectReady()
        assertEquals(2, FakeFlipper.connectCount)
    }

    @Test
    fun dogrulamaSirasindaKopmaTekYenidenBaglanti() = runBlocking {
        FakeFlipper.dropOnFirstRequest = true
        connectReady()
        delay(2500) // ikinci (yanlış) bir yeniden bağlanma tetiklenmemeli
        assertEquals(2, FakeFlipper.connectCount)
        assertEquals(FlipperStatus.READY, client.state.value.status)
    }
}
