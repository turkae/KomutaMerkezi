package com.komuta.merkezi.data.ir

import com.komuta.merkezi.flipper.FlipperClient
import com.komuta.merkezi.flipper.FlipperRpcException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/**
 * Flipper SD kartındaki evrensel IR kütüphanelerini okur. Büyük dosya Bluetooth'tan bir kez okunur,
 * boyutu değişmediği sürece telefondaki önbellekten kullanılır.
 */
class IrLibrary(private val client: () -> FlipperClient, private val cacheDir: File) {
    private val memory = HashMap<String, Pair<Long, List<IrSignal>>>()
    private val mutex = Mutex()

    suspend fun load(type: IrDeviceType): List<IrSignal> = mutex.withLock {
        require(type.libraryFiles.isNotEmpty()) { "${type.label} için evrensel kütüphane yok" }
        var missing: Exception? = null
        for (file in type.libraryFiles) {
            val path = "$ASSETS/$file"
            val size = try {
                client().fileSize(path) ?: continue
            } catch (e: FlipperRpcException) {
                if (e.status != 7) throw e // 7: dosya yok -> sıradaki adı dene
                missing = e
                continue
            }
            memory[file]?.takeIf { it.first == size }?.let { return@withLock it.second }
            val cache = File(cacheDir, "ir_$file")
            val text = if (cache.isFile && cache.length() == size) {
                cache.readText()
            } else {
                val bytes = client().readFile(path)
                runCatching { cache.writeBytes(bytes) }
                bytes.decodeToString()
            }
            val signals = IrFile.parse(text)
            memory[file] = size to signals
            return@withLock signals
        }
        throw IllegalStateException(
            "Flipper SD kartında ${type.libraryFiles.first()} bulunamadı (SD kart kaynakları eksik olabilir)",
            missing,
        )
    }

    companion object {
        const val ASSETS = "/ext/infrared/assets"
    }
}
