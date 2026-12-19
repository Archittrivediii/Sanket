package org.sanket.app.voice

import androidx.annotation.RequiresApi
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Locale
import kotlin.coroutines.resume

/** The two languages the recogniser listens for. Hindi often returns Hinglish in Devanagari, which the rules accept. */
enum class SpeechLanguage(val tag: String) { HINDI("hi-IN"), ENGLISH("en-IN") }

sealed interface Heard {
    data class Partial(val text: String) : Heard
    data class Final(val text: String) : Heard

    /** Listening stopped without words. [reason] says what the person can do about it. */
    data class Failed(val reason: VoiceProblem) : Heard
}

enum class VoiceProblem { NOT_ON_THIS_PHONE, PACK_MISSING, NOTHING_HEARD, NO_PERMISSION, BUSY, OTHER }

/** Whether this phone has the offline speech pack for a language. Android 12 cannot tell, so it says [UNKNOWN]. */
enum class PackState { READY, DOWNLOADING, CAN_DOWNLOAD, NOT_AVAILABLE, UNKNOWN }

/**
 * Speech recognition that runs only on the phone, so it works in airplane mode. Never sends audio
 * anywhere. Must be used from the main thread.
 */
class Voice(private val context: Context) {
    val isAvailable get() = SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

    /** Listens once. Cancel the collection to stop listening. */
    fun listen(language: SpeechLanguage): Flow<Heard> = callbackFlow {
        if (!isAvailable) {
            trySend(Heard.Failed(VoiceProblem.NOT_ON_THIS_PHONE))
            close()
            return@callbackFlow
        }
        val recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onPartialResults(partial: Bundle) {
                best(partial)?.let { trySend(Heard.Partial(it)) }
            }

            override fun onResults(results: Bundle) {
                val text = best(results)
                trySend(if (text.isNullOrBlank()) Heard.Failed(VoiceProblem.NOTHING_HEARD) else Heard.Final(text))
                close()
            }

            override fun onError(error: Int) {
                trySend(Heard.Failed(problemOf(error)))
                close()
            }

            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })
        recognizer.startListening(intentFor(language))
        awaitClose { recognizer.destroy() }
    }

    /** Android 13 and later only. */
    suspend fun packState(language: SpeechLanguage): PackState {
        if (!isAvailable) return PackState.NOT_AVAILABLE
        if (Build.VERSION.SDK_INT < 33) return PackState.UNKNOWN
        val recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        return try {
            suspendCancellableCoroutine { done ->
                recognizer.checkRecognitionSupport(
                    intentFor(language),
                    ContextCompat.getMainExecutor(context),
                    object : RecognitionSupportCallback {
                        override fun onSupportResult(support: RecognitionSupport) {
                            done.resume(stateOf(support, language))
                        }

                        override fun onError(error: Int) {
                            done.resume(PackState.UNKNOWN)
                        }
                    },
                )
            }
        } finally {
            recognizer.destroy()
        }
    }

    /**
     * Asks Android to fetch the offline pack. This is the only network use the app allows, and only
     * during setup. Android 13 and later only.
     */
    fun download(language: SpeechLanguage) {
        if (Build.VERSION.SDK_INT < 33 || !isAvailable) return
        val recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        try {
            recognizer.triggerModelDownload(intentFor(language))
        } catch (e: RuntimeException) {
            Log.e("Sanket", "Could not ask for the speech pack", e)
        } finally {
            recognizer.destroy()
        }
    }

    private fun intentFor(language: SpeechLanguage) = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, language.tag)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        // A frightened person pauses, so wait a little longer before deciding they have finished.
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2_500L)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2_500L)
    }

    private fun best(bundle: Bundle) = bundle.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()

    private fun problemOf(error: Int) = when (error) {
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> VoiceProblem.PACK_MISSING
        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> VoiceProblem.NOTHING_HEARD
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> VoiceProblem.NO_PERMISSION
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> VoiceProblem.BUSY
        else -> VoiceProblem.OTHER
    }

    @RequiresApi(33) // only called from the Android 13 callback in packState
    private fun stateOf(support: RecognitionSupport, language: SpeechLanguage): PackState {
        fun List<String>.has() = any { it.equals(language.tag, ignoreCase = true) || it.startsWith(language.tag.take(2)) }
        return when {
            support.installedOnDeviceLanguages.has() -> PackState.READY
            support.pendingOnDeviceLanguages.has() -> PackState.DOWNLOADING
            support.supportedOnDeviceLanguages.has() -> PackState.CAN_DOWNLOAD
            else -> PackState.NOT_AVAILABLE
        }
    }
}

/**
 * Reads text aloud with the phone's own voice, which works offline once installed. Hindi text is
 * read only by a Hindi voice that is installed on the phone; otherwise the English text is read,
 * because an English voice reads Devanagari as silence.
 */
class ReadAloud(context: Context) {
    private var ready = false
    private var waiting: (() -> Unit)? = null
    private val speech: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        ready = status == TextToSpeech.SUCCESS
        if (ready) waiting?.invoke()
        waiting = null
    }

    /** Returns false if it had to read [english] because [locale] has no installed voice. */
    fun say(text: String, locale: Locale, english: String, onFallback: () -> Unit = {}) {
        if (!ready) {
            waiting = { say(text, locale, english, onFallback) } // a tap while the voice is still starting
            return
        }
        if (locale.language == "en" || canRead(locale)) {
            speech.speak(text, TextToSpeech.QUEUE_FLUSH, null, "sanket")
            return
        }
        speech.language = Locale.forLanguageTag("en-IN")
        speech.speak(english, TextToSpeech.QUEUE_FLUSH, null, "sanket")
        onFallback()
    }

    private fun canRead(locale: Locale): Boolean {
        if (speech.setLanguage(locale) < TextToSpeech.LANG_AVAILABLE) return false
        val voice = speech.voice ?: return false
        return TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in voice.features && !voice.isNetworkConnectionRequired
    }

    fun close() = speech.shutdown()
}
