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

    /** Resmi GPIO uygulaması gibi: GERİ yalnız "Çıkılsın mı?" onayını gösterir, uygulamayı kapatmaz;
     * SOL = Çık onaylanmadan RPC ile yeniden başlatma hep "başka uygulama açık" (17) hatası verirdi. */
    @Test
    fun cikisOnayiGerektirenUygulamaSolTusuyleKapatilir() = runBlocking {
        connectReady()
        FakeFlipper.appOpen = "GPIO"
        FakeFlipper.rpcApp = false
        FakeFlipper.needsExitConfirm = true
        client.startApp("Infrared")
        assertEquals("Infrared", FakeFlipper.appOpen)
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

    @Test
    fun dosyaYazilir() = runBlocking {
        connectReady()
        val data = ByteArray(1500) { (it % 251).toByte() }
        client.writeFile("/ext/infrared/x.ir", data)
        assertArrayEquals(data, FakeFlipper.written["/ext/infrared/x.ir"])
        assertEquals(0, FakeFlipper.violations)
    }

    @Test
    fun buyukDosyaParcalanarakYazilirVeTekYanitBeklenir() = runBlocking {
        connectReady()
        val data = ByteArray(20_000) { (it % 241).toByte() }
        client.writeFile("/ext/infrared/buyuk.ir", data)
        assertArrayEquals(data, FakeFlipper.written["/ext/infrared/buyuk.ir"])
        assertEquals(1, FakeFlipper.writeFrames)
        assertEquals(0, FakeFlipper.violations)
        // Kanal temizlendi: sonraki istek normal yanıt alır
        client.writeFile("/ext/infrared/kucuk.ir", byteArrayOf(1, 2, 3))
        assertArrayEquals(byteArrayOf(1, 2, 3), FakeFlipper.written["/ext/infrared/kucuk.ir"])
    }

    @Test
    fun flipperSaatiOkunur() = runBlocking {
        connectReady()
        val c = client.readClock()
        assertEquals(2026, c.get(java.util.Calendar.YEAR))
        assertEquals(java.util.Calendar.DECEMBER, c.get(java.util.Calendar.MONTH))
        assertEquals(13, c.get(java.util.Calendar.HOUR_OF_DAY))
        assertEquals(5, c.get(java.util.Calendar.MINUTE))
    }

    @Test
    fun subGhzTekSinyalGonderir() = runBlocking {
        connectReady()
        client.openSubGhzRemote("/ext/subghz/a.sub")
        client.sendSubGhz()
        client.openSubGhzRemote("/ext/subghz/b.sub") // ilk dosya otomatik kapatılıp ikincisi açılmalı
        client.sendSubGhz()
        assertEquals(listOf("/ext/subghz/a.sub", "/ext/subghz/b.sub"), FakeFlipper.subghzSent.toList())
    }

    @Test
    fun iButtonYuklenirTaklitEderVeDurdurulur() = runBlocking {
        connectReady()
        client.openIButtonEmulate("/ext/ibutton/anahtar.ibtn")
        assertEquals("/ext/ibutton/anahtar.ibtn", FakeFlipper.loadedFile)
        assertEquals("iButton", FakeFlipper.appOpen)
        client.exitApp()
        assertEquals(null, FakeFlipper.appOpen)
    }

    @Test
    fun nfcVeRfidTaklidiDogruUygulamayaDosyaYukler() = runBlocking {
        connectReady()
        client.openNfcEmulate("/ext/nfc/kart.nfc")
        assertEquals("NFC", FakeFlipper.appOpen)
        assertEquals("/ext/nfc/kart.nfc", FakeFlipper.loadedFile)
        // İkinci taklit öncekini kapatıp yenisini açar
        client.openRfidEmulate("/ext/lfrfid/etiket.rfid")
        assertEquals("125 kHz RFID", FakeFlipper.appOpen)
        assertEquals("/ext/lfrfid/etiket.rfid", FakeFlipper.loadedFile)
        client.exitApp()
        assertEquals(null, FakeFlipper.appOpen)
    }

    @Test
    fun dosyaSilinirOlmayanDosyaHataVerir() = runBlocking {
        connectReady()
        client.delete("/ext/nfc/eski.nfc")
        assertEquals(listOf("/ext/nfc/eski.nfc"), FakeFlipper.deleted.toList())
        val e = try { client.delete("/ext/nfc/eski.nfc"); null } catch (e: FlipperRpcException) { e }
        assertEquals(7, e?.status)
    }

    @Test
    fun gpioCikisPiniYazarGirisPiniOkur() = runBlocking {
        connectReady()
        val pin = FlipperRpc.GpioPin.PA7
        client.gpioSetPinMode(pin, output = true)
        assertEquals(true, client.gpioGetPinMode(pin))
        client.gpioWritePin(pin, true)
        assertEquals(true, FakeFlipper.pinValue[pin])

        client.gpioSetPinMode(pin, output = false)
        assertEquals(false, client.gpioGetPinMode(pin))
        FakeFlipper.pinValue[pin] = true // dış dünya pini yüksek sürüyor
        assertEquals(true, client.gpioReadPin(pin))
    }

    @Test
    fun gpioYanlisModdaYazmaHataVerir() = runBlocking {
        connectReady()
        val pin = FlipperRpc.GpioPin.PC0
        client.gpioSetPinMode(pin, output = false)
        val e = try { client.gpioWritePin(pin, true); null } catch (e: FlipperRpcException) { e }
        assertEquals(58, e?.status)
    }

    @Test
    fun gpioTumModlarTekYazmadaOkunur() = runBlocking {
        connectReady()
        FakeFlipper.pinMode[FlipperRpc.GpioPin.PA7] = true
        FakeFlipper.pinMode[FlipperRpc.GpioPin.PC0] = false
        val modes = client.gpioGetAllModes()
        assertEquals(FlipperRpc.GPIO_PINS.size, modes.size)
        assertEquals(true, modes[0]) // GPIO_PINS[0] = PA7
        assertEquals(false, modes.last()) // GPIO_PINS.last() = PC0
    }

    @Test
    fun gpioBaslikPinNumaralariUrunYazilimiylaAyni() {
        assertEquals(
            listOf("PA7" to 2, "PA6" to 3, "PA4" to 4, "PB3" to 5, "PB2" to 6, "PC3" to 7, "PC1" to 15, "PC0" to 16),
            FlipperRpc.GPIO_PINS.map { it.second to it.first },
        )
    }

    @Test
    fun gpio5vOtgAcilirKapanir() = runBlocking {
        connectReady()
        assertEquals(false, client.gpioGetOtgMode())
        client.gpioSetOtgMode(true)
        assertEquals(true, client.gpioGetOtgMode())
        assertEquals(true, FakeFlipper.otgMode)
        client.gpioSetOtgMode(false)
        assertEquals(false, FakeFlipper.otgMode)
    }
}
