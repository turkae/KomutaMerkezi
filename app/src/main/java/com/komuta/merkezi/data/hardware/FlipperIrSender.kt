package com.komuta.merkezi.data.hardware

import com.komuta.merkezi.flipper.FlipperClient
import com.komuta.merkezi.flipper.FlipperRpcException

/**
 * Telefonda IR vericisi yoksa hazır TV kodlarını Flipper Zero ile gönderir: kodları SD karta
 * uygulamaya ait tek bir .ir dosyasına yazar, Infrared uygulamasında açar ve düğmeye basar.
 */
class FlipperIrSender(private val client: FlipperClient) {
    private var loaded: Pair<String, String?>? = null

    suspend fun send(buttons: List<IrPreset>, index: Int) = sendContent(PATH, irFile(buttons), "K$index")

    /** [content] dosyasını [path] yoluna yazar (değiştiyse), Infrared uygulamasında açar ve [button] düğmesine basar. */
    suspend fun sendContent(path: String, content: String, button: String) = press(path, content, button)

    /** Flipper SD kartında zaten duran bir dosyanın düğmesine basar (hiçbir şey yazılmaz). */
    suspend fun sendExisting(path: String, button: String) = press(path, null, button)

    private suspend fun press(path: String, content: String?, button: String) {
        val wanted = path to content
        val reused = loaded == wanted
        if (!reused) open(path, content)
        try {
            client.pressInfraredButton(button)
        } catch (e: FlipperRpcException) {
            // Uygulama Flipper'dan elle kapatılmış olabilir: bir kez yeniden açıp dene
            loaded = null
            if (!reused) throw e
            open(path, content)
            client.pressInfraredButton(button)
        }
    }

    private suspend fun open(path: String, content: String?) {
        loaded = null
        if (content != null) client.writeFile(path, content.toByteArray())
        client.openInfraredRemote(path)
        loaded = path to content
    }

    fun close() {
        if (loaded != null) {
            loaded = null
            client.exitAppAsync()
        }
    }

    companion object {
        const val PATH = "/ext/infrared/KomutaMerkezi_TV.ir"
        /** Evrensel tarama parçaları ve klima sinyali için geçici dosyalar. */
        const val SCAN_PATH = "/ext/infrared/KomutaMerkezi_Scan.ir"
        const val SIGNAL_PATH = "/ext/infrared/KomutaMerkezi_Sinyal.ir"

        /** `.ir` biçimi: 32 bit, düşük bayt önce. */
        private fun bytes(value: Int) = (0 until 4).joinToString(" ") { "%02X".format((value ushr (it * 8)) and 0xFF) }

        /** Düğme adları K0, K1… (sırayla); her biri kendi protokolüyle yazılır. */
        fun irFile(buttons: List<IrPreset>): String = buildString {
            append("Filetype: IR signals file\nVersion: 1\n")
            buttons.forEachIndexed { i, b ->
                append("#\nname: K$i\ntype: parsed\nprotocol: ${b.protocol}\n")
                append("address: ${bytes(b.address)}\ncommand: ${bytes(b.command)}\n")
            }
        }
    }
}
