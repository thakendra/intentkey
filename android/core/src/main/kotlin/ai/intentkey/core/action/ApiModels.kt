package ai.intentkey.core.action

import ai.intentkey.core.lock.LockKind
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * Wire models for the IntentKey API. The request carries only the user-selected text and the action
 * settings needed for that action: no surrounding conversation, field contents, or identifiers
 * beyond the anonymous install token in the Authorization header.
 */

@Serializable
data class VoiceTraits(
    /** Each trait is 0..4, where 2 is neutral. */
    val formality: Int = 2,
    val warmth: Int = 2,
    val directness: Int = 2,
    val brevity: Int = 2,
) {
    val isNeutral: Boolean get() = formality == 2 && warmth == 2 && directness == 2 && brevity == 2

    companion object {
        const val MIN = 0
        const val MAX = 4
        val Neutral = VoiceTraits()
    }
}

@Serializable
enum class Formality {
    @SerialName("default") DEFAULT,
    @SerialName("formal") FORMAL,
    @SerialName("informal") INFORMAL,
}

@Serializable
enum class VoiceStrength {
    @SerialName("normal") NORMAL,
    /** "Closer to my voice" from the Voice Continuity Mirror. */
    @SerialName("strong") STRONG,
}

@Serializable
data class ProtectedItem(val text: String, val kind: LockKind)

/** A user glossary term that rewrites and translations must respect. */
@Serializable
data class GlossaryItem(
    val term: String,
    /** Keep the term exactly as written, including in translations. */
    val keepAsIs: Boolean = true,
    /** Preferred wording or translation when the term may change. */
    val preferred: String? = null,
)

@Serializable
data class TransformRequest(
    val action: IntentAction,
    val text: String,
    /** ISO 639-1 code, or "auto" to let the service detect it (translation only). */
    val sourceLanguage: String,
    val targetLanguage: String? = null,
    val formality: Formality = Formality.DEFAULT,
    val voice: VoiceTraits? = null,
    val protectedItems: List<ProtectedItem> = emptyList(),
    /** Cultural register id from [ai.intentkey.core.register.CulturalRegisters]. */
    val register: String? = null,
    /** Simplify target, 1 (very simple) to 5 (advanced). */
    val readingLevel: Int? = null,
    val glossary: List<GlossaryItem> = emptyList(),
    /** Phrases the Voice Continuity Mirror flagged as not sounding like the user. */
    val avoidPhrases: List<String> = emptyList(),
    val voiceStrength: VoiceStrength = VoiceStrength.NORMAL,
    /** Keep each script as written in mixed-script text (no silent transliteration). */
    val preserveScripts: Boolean = false,
    /** Name of the tone preset for TONE, shown back in the preview. */
    val toneName: String? = null,
)

@Serializable
enum class Confidence {
    @SerialName("high") HIGH,
    @SerialName("low") LOW,
}

@Serializable
data class QuotaStatus(
    val remaining: Int,
    val limit: Int,
    /** ISO-8601 instant when the allowance resets. */
    val resetsAt: String,
)

/** How the model rendered an anchor in a translation, so it can be checked in the output. */
@Serializable
data class AnchorRendering(val anchor: String, val rendering: String)

/** An Ambiguity Radar finding from the online check. */
@Serializable
data class CloudFinding(val text: String, val reason: String, val suggestion: String? = null)

@Serializable
data class TransformResponse(
    val text: String,
    val detectedSourceLanguage: String? = null,
    val sourceConfidence: Confidence = Confidence.HIGH,
    /** Short notes about uncertainty, e.g. an ambiguous phrase, shown under the preview. */
    val notes: List<String> = emptyList(),
    val quota: QuotaStatus? = null,
    /** Cultural adjustments made for the chosen register, shown separately from wording changes. */
    val culturalNotes: List<String> = emptyList(),
    val anchorRenderings: List<AnchorRendering> = emptyList(),
    /** For CLARITY: phrases that may be misread. [text] is empty for that action. */
    val findings: List<CloudFinding> = emptyList(),
)

@Serializable
data class ApiErrorBody(val error: ApiErrorDetail)

@Serializable
data class ApiErrorDetail(
    val code: String,
    val message: String,
    val maxChars: Int? = null,
    val supportedTargets: List<String>? = null,
    val quota: QuotaStatus? = null,
)

@Serializable
data class InstallResponse(val installId: String, val token: String)

@Serializable
data class ServiceConfig(
    val maxChars: Int,
    val freeDailyActions: Int,
    val plusDailyActions: Int,
    val rewriteLanguages: List<String>,
    val translationPairs: List<List<String>>,
    /** Plain-language processing disclosure maintained server-side with the privacy policy. */
    val processing: ProcessingDisclosure,
    /** Pairs available as unevaluated previews, shown only when the user opts in. */
    val previewPairs: List<List<String>> = emptyList(),
    val zeroTrace: ZeroTraceInfo? = null,
)

@Serializable
data class ProcessingDisclosure(
    val processors: List<String>,
    val retention: String,
    val policyVersion: String,
)

/** The server's public key for sealed (Zero-Trace) requests and what it does and does not cover. */
@Serializable
data class ZeroTraceInfo(val keyId: String, val publicKey: String, val note: String)

@Serializable
data class EntitlementRequest(val productId: String, val purchaseToken: String)

@Serializable
data class EntitlementResponse(val plan: String, val expiresAt: String? = null)

// ---- Usage, feedback ------------------------------------------------------------------------

/** A Plus offer the service shows to a small group of free users, to test pricing. */
@Serializable
data class ProOffer(val variant: String, val productId: String)

/** Today's allowance ("Your AI usage"). */
@Serializable
data class UsageResponse(
    val plan: String,
    val text: QuotaStatus,
    val images: QuotaStatus,
    /** Today's AI budget for this install is used up, even if actions remain. */
    val spendLimitReached: Boolean = false,
    val offer: ProOffer? = null,
)

/** Sent only when the user taps Send; device details only if they leave them included. */
@Serializable
data class FeedbackRequest(
    val rating: Int,
    /** bug, idea, ai_quality, keyboard or other. */
    val category: String,
    val message: String,
    val appVersion: String? = null,
    val androidVersion: String? = null,
    val device: String? = null,
)

/** 👍 or 👎 on an AI result: the feature name and the vote, never the text. */
@Serializable
data class AiRating(val feature: String, val helpful: Boolean)

// ---- Language packs -------------------------------------------------------------------------

@Serializable
data class LanguagePack(
    val language: String,
    val version: Int,
    val kind: String,
    val file: String,
    val bytes: Long,
    val sha256: String,
    val license: String,
)

@Serializable
data class PackManifest(val packs: List<LanguagePack>)

// ---- Organizations (team and education editions) --------------------------------------------

@Serializable
data class OrgPhrase(val title: String, val text: String)

/** An approved tone published by an organization. Applied like a personal tone preset. */
@Serializable
data class ToneGuide(
    val id: String,
    val name: String,
    val description: String = "",
    val traits: VoiceTraits = VoiceTraits.Neutral,
    val register: String? = null,
)

@Serializable
enum class OnlineActionsPolicy {
    @SerialName("allowed") ALLOWED,
    @SerialName("disabled") DISABLED,
}

/**
 * What an organization can configure. It deliberately has no field that could expose a member's
 * typed text, Personal Voice or anchors: administrators manage shared resources, not people.
 */
@Serializable
data class OrgPolicy(
    val phrases: List<OrgPhrase> = emptyList(),
    val toneGuides: List<ToneGuide> = emptyList(),
    /** Empty means no restriction. */
    val allowedLanguages: List<String> = emptyList(),
    val onlineActions: OnlineActionsPolicy = OnlineActionsPolicy.ALLOWED,
    val zeroTraceRequired: Boolean = false,
    /** Informational: where the organization's server-side state is hosted. */
    val dataResidency: String? = null,
)

@Serializable
data class OrgJoinRequest(val joinCode: String)

@Serializable
data class OrgMembership(val orgId: String, val name: String, val policy: OrgPolicy)
