package com.komuta.merkezi.data.hardware

import com.komuta.merkezi.flipper.FlipperClient
import com.komuta.merkezi.flipper.FlipperRpcException

/**
 * Telefonda IR vericisi yoksa hazır TV kodlarını Flipper Zero ile gönderir: kodları SD karta
 * uygulamaya ait tek bir .ir dosyasına yazar, Infrared uygulamasında açar ve düğmeye basar.
 */
class FlipperIrSender(private val client: FlipperClient) {
    private var loaded: String? = null

    suspend fun send(buttons: List<IrPreset>, index: Int) {
        val content = irFile(buttons)
        val reused = loaded == content
        if (!reused) open(content)
        try {
            client.pressInfraredButton("K$index")
        } catch (e: FlipperRpcException) {
            // Uygulama Flipper'dan elle kapatılmış olabilir: bir kez yeniden açıp dene
            loaded = null
            if (!reused) throw e
            open(content)
            client.pressInfraredButton("K$index")
        }
    }

    private suspend fun open(content: String) {
        loaded = null
        client.writeFile(PATH, content.toByteArray())
        client.openInfraredRemote(PATH)
        loaded = content
    }

    fun close() {
        if (loaded != null) {
            loaded = null
            client.exitAppAsync()
        }
    }

    companion object {
        const val PATH = "/ext/infrared/KomutaMerkezi_TV.ir"

        private fun bytes(value: Int) = "%02X 00 00 00".format(value and 0xFF)

        /** Düğme adları K0, K1… (sırayla); Samsung ve Sony kendi protokolleriyle yazılır. */
        fun irFile(buttons: List<IrPreset>): String = buildString {
            append("Filetype: IR signals file\nVersion: 1\n")
            buttons.forEachIndexed { i, b ->
                append("#\nname: K$i\ntype: parsed\nprotocol: ${b.protocol}\n")
                append("address: ${bytes(b.flipperAddress)}\ncommand: ${bytes(b.flipperCommand)}\n")
            }
        }
    }
}
