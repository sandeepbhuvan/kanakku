package dev.sandeep.kanakku.voice

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileInputStream
import kotlin.coroutines.resume
import kotlin.concurrent.thread

/** Speech to text on the phone, for when Gemini can't be reached. */
object OnDeviceTranscriber {

    /** Android 13+: feed the saved WAV to the on-device recognizer. Null if unsupported or nothing heard. */
    suspend fun transcribeFile(context: Context, wav: File, language: String): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) return null
        return withContext(Dispatchers.Main) {
            withTimeoutOrNull(25_000) {
                val (read, write) = ParcelFileDescriptor.createPipe()
                thread(name = "pcm-feed") {
                    runCatching {
                        ParcelFileDescriptor.AutoCloseOutputStream(write).use { out ->
                            FileInputStream(wav).use { input ->
                                input.skip(44)
                                input.copyTo(out)
                            }
                        }
                    }
                }
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, read)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, WavRecorder.RATE)
                    putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)
                }
                val recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                try { listen(recognizer, intent) } finally { recognizer.destroy(); runCatching { read.close() } }
            }
        }
    }

    /** Any Android version: listen live through the system recognizer, preferring offline. */
    suspend fun listenLive(context: Context, language: String, onReady: () -> Unit = {}): String? {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) return null
        return withContext(Dispatchers.Main) {
            withTimeoutOrNull(30_000) {
                val recognizer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && SpeechRecognizer.isOnDeviceRecognitionAvailable(context))
                    SpeechRecognizer.createOnDeviceSpeechRecognizer(context) else SpeechRecognizer.createSpeechRecognizer(context)
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                }
                try { listen(recognizer, intent, onReady) } finally { recognizer.destroy() }
            }
        }
    }

    private suspend fun listen(r: SpeechRecognizer, intent: Intent, onReady: () -> Unit = {}): String? =
        suspendCancellableCoroutine { cont ->
            val parts = mutableListOf<String>()
            fun finish(v: String?) { if (cont.isActive) cont.resume(v) }
            r.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = onReady()
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onError(error: Int) = finish(parts.joinToString(" ").ifBlank { null })
                override fun onResults(results: Bundle?) {
                    results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { parts += it }
                    finish(parts.joinToString(" ").ifBlank { null })
                }
                override fun onSegmentResults(segmentResults: Bundle) {
                    segmentResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { parts += it }
                }
                override fun onEndOfSegmentedSession() = finish(parts.joinToString(" ").ifBlank { null })
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            r.startListening(intent)
            cont.invokeOnCancellation { runCatching { r.cancel() } }
        }
}
