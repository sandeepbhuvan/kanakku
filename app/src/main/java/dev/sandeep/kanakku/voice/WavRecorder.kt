package dev.sandeep.kanakku.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.coroutineContext
import kotlin.math.sqrt

/**
 * Records 16 kHz mono 16-bit PCM to a WAV file. Stops on its own after ~1.5 s of quiet
 * once speech has started, or when [stop] is called.
 */
class WavRecorder {
    enum class End { SILENCE, MANUAL, MAX_LENGTH, NO_SPEECH }

    private val stopFlag = AtomicBoolean(false)
    fun stop() = stopFlag.set(true)

    @SuppressLint("MissingPermission") // the caller asks for RECORD_AUDIO first
    suspend fun record(out: File, onLevel: (Float) -> Unit): End = withContext(Dispatchers.IO) {
        val minBuf = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, CHUNK * 4),
        )
        val chunk = ShortArray(CHUNK)
        val bytes = ByteArray(CHUNK * 2)
        var total = 0L
        var floor = 0.0
        var floorSamples = 0
        var speechStarted = false
        var quietMs = 0
        var elapsedMs = 0
        var end = End.MAX_LENGTH
        RandomAccessFile(out, "rw").use { f ->
            f.setLength(0)
            f.write(ByteArray(44)) // header filled in at the end
            rec.startRecording()
            try {
                while (coroutineContext.isActive) {
                    if (stopFlag.get()) { end = End.MANUAL; break }
                    val n = rec.read(chunk, 0, CHUNK)
                    if (n <= 0) continue
                    for (i in 0 until n) {
                        bytes[i * 2] = (chunk[i].toInt() and 0xff).toByte()
                        bytes[i * 2 + 1] = (chunk[i].toInt() shr 8 and 0xff).toByte()
                    }
                    f.write(bytes, 0, n * 2)
                    total += n * 2
                    elapsedMs += n * 1000 / RATE

                    var sum = 0.0
                    for (i in 0 until n) sum += chunk[i].toDouble() * chunk[i]
                    val rms = sqrt(sum / n)
                    if (elapsedMs <= 300) { floor = (floor * floorSamples + rms) / (floorSamples + 1); floorSamples++ }
                    val threshold = maxOf(floor * 2.5, 350.0)
                    onLevel((rms / 6000.0).coerceIn(0.0, 1.0).toFloat())

                    if (rms > threshold) { speechStarted = true; quietMs = 0 } else if (speechStarted) quietMs += n * 1000 / RATE
                    if (speechStarted && quietMs >= SILENCE_MS) { end = End.SILENCE; break }
                    if (!speechStarted && elapsedMs >= NO_SPEECH_MS) { end = End.NO_SPEECH; break }
                    if (elapsedMs >= MAX_MS) { end = End.MAX_LENGTH; break }
                }
            } finally {
                runCatching { rec.stop() }
                rec.release()
            }
            f.seek(0)
            f.write(header(total))
        }
        end
    }

    private fun header(dataLen: Long): ByteArray {
        val b = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()); b.putInt((36 + dataLen).toInt()); b.put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()); b.putInt(16); b.putShort(1); b.putShort(1); b.putInt(RATE); b.putInt(RATE * 2)
        b.putShort(2); b.putShort(16)
        b.put("data".toByteArray()); b.putInt(dataLen.toInt())
        return b.array()
    }

    companion object {
        const val RATE = 16000
        private const val CHUNK = 1600 // 100 ms
        private const val SILENCE_MS = 1500
        private const val NO_SPEECH_MS = 7000
        private const val MAX_MS = 30000
    }
}
