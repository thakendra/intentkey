package ai.intentkey.core.policy

/** Which key set to show for a field. */
enum class KeyboardMode { TEXT, EMAIL, URL, NUMBER, PHONE, DATETIME }

/** What IntentKey may do in the focused field. Derived only from metadata the OS gives us. */
data class FieldCapabilities(
    val mode: KeyboardMode,
    /** Passwords and PINs. Typing only: no suggestions, learning, AI, or context reads. */
    val isSecure: Boolean,
    val allowSuggestions: Boolean,
    val allowAutocorrect: Boolean,
    /** Whether locally learned words (protected spellings) may be saved from this field. */
    val allowLearning: Boolean,
    val allowAiActions: Boolean,
    val allowAutoCapitalize: Boolean,
    val multiLine: Boolean,
    /** Why AI actions are unavailable here, for the explanation shown in the toolbar. */
    val aiBlockedReason: AiBlockedReason?,
)

enum class AiBlockedReason { SECURE_FIELD, PRIVATE_FIELD, SPECIALIZED_FIELD, RAW_INPUT }

/**
 * Maps Android `EditorInfo.inputType` / `imeOptions` values to capabilities. Kept free of Android
 * types so the policy can be unit tested; constant values mirror `android.text.InputType` and
 * `android.view.inputmethod.EditorInfo`, which are part of the stable platform API.
 */
object FieldPolicy {

    const val TYPE_MASK_CLASS = 0x0000000f
    const val TYPE_MASK_VARIATION = 0x00000ff0
    const val TYPE_MASK_FLAGS = 0x00fff000

    const val TYPE_NULL = 0
    const val TYPE_CLASS_TEXT = 1
    const val TYPE_CLASS_NUMBER = 2
    const val TYPE_CLASS_PHONE = 3
    const val TYPE_CLASS_DATETIME = 4

    const val TYPE_TEXT_FLAG_CAP_CHARACTERS = 0x00001000
    const val TYPE_TEXT_FLAG_AUTO_CORRECT = 0x00008000
    const val TYPE_TEXT_FLAG_MULTI_LINE = 0x00020000
    const val TYPE_TEXT_FLAG_NO_SUGGESTIONS = 0x00080000

    const val TYPE_TEXT_VARIATION_URI = 0x00000010
    const val TYPE_TEXT_VARIATION_EMAIL_ADDRESS = 0x00000020
    const val TYPE_TEXT_VARIATION_PERSON_NAME = 0x00000060
    const val TYPE_TEXT_VARIATION_POSTAL_ADDRESS = 0x00000070
    const val TYPE_TEXT_VARIATION_PASSWORD = 0x00000080
    const val TYPE_TEXT_VARIATION_VISIBLE_PASSWORD = 0x00000090
    const val TYPE_TEXT_VARIATION_FILTER = 0x000000b0
    const val TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS = 0x000000d0
    const val TYPE_TEXT_VARIATION_WEB_PASSWORD = 0x000000e0
    const val TYPE_NUMBER_VARIATION_PASSWORD = 0x00000010

    const val IME_FLAG_NO_PERSONALIZED_LEARNING = 0x1000000

    fun evaluate(inputType: Int, imeOptions: Int): FieldCapabilities {
        val inputClass = inputType and TYPE_MASK_CLASS
        val variation = inputType and TYPE_MASK_VARIATION
        val flags = inputType and TYPE_MASK_FLAGS
        val privateField = imeOptions and IME_FLAG_NO_PERSONALIZED_LEARNING != 0

        return when (inputClass) {
            TYPE_CLASS_TEXT -> text(variation, flags, privateField)
            TYPE_CLASS_NUMBER -> restricted(
                mode = KeyboardMode.NUMBER,
                secure = variation == TYPE_NUMBER_VARIATION_PASSWORD,
                privateField = privateField,
            )
            TYPE_CLASS_PHONE -> restricted(KeyboardMode.PHONE, secure = false, privateField = privateField)
            TYPE_CLASS_DATETIME -> restricted(KeyboardMode.DATETIME, secure = false, privateField = privateField)
            else -> FieldCapabilities(
                mode = KeyboardMode.TEXT,
                isSecure = false,
                allowSuggestions = false,
                allowAutocorrect = false,
                allowLearning = false,
                allowAiActions = false,
                allowAutoCapitalize = false,
                multiLine = false,
                aiBlockedReason = AiBlockedReason.RAW_INPUT,
            )
        }
    }

    private fun text(variation: Int, flags: Int, privateField: Boolean): FieldCapabilities {
        val secure = variation == TYPE_TEXT_VARIATION_PASSWORD ||
            variation == TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
            variation == TYPE_TEXT_VARIATION_WEB_PASSWORD
        val mode = when (variation) {
            TYPE_TEXT_VARIATION_EMAIL_ADDRESS, TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS -> KeyboardMode.EMAIL
            TYPE_TEXT_VARIATION_URI -> KeyboardMode.URL
            else -> KeyboardMode.TEXT
        }
        val specialized = mode != KeyboardMode.TEXT ||
            variation == TYPE_TEXT_VARIATION_PERSON_NAME ||
            variation == TYPE_TEXT_VARIATION_POSTAL_ADDRESS ||
            variation == TYPE_TEXT_VARIATION_FILTER
        val noSuggestions = flags and TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0
        val multiLine = flags and TYPE_TEXT_FLAG_MULTI_LINE != 0

        if (secure) {
            return FieldCapabilities(
                mode = KeyboardMode.TEXT,
                isSecure = true,
                allowSuggestions = false,
                allowAutocorrect = false,
                allowLearning = false,
                allowAiActions = false,
                allowAutoCapitalize = false,
                multiLine = false,
                aiBlockedReason = AiBlockedReason.SECURE_FIELD,
            )
        }
        val blocked = when {
            privateField -> AiBlockedReason.PRIVATE_FIELD
            specialized -> AiBlockedReason.SPECIALIZED_FIELD
            else -> null
        }
        return FieldCapabilities(
            mode = mode,
            isSecure = false,
            allowSuggestions = !noSuggestions && mode == KeyboardMode.TEXT,
            allowAutocorrect = !noSuggestions && !specialized,
            allowLearning = !privateField,
            allowAiActions = blocked == null,
            allowAutoCapitalize = mode == KeyboardMode.TEXT && variation != TYPE_TEXT_VARIATION_FILTER,
            multiLine = multiLine,
            aiBlockedReason = blocked,
        )
    }

    private fun restricted(mode: KeyboardMode, secure: Boolean, privateField: Boolean) = FieldCapabilities(
        mode = mode,
        isSecure = secure,
        allowSuggestions = false,
        allowAutocorrect = false,
        allowLearning = false,
        allowAiActions = false,
        allowAutoCapitalize = false,
        multiLine = false,
        aiBlockedReason = when {
            secure -> AiBlockedReason.SECURE_FIELD
            privateField -> AiBlockedReason.PRIVATE_FIELD
            else -> AiBlockedReason.SPECIALIZED_FIELD
        },
    )
}
