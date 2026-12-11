package ai.intentkey.ime

import ai.intentkey.core.action.IntentAction
import ai.intentkey.core.action.TransformRequest
import ai.intentkey.core.action.TransformResponse
import ai.intentkey.net.ActionError
import ai.intentkey.net.TransformOutcome
import ai.intentkey.net.Transformer
import kotlinx.coroutines.delay

/**
 * Canned results for the practice box in the companion app, so people can try the preview flow
 * before turning on online actions. Nothing is sent anywhere. Actions work on the sentence at the
 * cursor by default, so each sample sentence has its own results as well as the whole message.
 */
class PracticeTransformer : Transformer {

    override suspend fun transform(request: TransformRequest): TransformOutcome {
        delay(450) // Long enough to show the loading state.
        val key = request.text.trim().lowercase().replace(Regex("\\s+"), " ").trimEnd('.', '!')
        val results = when (key) {
            WHOLE -> WHOLE_RESULTS
            FIRST -> FIRST_RESULTS
            SECOND -> SECOND_RESULTS
            else -> return TransformOutcome.Failure(ActionError.DemoOnly)
        }
        val action = if (request.action == IntentAction.TRANSLATE && request.targetLanguage != "es") IntentAction.FIX else request.action
        // Actions without a sample (Simplify, Tone, …) explain that they need online actions.
        val text = results[action] ?: return TransformOutcome.Failure(ActionError.DemoOnly)
        return TransformOutcome.Success(TransformResponse(text = text, detectedSourceLanguage = "en"))
    }

    companion object {
        const val PRIVATE_IME_OPTION = "ai.intentkey.practiceField"
        private const val FIRST = "hey can u send me the report by friday?"
        private const val SECOND = "i dont need the slides"
        private const val WHOLE = "$FIRST $SECOND"

        private val FIRST_RESULTS = mapOf(
            IntentAction.FIX to "Hey, can you send me the report by Friday?",
            IntentAction.SHORTEN to "Can you send the report by Friday?",
            IntentAction.WARMER to "Hi! Could you send me the report by Friday? Thanks so much!",
            IntentAction.DIRECT to "Please send me the report by Friday.",
            IntentAction.FORMAL to "Hello, could you please send me the report by Friday?",
            IntentAction.CLARIFY to "Can you send me the report by Friday?",
            IntentAction.TRANSLATE to "Oye, ¿me puedes enviar el informe antes del viernes?",
        )
        private val SECOND_RESULTS = mapOf(
            IntentAction.FIX to "I don't need the slides.",
            IntentAction.SHORTEN to "No slides needed.",
            IntentAction.WARMER to "I don't need the slides, thanks!",
            IntentAction.DIRECT to "I don't need the slides.",
            IntentAction.FORMAL to "The slides will not be necessary.",
            IntentAction.CLARIFY to "I only need the report, not the slides.",
            IntentAction.TRANSLATE to "No necesito las diapositivas.",
        )
        private val WHOLE_RESULTS = FIRST_RESULTS.keys.associateWith { "${FIRST_RESULTS.getValue(it)} ${SECOND_RESULTS.getValue(it)}" }
    }
}
