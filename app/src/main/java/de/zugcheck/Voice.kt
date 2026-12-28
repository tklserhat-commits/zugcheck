package de.zugcheck

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.speech.tts.TextToSpeech
import com.k2fsa.sherpa.onnx.*
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** Nicos Stimme: Piper (Thorsten), offline. Falls Piper nicht lädt, spricht die Handy-Stimme. */
class Voice(private val context: Context) {
    private val worker = Executors.newSingleThreadExecutor()
    private val latest = AtomicInteger()
    private var piper: OfflineTts? = null
    private var track: AudioTrack? = null
    private var bufferFrames = 0
    private var fallback: TextToSpeech? = null

    init { worker.execute { load() } }

    private fun load() {
        try {
            // espeak-ng braucht echte Dateien, darum einmal aus den Assets kopieren
            val dir = File(context.filesDir, "voice")
            val marker = File(dir, "ready-1")
            if (!marker.exists()) { dir.deleteRecursively(); copy("voice", dir); marker.createNewFile() }
            val vits = OfflineTtsVitsModelConfig(
                model = "$dir/de_DE-thorsten-medium.onnx",
                tokens = "$dir/tokens.txt",
                dataDir = "$dir/espeak-ng-data"
            )
            val tts = OfflineTts(config = OfflineTtsConfig(model = OfflineTtsModelConfig(vits = vits, numThreads = 2)))
            val rate = tts.sampleRate()
            val bytes = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
            bufferFrames = bytes / 4
            track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(bytes)
                .build()
            piper = tts
        } catch (e: Throwable) {
            android.util.Log.e("ZugCheck", "Piper nicht verfügbar", e)
            fallback = TextToSpeech(context) { if (it == TextToSpeech.SUCCESS) fallback?.language = Locale.GERMANY }
        }
    }

    private fun copy(asset: String, target: File) {
        val children = context.assets.list(asset).orEmpty()
        if (children.isEmpty()) {
            context.assets.open(asset).use { input -> target.outputStream().use { input.copyTo(it) } }
        } else {
            target.mkdirs()
            children.forEach { copy("$asset/$it", File(target, it)) }
        }
    }

    fun speak(text: String) {
        val id = latest.incrementAndGet()
        worker.execute {
            silence()
            if (id != latest.get()) return@execute
            val tts = piper
            val out = track
            if (tts == null || out == null) {
                fallback?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "coach")
                return@execute
            }
            out.play()
            // Satz für Satz: fängt früher an und lässt sich schneller abbrechen
            for (sentence in text.split(Regex("(?<=[.!?:])\\s+"))) {
                if (id != latest.get()) return@execute
                write(out, tts.generate(sentence).samples, id)
                if (sentence.endsWith(":")) write(out, FloatArray(tts.sampleRate() * 3 / 10), id) // kurze Pause
            }
            write(out, FloatArray(bufferFrames), id) // Stille, damit das Satzende ausgespielt wird
        }
    }

    private fun write(out: AudioTrack, samples: FloatArray, id: Int) {
        var pos = 0
        while (pos < samples.size && id == latest.get()) {
            val n = out.write(samples, pos, minOf(1024, samples.size - pos), AudioTrack.WRITE_BLOCKING)
            if (n <= 0) return
            pos += n
        }
    }

    private fun silence() {
        track?.pause()
        track?.flush()
        fallback?.stop()
    }

    fun stop() {
        latest.incrementAndGet()
        worker.execute { silence() }
    }

    fun shutdown() {
        latest.incrementAndGet()
        worker.execute { silence(); track?.release(); piper?.release(); fallback?.shutdown() }
        worker.shutdown()
    }
}
