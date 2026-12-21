package com.komuta.merkezi.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import com.komuta.merkezi.data.settings.SettingsStore
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * SoundPool tabanlı, düşük gecikmeli ses motoru. Sesleri ilk çalıştırmada sentezleyip önbelleğe yazar.
 */
class SoundEngine(private val context: Context, private val settings: SettingsStore) {

    private val pool: SoundPool = SoundPool.Builder()
        .setMaxStreams(8)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        .build()

    private val ids = ConcurrentHashMap<Sfx, Int>()
    private val ready = ConcurrentHashMap<Int, Boolean>()
    private val queued = ConcurrentHashMap<Int, Float>()
    private val started = AtomicBoolean(false)

    init {
        pool.setOnLoadCompleteListener { _, sampleId, status ->
            if (status == 0) {
                ready[sampleId] = true
                queued.remove(sampleId)?.let { playId(sampleId, it) }
            }
        }
    }

    /** Arka planda sesleri üretir ve yükler (birden fazla çağrı güvenlidir). */
    fun prepare() {
        if (!started.compareAndSet(false, true)) return
        Thread({
          try {
            val dir = File(context.cacheDir, "sfx_v3").apply { mkdirs() }
            for (sfx in Sfx.entries) {
                val file = File(dir, sfx.fileName)
                if (!file.exists() || file.length() < 100) {
                    file.writeBytes(SoundSynth.toWav(SoundSynth.render(sfx)))
                }
                ids[sfx] = pool.load(file.absolutePath, 1)
            }
          } catch (e: Throwable) {
            com.komuta.merkezi.data.log.ErrorReporter.error("SES", "Ses sentezi başarısız", e)
          }
        }, "sfx-synth").start()
    }

    fun play(sfx: Sfx, gain: Float = 1f) {
        if (!settings.soundOn.value) return
        val id = ids[sfx] ?: return
        val volume = (settings.volume.value / 100f) * gain
        if (ready[id] == true) playId(id, volume) else queued[id] = volume
    }

    private fun playId(id: Int, volume: Float) {
        val v = volume.coerceIn(0f, 1f)
        try { pool.play(id, v, v, 1, 0, 1f) } catch (_: Exception) {}
    }

    fun release() = pool.release()
}
