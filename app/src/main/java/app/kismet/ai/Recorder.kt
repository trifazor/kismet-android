package app.kismet.ai

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import app.kismet.core.Voice
import app.kismet.core.VoiceMeter
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.log10
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Records one spoken command, and notices by itself when you stop talking. */
class Recorder(private val context: Context) {
    @Volatile private var finish = false

    /**
     * Runs until silence, [stop] or a minute has passed. With [held], silence is ignored and the
     * recording lasts as long as it returns true. Null means no speech was heard.
     */
    @SuppressLint("MissingPermission") // The caller asks first; without it the recorder simply fails to start.
    suspend fun record(held: (() -> Boolean)? = null, onVoice: (Voice) -> Unit): File? = withContext(Dispatchers.IO) {
        finish = false
        var heard = false
        val sound = ByteArrayOutputStream()
        val room = maxOf(AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), VoiceMeter.SIZE * 8)
        val mic = try {
            AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, room)
        } catch (e: IllegalArgumentException) { return@withContext null }
        try {
            if (mic.state != AudioRecord.STATE_INITIALIZED) return@withContext null
            mic.startRecording()
            val meter = VoiceMeter(RATE)
            val samples = ShortArray(VoiceMeter.SIZE)
            val bytes = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            var floor = 40f
            var quiet = 0
            // One round is 32 ms of sound, so everything on screen follows the voice about 30 times a second.
            for (tick in 0 until 60 * RATE / samples.size) {
                ensureActive()
                if (mic.read(samples, 0, samples.size) < samples.size) break
                bytes.clear()
                samples.forEach(bytes::putShort)
                sound.write(bytes.array())
                if (finish || held?.invoke() == false) break
                val db = 20 * log10(samples.maxOf { abs(it.toInt()) }.coerceAtLeast(1).toFloat())
                if (tick > VoiceMeter.WARM_UP) floor = if (db < floor) db else floor + 0.05f
                onVoice(meter.hear(samples, ((db - maxOf(floor + 11, 42f)) / 36).coerceIn(0f, 1f)))
                if (db > maxOf(floor + 12, 50f)) { heard = true; quiet = 0 } else quiet++
                if (held != null) { if (tick > 16) heard = true; continue }
                if (heard && quiet >= 53) break
                if (!heard && tick > 250) break
            }
        } catch (e: IllegalStateException) {
            return@withContext null
        } finally {
            mic.release()
        }
        // A manual stop counts as speech: whispering should still work.
        if (!heard && !finish || sound.size() == 0) null else File(context.cacheDir, "speech.wav").apply { writeBytes(header(sound.size()) + sound.toByteArray()) }
    }

    fun stop() { finish = true }

    private fun header(size: Int): ByteArray = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
        put("RIFF".toByteArray()); putInt(36 + size); put("WAVEfmt ".toByteArray()); putInt(16)
        putShort(1); putShort(1); putInt(RATE); putInt(RATE * 2); putShort(2); putShort(16)
        put("data".toByteArray()); putInt(size)
    }.array()

    private companion object { const val RATE = 16_000 }
}
