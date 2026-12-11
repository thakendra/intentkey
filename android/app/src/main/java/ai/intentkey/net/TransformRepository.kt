package ai.intentkey.net

import ai.intentkey.core.action.EntitlementRequest
import ai.intentkey.core.action.EntitlementResponse
import ai.intentkey.core.action.OnlineActionsPolicy
import ai.intentkey.core.action.OrgMembership
import ai.intentkey.core.action.QuotaStatus
import ai.intentkey.core.action.ServiceConfig
import ai.intentkey.core.action.TransformRequest
import ai.intentkey.core.action.TransformResponse
import ai.intentkey.core.action.UsageResponse
import ai.intentkey.data.ActionLedgerEntry
import ai.intentkey.data.Plan
import ai.intentkey.data.PrivateDataRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Why an action did not produce a preview. Every case leaves the user's text unchanged. */
sealed interface ActionError {
    data object Offline : ActionError
    data object Timeout : ActionError
    data class Quota(val limit: Int, val resetsAt: String?) : ActionError
    data class UnsupportedRewrite(val language: String) : ActionError
    data class UnsupportedPair(val source: String, val target: String, val alternatives: List<String>) : ActionError
    data class TooLong(val length: Int, val max: Int) : ActionError
    data object NoContext : ActionError
    data object NothingToEdit : ActionError
    data object Declined : ActionError
    data object Service : ActionError
    data object Stale : ActionError
    data object ConsentRequired : ActionError
    data object Paused : ActionError
    data object DemoOnly : ActionError
    data object OrgDisabled : ActionError
    data object ZeroTraceRequired : ActionError
    /** The user prefers on-device processing and this action has no on-device model yet. */
    data object OnDeviceUnavailable : ActionError
    /** Today's generated images are used up (a separate, smaller allowance). */
    data class ImageQuota(val limit: Int, val resetsAt: String?) : ActionError
    /** The server's AI provider hasn't enabled this feature (for example image generation needs billing). */
    data object NotEnabled : ActionError
    /** Zero-Trace covers text edits; Smart Reply and images can't be sealed yet, so they don't run. */
    data object ZeroTraceUnsupported : ActionError
    data object ImageTooLarge : ActionError
    /** Today's AI budget for this install is used up (a cost cap on top of the action count). */
    data object SpendLimit : ActionError
}

sealed interface AssistOutcome<out T> {
    data class Success<T>(val value: T) : AssistOutcome<T>
    data class Failure(val error: ActionError) : AssistOutcome<Nothing>
}

sealed interface TransformOutcome {
    data class Success(val response: TransformResponse) : TransformOutcome
    data class Failure(val error: ActionError) : TransformOutcome
}

fun interface Transformer {
    suspend fun transform(request: TransformRequest): TransformOutcome
}

/**
 * Runs online actions: checks consent, pause and organization policy, obtains the anonymous install
 * token, seals the request in Zero-Trace mode, maps service errors and records a content-free
 * receipt (none at all for Zero-Trace).
 */
class TransformRepository(
    private val api: IntentKeyApi,
    private val privateData: PrivateDataRepository,
    private val isOnline: () -> Boolean,
    private val managed: () -> ai.intentkey.data.ManagedConfig = { ai.intentkey.data.ManagedConfig() },
    private val clock: () -> Long = System::currentTimeMillis,
    /** Counts each online action's outcome by feature for "Your AI usage" (never text). */
    private val onAiResult: (feature: String, ok: Boolean) -> Unit = { _, _ -> },
) : Transformer {

    private val tokenLock = Mutex()

    private val _usage = kotlinx.coroutines.flow.MutableStateFlow<UsageResponse?>(null)
    /** Today's allowance and any Plus offer, as of the last [refreshUsage]. */
    val usage: kotlinx.coroutines.flow.StateFlow<UsageResponse?> = _usage

    override suspend fun transform(request: TransformRequest): TransformOutcome {
        val data = privateData.current
        if (data.cloudConsent == null) return TransformOutcome.Failure(ActionError.ConsentRequired)
        if (data.cloudPaused) return TransformOutcome.Failure(ActionError.Paused)
        val policy = data.org?.policy
        val managedConfig = managed()
        if (policy?.onlineActions == OnlineActionsPolicy.DISABLED || managedConfig.disableOnlineActions) {
            return TransformOutcome.Failure(ActionError.OrgDisabled)
        }
        val zeroTrace = data.zeroTrace || policy?.zeroTraceRequired == true || managedConfig.requireZeroTrace
        if (!isOnline()) return TransformOutcome.Failure(ActionError.Offline)

        val outcome = try {
            val response = withToken { token ->
                if (zeroTrace) {
                    val key = data.serviceConfig?.zeroTrace ?: refreshConfig()?.zeroTrace ?: throw ApiException(0, "zero_trace_unavailable", null)
                    try {
                        api.transformSealed(token, request, key)
                    } catch (error: ApiException) {
                        // The server key may have rotated: refresh it once.
                        if (error.code != "unsealable") throw error
                        val fresh = refreshConfig()?.zeroTrace ?: throw error
                        api.transformSealed(token, request, fresh)
                    }
                } else {
                    api.transform(token, request)
                }
            }
            TransformOutcome.Success(response)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            TransformOutcome.Failure(map(error, request))
        }

        val success = outcome as? TransformOutcome.Success
        val quota = success?.response?.quota ?: ((outcome as? TransformOutcome.Failure)?.error as? ActionError.Quota)?.let {
            QuotaStatus(0, it.limit, it.resetsAt ?: "")
        }
        if (zeroTrace) {
            if (quota != null) privateData.setQuota(quota) // A counter only; Zero-Trace keeps no receipt.
        } else {
            onAiResult(request.action.wireId, success != null)
            privateData.recordAction(
                ActionLedgerEntry(
                    action = request.action.wireId,
                    charactersSent = request.text.length,
                    sourceLanguage = request.sourceLanguage,
                    targetLanguage = request.targetLanguage,
                    atMillis = clock(),
                    succeeded = success != null,
                    voiceTraitsSent = request.voice != null,
                    register = request.register,
                    protectedValues = request.protectedItems.size,
                    glossaryTerms = request.glossary.size,
                ),
                quota,
            )
        }
        return outcome
    }

    /** Fetches limits and the processing disclosure; falls back to the cached copy offline. */
    suspend fun refreshConfig(): ServiceConfig? = try {
        api.config().also { privateData.cacheServiceConfig(it) }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        privateData.current.serviceConfig
    }

    /** Deletes server-side data for this install. Returns false when the server could not be reached. */
    suspend fun deleteServerData(): Boolean {
        val token = privateData.current.installToken ?: return true
        return try {
            api.deleteInstall(token)
            privateData.setInstallToken(null)
            privateData.setPlan(Plan.FREE, null)
            privateData.setOrg(null)
            privateData.recordAudit(ai.intentkey.data.AuditType.SERVER_DATA_DELETED)
            true
        } catch (error: ApiException) {
            if (error.status == 401) {
                privateData.setInstallToken(null)
                true
            } else {
                false
            }
        } catch (_: NetworkException) {
            false
        }
    }

    suspend fun linkPurchase(productId: String, purchaseToken: String): EntitlementResponse? = try {
        withToken { token -> api.linkPurchase(token, EntitlementRequest(productId, purchaseToken)) }
            .also { privateData.setPlan(if (it.plan == "plus") Plan.PLUS else Plan.FREE, it.expiresAt) }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    sealed interface OrgResult {
        data class Joined(val membership: OrgMembership) : OrgResult
        data object InvalidCode : OrgResult
        data object Unreachable : OrgResult
    }

    suspend fun joinOrg(code: String): OrgResult = try {
        val membership = withToken { api.joinOrg(it, code) }
        privateData.setOrg(membership)
        OrgResult.Joined(membership)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: ApiException) {
        if (error.status == 404) OrgResult.InvalidCode else OrgResult.Unreachable
    } catch (_: Exception) {
        OrgResult.Unreachable
    }

    /** Refreshes the cached organization policy; clears it if the membership ended server-side. */
    suspend fun refreshOrg() {
        if (privateData.current.org == null) return
        try {
            privateData.setOrg(withToken { api.orgMembership(it) })
        } catch (error: ApiException) {
            if (error.status == 404) privateData.setOrg(null)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Offline: keep the cached policy.
        }
    }

    suspend fun leaveOrg(): Boolean = try {
        withToken { api.leaveOrg(it) }
        privateData.setOrg(null)
        true
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }

    // ---- Usage and feedback ----------------------------------------------------------------------

    /** Refreshes today's allowance. Only once online features are allowed, so nothing is sent before. */
    suspend fun refreshUsage(): UsageResponse? {
        if (privateData.current.cloudConsent == null || !isOnline()) return _usage.value
        return try {
            withToken { api.usage(it) }.also {
                _usage.value = it
                privateData.setQuota(it.text)
                privateData.setPlan(if (it.plan == "plus") Plan.PLUS else Plan.FREE, privateData.current.planExpiresAt)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            _usage.value
        }
    }

    /** Sends the feedback form. Returns false when it could not be sent (offline, or too many today). */
    suspend fun sendFeedback(body: ai.intentkey.core.action.FeedbackRequest): Boolean = attempt { api.sendFeedback(it, body) }

    /** 👍/👎 on an AI result: the feature and the vote only. */
    suspend fun rateAi(feature: String, helpful: Boolean): Boolean {
        if (privateData.current.cloudConsent == null) return false
        return attempt { api.rateAi(it, ai.intentkey.core.action.AiRating(feature, helpful)) }
    }

    /** Opt-in daily counts (see [ai.intentkey.data.UsageReporter]). */
    suspend fun sendDailyReport(report: ai.intentkey.core.metrics.DailyReport): Boolean = attempt { api.sendDailyReport(it, report) }

    private suspend fun attempt(block: suspend (String) -> Unit): Boolean {
        if (!isOnline()) return false
        return try {
            withToken(block)
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
    }

    /** Runs [block] with the anonymous install token (for theme installs and ratings). */
    suspend fun <T> withInstallToken(block: suspend (String) -> T): T = withToken(block)

    private suspend fun <T> withToken(block: suspend (String) -> T): T {
        val token = ensureToken()
        return try {
            block(token)
        } catch (error: ApiException) {
            if (error.status != 401) throw error
            privateData.setInstallToken(null)
            block(ensureToken())
        }
    }

    private suspend fun ensureToken(): String = tokenLock.withLock {
        privateData.current.installToken ?: api.createInstall().token.also { privateData.setInstallToken(it) }
    }

    // ---- Smart Reply and images -------------------------------------------------------------

    suspend fun reply(request: ai.intentkey.core.action.ReplyRequest): AssistOutcome<ai.intentkey.core.action.ReplyResponse> =
        assist("reply", request.message.length, { it.quota }) { token -> api.reply(token, request) }

    suspend fun askImage(request: ai.intentkey.core.action.ImageAskRequest): AssistOutcome<String> =
        assist("image_ask", request.question.length, { null }) { token -> api.askImage(token, request) }
            .let { if (it is AssistOutcome.Success) AssistOutcome.Success(it.value.answer) else it as AssistOutcome.Failure }

    suspend fun generateImage(request: ai.intentkey.core.action.ImageGenerateRequest): AssistOutcome<ai.intentkey.core.action.ImageGenerateResponse> =
        assist("image_generate", request.prompt.length, { null }) { token -> api.generateImage(token, request) }

    suspend fun compose(request: ai.intentkey.core.action.ComposeRequest): AssistOutcome<ai.intentkey.core.action.ComposeResponse> =
        assist("compose", request.instruction.length, { it.quota }) { token -> api.compose(token, request) }

    suspend fun research(request: ai.intentkey.core.action.ResearchRequest): AssistOutcome<ai.intentkey.core.action.ResearchResponse> =
        assist("research", request.query.length, { it.quota }) { token -> api.research(token, request) }

    suspend fun study(request: ai.intentkey.core.action.StudyRequest, characters: Int): AssistOutcome<ai.intentkey.core.action.StudyResponse> =
        assist("study", characters, { it.quota }) { token -> api.study(token, request) }

    suspend fun ask(request: ai.intentkey.core.action.AskRequest): AssistOutcome<ai.intentkey.core.action.AskResponse> =
        assist("ask", request.messages.sumOf { it.text.length }, { it.quota }) { token -> api.ask(token, request) }

    suspend fun plan(request: ai.intentkey.core.action.PlanRequest): AssistOutcome<ai.intentkey.core.action.PlanResponse> =
        assist("plan", request.text.length, { it.quota }) { token -> api.plan(token, request) }

    suspend fun generateTheme(description: String): AssistOutcome<ai.intentkey.core.theme.ThemeSpec> =
        assist("theme", description.length, { it.quota }) { token -> api.generateTheme(token, ai.intentkey.core.action.ThemeGenerateRequest(description)) }
            .let { if (it is AssistOutcome.Success) AssistOutcome.Success(it.value.theme) else it as AssistOutcome.Failure }

    /** Same rules as text actions: consent, pause, organization, online; content-free receipts. */
    private suspend fun <T> assist(action: String, characters: Int, quotaOf: (T) -> QuotaStatus?, call: suspend (String) -> T): AssistOutcome<T> {
        val data = privateData.current
        if (data.cloudConsent == null) return AssistOutcome.Failure(ActionError.ConsentRequired)
        if (data.cloudPaused) return AssistOutcome.Failure(ActionError.Paused)
        val policy = data.org?.policy
        val managedConfig = managed()
        if (policy?.onlineActions == OnlineActionsPolicy.DISABLED || managedConfig.disableOnlineActions) return AssistOutcome.Failure(ActionError.OrgDisabled)
        if (data.zeroTrace || policy?.zeroTraceRequired == true || managedConfig.requireZeroTrace) return AssistOutcome.Failure(ActionError.ZeroTraceUnsupported)
        if (!isOnline()) return AssistOutcome.Failure(ActionError.Offline)
        val outcome: AssistOutcome<T> = try {
            AssistOutcome.Success(withToken(call))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            AssistOutcome.Failure(mapAssist(error))
        }
        onAiResult(action, outcome is AssistOutcome.Success)
        privateData.recordAction(
            ActionLedgerEntry(
                action = action,
                charactersSent = characters,
                sourceLanguage = "auto",
                targetLanguage = null,
                atMillis = clock(),
                succeeded = outcome is AssistOutcome.Success,
                voiceTraitsSent = false,
                register = null,
                protectedValues = 0,
                glossaryTerms = 0,
            ),
            (outcome as? AssistOutcome.Success)?.value?.let(quotaOf),
        )
        return outcome
    }

    private fun mapAssist(error: Exception): ActionError = when (error) {
        is NetworkException -> if (error.timedOut) ActionError.Timeout else ActionError.Offline
        is ApiException -> when (error.code) {
            "quota_exceeded" -> ActionError.Quota(error.detail?.quota?.limit ?: 0, error.detail?.quota?.resetsAt)
            "spend_limit" -> ActionError.SpendLimit
            "image_quota_exceeded" -> ActionError.ImageQuota(error.detail?.quota?.limit ?: 0, error.detail?.quota?.resetsAt)
            "provider_not_enabled", "not_configured" -> ActionError.NotEnabled
            "text_too_long" -> ActionError.TooLong(0, error.detail?.maxChars ?: 0)
            "image_too_large", "body_too_large" -> ActionError.ImageTooLarge
            "content_declined" -> ActionError.Declined
            "upstream_timeout" -> ActionError.Timeout
            "org_policy" -> ActionError.OrgDisabled
            "zero_trace_required" -> ActionError.ZeroTraceUnsupported
            else -> ActionError.Service
        }
        else -> ActionError.Service
    }

    private fun map(error: Exception, request: TransformRequest): ActionError = when (error) {
        is NetworkException -> if (error.timedOut) ActionError.Timeout else ActionError.Offline
        is ApiException -> when (error.code) {
            "quota_exceeded" -> ActionError.Quota(error.detail?.quota?.limit ?: 0, error.detail?.quota?.resetsAt)
            "spend_limit" -> ActionError.SpendLimit
            "unsupported_language" ->
                if (request.targetLanguage != null) {
                    ActionError.UnsupportedPair(request.sourceLanguage, request.targetLanguage!!, error.detail?.supportedTargets.orEmpty())
                } else {
                    ActionError.UnsupportedRewrite(request.sourceLanguage)
                }
            "text_too_long" -> ActionError.TooLong(request.text.length, error.detail?.maxChars ?: request.text.length)
            "content_declined" -> ActionError.Declined
            "upstream_timeout" -> ActionError.Timeout
            "org_policy" -> ActionError.OrgDisabled
            "zero_trace_required" -> ActionError.ZeroTraceRequired
            else -> ActionError.Service
        }
        else -> ActionError.Service
    }
}

