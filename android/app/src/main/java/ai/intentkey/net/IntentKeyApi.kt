package ai.intentkey.net

import ai.intentkey.core.action.ApiErrorBody
import ai.intentkey.core.action.ApiErrorDetail
import ai.intentkey.core.action.EntitlementRequest
import ai.intentkey.core.action.EntitlementResponse
import ai.intentkey.core.action.InstallResponse
import ai.intentkey.core.action.OrgJoinRequest
import ai.intentkey.core.action.OrgMembership
import ai.intentkey.core.action.PackManifest
import ai.intentkey.core.action.ServiceConfig
import ai.intentkey.core.action.TransformRequest
import ai.intentkey.core.action.TransformResponse
import ai.intentkey.core.action.ZeroTraceInfo
import ai.intentkey.core.zerotrace.SealedEnvelope
import ai.intentkey.core.zerotrace.SealedRequest
import ai.intentkey.core.zerotrace.SealedResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.security.MessageDigest
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** The service returned an error response. */
class ApiException(val status: Int, val code: String, val detail: ApiErrorDetail?) : Exception("$status $code")

/** The request did not complete (offline, DNS failure, timeout). */
class NetworkException(val timedOut: Boolean, cause: IOException) : Exception(cause)

/**
 * HTTP client for the IntentKey API. Requests carry only what each endpoint needs; nothing here
 * logs bodies or headers.
 */
class IntentKeyApi(
    baseUrl: String,
    private val client: OkHttpClient,
    private val json: Json,
) {
    private val base = baseUrl.trimEnd('/')
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    /** Web search, study sets and images can take a minute on the server; text edits keep the short timeouts. */
    private val slowClient by lazy {
        client.newBuilder().readTimeout(90, java.util.concurrent.TimeUnit.SECONDS).callTimeout(120, java.util.concurrent.TimeUnit.SECONDS).build()
    }

    suspend fun config(): ServiceConfig = execute(request("/v1/config").get(), ServiceConfig.serializer())

    suspend fun createInstall(): InstallResponse =
        execute(request("/v1/installs").post(ByteArray(0).toRequestBody(null)), InstallResponse.serializer())

    suspend fun deleteInstall(token: String) {
        execute<Unit>(request("/v1/installs/me", token).delete(), null)
    }

    suspend fun reply(token: String, body: ai.intentkey.core.action.ReplyRequest): ai.intentkey.core.action.ReplyResponse = execute(
        request("/v1/reply", token).post(json.encodeToString(ai.intentkey.core.action.ReplyRequest.serializer(), body).toRequestBody(jsonType)),
        ai.intentkey.core.action.ReplyResponse.serializer(),
    )

    suspend fun askImage(token: String, body: ai.intentkey.core.action.ImageAskRequest): ai.intentkey.core.action.ImageAskResponse = execute(
        request("/v1/images/ask", token).post(json.encodeToString(ai.intentkey.core.action.ImageAskRequest.serializer(), body).toRequestBody(jsonType)),
        ai.intentkey.core.action.ImageAskResponse.serializer(),
    )

    suspend fun generateImage(token: String, body: ai.intentkey.core.action.ImageGenerateRequest): ai.intentkey.core.action.ImageGenerateResponse = execute(
        request("/v1/images/generate", token).post(json.encodeToString(ai.intentkey.core.action.ImageGenerateRequest.serializer(), body).toRequestBody(jsonType)),
        ai.intentkey.core.action.ImageGenerateResponse.serializer(),
        slowClient,
    )

    suspend fun compose(token: String, body: ai.intentkey.core.action.ComposeRequest): ai.intentkey.core.action.ComposeResponse = execute(
        request("/v1/compose", token).post(json.encodeToString(ai.intentkey.core.action.ComposeRequest.serializer(), body).toRequestBody(jsonType)),
        ai.intentkey.core.action.ComposeResponse.serializer(),
    )

    suspend fun research(token: String, body: ai.intentkey.core.action.ResearchRequest): ai.intentkey.core.action.ResearchResponse = execute(
        request("/v1/research", token).post(json.encodeToString(ai.intentkey.core.action.ResearchRequest.serializer(), body).toRequestBody(jsonType)),
        ai.intentkey.core.action.ResearchResponse.serializer(),
        slowClient,
    )

    suspend fun study(token: String, body: ai.intentkey.core.action.StudyRequest): ai.intentkey.core.action.StudyResponse = execute(
        request("/v1/study", token).post(json.encodeToString(ai.intentkey.core.action.StudyRequest.serializer(), body).toRequestBody(jsonType)),
        ai.intentkey.core.action.StudyResponse.serializer(),
        slowClient,
    )

    suspend fun ask(token: String, body: ai.intentkey.core.action.AskRequest): ai.intentkey.core.action.AskResponse = execute(
        request("/v1/ask", token).post(json.encodeToString(ai.intentkey.core.action.AskRequest.serializer(), body).toRequestBody(jsonType)),
        ai.intentkey.core.action.AskResponse.serializer(),
        slowClient,
    )

    suspend fun plan(token: String, body: ai.intentkey.core.action.PlanRequest): ai.intentkey.core.action.PlanResponse = execute(
        request("/v1/plan", token).post(json.encodeToString(ai.intentkey.core.action.PlanRequest.serializer(), body).toRequestBody(jsonType)),
        ai.intentkey.core.action.PlanResponse.serializer(),
        slowClient,
    )

    suspend fun generateTheme(token: String, body: ai.intentkey.core.action.ThemeGenerateRequest): ai.intentkey.core.action.ThemeGenerateResponse = execute(
        request("/v1/themes/generate", token).post(json.encodeToString(ai.intentkey.core.action.ThemeGenerateRequest.serializer(), body).toRequestBody(jsonType)),
        ai.intentkey.core.action.ThemeGenerateResponse.serializer(),
        slowClient,
    )

    suspend fun transform(token: String, body: TransformRequest): TransformResponse = execute(
        request("/v1/transform", token).post(json.encodeToString(TransformRequest.serializer(), body).toRequestBody(jsonType)),
        TransformResponse.serializer(),
    )

    /**
     * Zero-Trace: the request is sealed to the server's published key on top of TLS, and the
     * response comes back sealed with a key only this request knows.
     */
    suspend fun transformSealed(token: String, body: TransformRequest, key: ZeroTraceInfo): TransformResponse {
        val envelope = SealedEnvelope.create(key.publicKey)
        val sealed = envelope.sealRequest(key.keyId, json.encodeToString(TransformRequest.serializer(), body).toByteArray())
        val response = execute(
            request("/v1/transform/sealed", token).post(json.encodeToString(SealedRequest.serializer(), sealed).toRequestBody(jsonType)),
            SealedResponse.serializer(),
        )
        return json.decodeFromString(TransformResponse.serializer(), String(envelope.openResponse(response)))
    }

    suspend fun linkPurchase(token: String, body: EntitlementRequest): EntitlementResponse = execute(
        request("/v1/entitlements/google-play", token)
            .post(json.encodeToString(EntitlementRequest.serializer(), body).toRequestBody(jsonType)),
        EntitlementResponse.serializer(),
    )

    suspend fun entitlement(token: String): EntitlementResponse =
        execute(request("/v1/entitlements/me", token).get(), EntitlementResponse.serializer())

    suspend fun usage(token: String): ai.intentkey.core.action.UsageResponse =
        execute(request("/v1/usage", token).get(), ai.intentkey.core.action.UsageResponse.serializer())

    /** Opt-in daily counts; the service refuses anything but numbers. */
    suspend fun sendDailyReport(token: String, report: ai.intentkey.core.metrics.DailyReport) {
        execute<Unit>(request("/v1/metrics/daily", token).post(json.encodeToString(ai.intentkey.core.metrics.DailyReport.serializer(), report).toRequestBody(jsonType)), null)
    }

    suspend fun sendFeedback(token: String, body: ai.intentkey.core.action.FeedbackRequest) {
        execute<Unit>(request("/v1/feedback", token).post(json.encodeToString(ai.intentkey.core.action.FeedbackRequest.serializer(), body).toRequestBody(jsonType)), null)
    }

    suspend fun rateAi(token: String, body: ai.intentkey.core.action.AiRating) {
        execute<Unit>(request("/v1/feedback/ai", token).post(json.encodeToString(ai.intentkey.core.action.AiRating.serializer(), body).toRequestBody(jsonType)), null)
    }

    suspend fun joinOrg(token: String, joinCode: String): OrgMembership = execute(
        request("/v1/org/join", token).post(json.encodeToString(OrgJoinRequest.serializer(), OrgJoinRequest(joinCode)).toRequestBody(jsonType)),
        OrgMembership.serializer(),
    )

    suspend fun orgMembership(token: String): OrgMembership = execute(request("/v1/org/membership", token).get(), OrgMembership.serializer())

    suspend fun leaveOrg(token: String) {
        execute<Unit>(request("/v1/org/membership", token).delete(), null)
    }

    suspend fun packs(): PackManifest = execute(request("/v1/packs").get(), PackManifest.serializer())

    suspend fun themes(): ai.intentkey.core.theme.ThemeCatalog = execute(request("/v1/themes").get(), ai.intentkey.core.theme.ThemeCatalog.serializer())

    /**
     * Downloads a theme file and checks its SHA-256. Reads at most the validator's size limit, so a
     * misbehaving server can't make the app buffer an arbitrarily large file.
     */
    suspend fun downloadTheme(token: String, file: String, sha256: String): ByteArray {
        val response = try {
            client.newCall(request("/v1/themes/files/$file", token).get().build()).await()
        } catch (error: IOException) {
            throw NetworkException(timedOut = error is InterruptedIOException, cause = error)
        }
        return withContext(Dispatchers.IO) {
            response.use {
                if (!it.isSuccessful) throw ApiException(it.code, if (it.code == 402) "premium_unavailable" else "http_${it.code}", null)
                val limit = ai.intentkey.core.theme.ThemeValidator.MAX_BYTES
                val bytes = it.body!!.byteStream().use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8 * 1024)
                    while (out.size() <= limit) {
                        val read = input.read(buffer, 0, minOf(buffer.size, limit + 1 - out.size()))
                        if (read < 0) break
                        out.write(buffer, 0, read)
                    }
                    out.toByteArray()
                }
                if (bytes.size > limit) throw ApiException(0, "too_large", null)
                val actual = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { b -> "%02x".format(b) }
                if (actual != sha256) throw ApiException(0, "checksum_mismatch", null)
                bytes
            }
        }
    }

    suspend fun rateTheme(token: String, themeId: String, stars: Int): ThemeRatingResult = execute(
        request("/v1/themes/$themeId/rating", token).post("""{"stars":$stars}""".toRequestBody(jsonType)),
        ThemeRatingResult.serializer(),
    )

    /** Downloads a pack to [target] and verifies its SHA-256. The partial file is removed on failure. */
    suspend fun downloadPack(file: String, sha256: String, target: File) {
        val response = try {
            client.newCall(request("/v1/packs/files/$file").get().build()).await()
        } catch (error: IOException) {
            throw NetworkException(timedOut = error is InterruptedIOException, cause = error)
        }
        withContext(Dispatchers.IO) {
            response.use {
                if (!it.isSuccessful) throw ApiException(it.code, "http_${it.code}", null)
                val digest = MessageDigest.getInstance("SHA-256")
                val partial = File(target.parentFile, target.name + ".part")
                try {
                    it.body!!.byteStream().use { input ->
                        partial.outputStream().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                digest.update(buffer, 0, read)
                                output.write(buffer, 0, read)
                            }
                        }
                    }
                    val actual = digest.digest().joinToString("") { b -> "%02x".format(b) }
                    if (actual != sha256) throw ApiException(0, "checksum_mismatch", null)
                    if (!partial.renameTo(target)) throw IOException("Could not store pack")
                } finally {
                    partial.delete()
                }
            }
        }
    }

    private fun request(path: String, token: String? = null): Request.Builder {
        val builder = Request.Builder().url(base + path).header("Accept", "application/json")
        if (token != null) builder.header("Authorization", "Bearer $token")
        return builder
    }

    private suspend fun <T> execute(builder: Request.Builder, serializer: KSerializer<T>?, http: OkHttpClient = client): T {
        val response = try {
            http.newCall(builder.build()).await()
        } catch (error: IOException) {
            throw NetworkException(timedOut = error is InterruptedIOException, cause = error)
        }
        // The body is read from the socket, so never on the caller's (often the main) thread.
        val text = try {
            withContext(Dispatchers.IO) { response.use { it.body?.string().orEmpty() } }
        } catch (error: IOException) {
            throw NetworkException(timedOut = error is InterruptedIOException, cause = error)
        }
        response.let {
            if (!it.isSuccessful) {
                val detail = runCatching { json.decodeFromString(ApiErrorBody.serializer(), text).error }.getOrNull()
                throw ApiException(it.code, detail?.code ?: "http_${it.code}", detail)
            }
            @Suppress("UNCHECKED_CAST")
            return if (serializer == null) Unit as T else json.decodeFromString(serializer, text)
        }
    }

    private suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (!continuation.isCancelled) continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                continuation.resume(response) { _, value, _ -> value.close() }
            }
        })
    }
}

@kotlinx.serialization.Serializable
data class ThemeRatingResult(val ratingAverage: Double, val ratingCount: Int)
