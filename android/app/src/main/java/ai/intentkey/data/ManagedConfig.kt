package ai.intentkey.data

import android.content.Context
import android.content.RestrictionsManager

/**
 * Settings an organization's device management (EMM) can push through Android managed
 * configurations (res/xml/app_restrictions.xml). Applied on top of the user's own choices and the
 * organization policy from the server; they can only restrict, never expand, what IntentKey does.
 */
data class ManagedConfig(
    val joinCode: String? = null,
    val disableOnlineActions: Boolean = false,
    val requireZeroTrace: Boolean = false,
    val allowedLanguages: List<String> = emptyList(),
    val disableDictation: Boolean = false,
) {
    val isManaged: Boolean
        get() = joinCode != null || disableOnlineActions || requireZeroTrace || allowedLanguages.isNotEmpty() || disableDictation

    companion object {
        fun read(context: Context): ManagedConfig {
            val bundle = context.getSystemService(RestrictionsManager::class.java)?.applicationRestrictions ?: return ManagedConfig()
            return ManagedConfig(
                joinCode = bundle.getString("org_join_code")?.trim()?.takeIf { it.isNotEmpty() },
                disableOnlineActions = bundle.getBoolean("disable_online_actions", false),
                requireZeroTrace = bundle.getBoolean("require_zero_trace", false),
                allowedLanguages = bundle.getString("allowed_languages").orEmpty().split(',').map { it.trim() }.filter { it.length == 2 },
                disableDictation = bundle.getBoolean("disable_dictation", false),
            )
        }
    }
}
