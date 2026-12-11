package ai.intentkey.ime

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat

enum class SpeechEngine {
    /** Recognition runs on this device; audio does not leave it. */
    ON_DEVICE,
    /** The device's speech service, which may process audio online (disclosed before use). */
    SYSTEM_SERVICE,
}

enum class DictationError { NO_MATCH, NETWORK, AUDIO, BUSY, OTHER }

sealed interface DictationState {
    data class Listening(val partial: String, val engine: SpeechEngine, val level: Float = 0f) : DictationState
    /** The transcript waits here for review; nothing is inserted until the user chooses. */
    data class Review(val transcript: String, val cleaned: String?, val engine: SpeechEngine, val cleaning: Boolean = false) : DictationState
    data class Failed(val error: DictationError, val engine: SpeechEngine) : DictationState
    data object NeedsPermission : DictationState
    /** Only an online recognizer exists and the user has not allowed online speech. */
    data object OnlineSpeechNeeded : DictationState
    data object Unavailable : DictationState
    data object Disabled : DictationState
}

/**
 * Dictation with a visible recording state, stop/cancel and transcript review. The microphone is
 * requested only the first time the user taps Dictate. On-device recognition is preferred; an online
 * recognizer is used only when the user has allowed it.
 */
class DictationController(
    private val context: Context,
    private val onState: (DictationState?) -> Unit,
) {
    private var recognizer: SpeechRecognizer? = null
    private var engine = SpeechEngine.ON_DEVICE
    private var lastPartial = ""

    var state: DictationState? = null
        private set(value) {
            field = value
            onState(value)
        }

    fun hasPermission() = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun start(language: String, allowOnline: Boolean, disabledByPolicy: Boolean) {
        stop(cancel = true)
        if (disabledByPolicy) return run { state = DictationState.Disabled }
        if (!hasPermission()) return run { state = DictationState.NeedsPermission }
        val onDevice = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        val system = SpeechRecognizer.isRecognitionAvailable(context)
        val created = when {
            onDevice -> {
                engine = SpeechEngine.ON_DEVICE
                SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            }
            system && allowOnline -> {
                engine = SpeechEngine.SYSTEM_SERVICE
                SpeechRecognizer.createSpeechRecognizer(context)
            }
            system -> return run { state = DictationState.OnlineSpeechNeeded }
            else -> return run { state = DictationState.Unavailable }
        }
        recognizer = created
        lastPartial = ""
        created.setRecognitionListener(listener)
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, engine == SpeechEngine.ON_DEVICE)
        state = DictationState.Listening("", engine)
        created.startListening(intent)
    }

    /** Stops listening. With [cancel] the audio is discarded; otherwise the transcript goes to review. */
    fun stop(cancel: Boolean) {
        val current = recognizer ?: return
        if (cancel) {
            current.cancel()
            release()
            state = null
        } else {
            current.stopListening()
        }
    }

    fun setReview(review: DictationState.Review) {
        state = review
    }

    fun dismiss() {
        stop(cancel = true)
        state = null
    }

    fun release() {
        recognizer?.destroy()
        recognizer = null
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) {
            val listening = state as? DictationState.Listening ?: return
            state = listening.copy(level = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f))
        }
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit

        override fun onPartialResults(partialResults: Bundle?) {
            val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: return
            lastPartial = text
            state = DictationState.Listening(text, engine)
        }

        override fun onResults(results: Bundle?) {
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: lastPartial
            release()
            state = if (text.isBlank()) DictationState.Failed(DictationError.NO_MATCH, engine) else DictationState.Review(text, null, engine)
        }

        override fun onError(error: Int) {
            release()
            if (lastPartial.isNotBlank() && error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                state = DictationState.Review(lastPartial, null, engine)
                return
            }
            state = DictationState.Failed(
                when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> DictationError.NO_MATCH
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER -> DictationError.NETWORK
                    SpeechRecognizer.ERROR_AUDIO -> DictationError.AUDIO
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> DictationError.BUSY
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> return run { state = DictationState.NeedsPermission }
                    else -> DictationError.OTHER
                },
                engine,
            )
        }
    }
}
