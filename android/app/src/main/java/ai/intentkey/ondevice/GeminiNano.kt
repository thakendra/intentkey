package ai.intentkey.ondevice

import ai.intentkey.core.action.IntentAction
import android.content.Context
import android.util.Log
import com.google.common.util.concurrent.ListenableFuture
import com.google.mlkit.genai.common.DownloadCallback
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.proofreading.Proofreader
import com.google.mlkit.genai.proofreading.ProofreaderOptions
import com.google.mlkit.genai.proofreading.Proofreading
import com.google.mlkit.genai.proofreading.ProofreadingRequest
import com.google.mlkit.genai.rewriting.Rewriter
import com.google.mlkit.genai.rewriting.RewriterOptions
import com.google.mlkit.genai.rewriting.Rewriting
import com.google.mlkit.genai.rewriting.RewritingRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.guava.await
import java.util.concurrent.ConcurrentHashMap

/**
 * Gemini Nano through ML Kit GenAI (Android AICore). It runs only on supported phones, the text
 * never leaves the device, and there is no per-action cost. Every result still goes through
 * Meaning Lock like an online one.
 *
 * Each action and language is a separate ML Kit feature with its own status, so availability is
 * tracked per pair.
 */
class GeminiNano(private val context: Context) {

    enum class Status { CHECKING, UNSUPPORTED, DOWNLOADABLE, DOWNLOADING, READY }

    private val _status = MutableStateFlow(Status.CHECKING)
    /** The best state across the features checked: READY if any of them can run now. */
    val status: StateFlow<Status> = _status

    private val clients = ConcurrentHashMap<Pair<IntentAction, String>, Client>()
    private val featureStatus = ConcurrentHashMap<Pair<IntentAction, String>, Int>()

    /** True when Gemini Nano can run [action] in [language] right now. */
    fun supports(action: IntentAction, language: String): Boolean =
        featureStatus[action to language] == FeatureStatus.AVAILABLE

    /** Actions Gemini Nano can run now in [language], for settings and help text. */
    fun readyActions(language: String): List<IntentAction> = ACTIONS.filter { supports(it, language) }

    /** Checks which features this phone supports for [languages]. Safe on phones without AICore. */
    suspend fun refresh(languages: Collection<String>) {
        for (language in languages.filter { it in LANGUAGES }) {
            for (action in ACTIONS) {
                val key = action to language
                featureStatus[key] = try {
                    client(action, language)?.status()?.await() ?: FeatureStatus.UNAVAILABLE
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Log.i(TAG, "Gemini Nano unavailable for ${action.wireId}/$language: ${error.message}")
                    FeatureStatus.UNAVAILABLE
                }
            }
        }
        _status.value = overall()
    }

    /**
     * Downloads every downloadable feature for [languages]. Android AICore fetches the model; the
     * download happens once and is shared with other apps.
     */
    suspend fun download(languages: Collection<String>) {
        val pending = featureStatus.filterValues { it == FeatureStatus.DOWNLOADABLE }.keys.filter { it.second in languages }
        if (pending.isEmpty()) return
        _status.value = Status.DOWNLOADING
        for ((action, language) in pending) {
            try {
                client(action, language)?.download(LoggingCallback)?.await()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.i(TAG, "Gemini Nano download failed for ${action.wireId}/$language: ${error.message}")
            }
        }
        refresh(languages)
    }

    /** Runs [action] on the device; null when it can't (unsupported, busy, or the model declined). */
    suspend fun run(action: IntentAction, text: String, language: String): String? {
        if (!supports(action, language)) return null
        return try {
            client(action, language)?.run(text)?.takeIf { it.isNotBlank() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val code = (error as? GenAiException ?: error.cause as? GenAiException)?.errorCode
            Log.i(TAG, "Gemini Nano declined ${action.wireId}/$language (code $code): ${error.message}")
            null
        }
    }

    fun close() {
        clients.values.forEach { runCatching { it.close() } }
        clients.clear()
    }

    private fun overall(): Status {
        val values = featureStatus.values
        return when {
            FeatureStatus.AVAILABLE in values -> Status.READY
            FeatureStatus.DOWNLOADING in values -> Status.DOWNLOADING
            FeatureStatus.DOWNLOADABLE in values -> Status.DOWNLOADABLE
            else -> Status.UNSUPPORTED
        }
    }

    private fun client(action: IntentAction, language: String): Client? {
        val lang = LANGUAGES[language] ?: return null
        clients[action to language]?.let { return it }
        val created: Client = when (action) {
            IntentAction.FIX, IntentAction.CLEANUP -> {
                val inputType = if (action == IntentAction.CLEANUP) ProofreaderOptions.InputType.VOICE else ProofreaderOptions.InputType.KEYBOARD
                ProofreadClient(Proofreading.getClient(ProofreaderOptions.builder(context).setInputType(inputType).setLanguage(lang.proofreading).build()))
            }
            else -> {
                val outputType = REWRITE_TYPES[action] ?: return null
                RewriteClient(Rewriting.getClient(RewriterOptions.builder(context).setOutputType(outputType).setLanguage(lang.rewriting).build()))
            }
        }
        return clients.putIfAbsent(action to language, created)?.also { created.close() } ?: created
    }

    private interface Client {
        fun status(): ListenableFuture<Int>
        fun download(callback: DownloadCallback): ListenableFuture<Void>
        suspend fun run(text: String): String?
        fun close()
    }

    private class ProofreadClient(private val proofreader: Proofreader) : Client {
        override fun status() = proofreader.checkFeatureStatus()
        override fun download(callback: DownloadCallback) = proofreader.downloadFeature(callback)
        override suspend fun run(text: String) =
            proofreader.runInference(ProofreadingRequest.builder(text).build()).await().results.firstOrNull()?.text
        override fun close() = proofreader.close()
    }

    private class RewriteClient(private val rewriter: Rewriter) : Client {
        override fun status() = rewriter.checkFeatureStatus()
        override fun download(callback: DownloadCallback) = rewriter.downloadFeature(callback)
        override suspend fun run(text: String) =
            rewriter.runInference(RewritingRequest.builder(text).build()).await().results.firstOrNull()?.text
        override fun close() = rewriter.close()
    }

    private object LoggingCallback : DownloadCallback {
        override fun onDownloadStarted(bytesToDownload: Long) = Unit
        override fun onDownloadProgress(totalBytesDownloaded: Long) = Unit
        override fun onDownloadCompleted() = Unit
        override fun onDownloadFailed(e: GenAiException) {
            Log.i(TAG, "Gemini Nano download failed: ${e.message}")
        }
    }

    private class Lang(val proofreading: Int, val rewriting: Int)

    companion object {
        private const val TAG = "GeminiNano"

        /** IntentKey actions with an ML Kit GenAI equivalent. Translation and tones stay online. */
        val ACTIONS = listOf(
            IntentAction.FIX, IntentAction.CLEANUP, IntentAction.SHORTEN,
            IntentAction.WARMER, IntentAction.FORMAL, IntentAction.CLARIFY,
        )

        private val REWRITE_TYPES = mapOf(
            IntentAction.SHORTEN to RewriterOptions.OutputType.SHORTEN,
            IntentAction.WARMER to RewriterOptions.OutputType.FRIENDLY,
            IntentAction.FORMAL to RewriterOptions.OutputType.PROFESSIONAL,
            IntentAction.CLARIFY to RewriterOptions.OutputType.REPHRASE,
        )

        private val LANGUAGES = mapOf(
            "en" to Lang(ProofreaderOptions.Language.ENGLISH, RewriterOptions.Language.ENGLISH),
            "es" to Lang(ProofreaderOptions.Language.SPANISH, RewriterOptions.Language.SPANISH),
            "fr" to Lang(ProofreaderOptions.Language.FRENCH, RewriterOptions.Language.FRENCH),
            "de" to Lang(ProofreaderOptions.Language.GERMAN, RewriterOptions.Language.GERMAN),
            "it" to Lang(ProofreaderOptions.Language.ITALIAN, RewriterOptions.Language.ITALIAN),
            "ja" to Lang(ProofreaderOptions.Language.JAPANESE, RewriterOptions.Language.JAPANESE),
            "ko" to Lang(ProofreaderOptions.Language.KOREAN, RewriterOptions.Language.KOREAN),
        )
    }
}
