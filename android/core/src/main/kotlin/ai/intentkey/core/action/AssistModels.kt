package ai.intentkey.core.action

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Smart Reply tones; MIRROR matches the sender's language mix, script and tone. */
@Serializable
enum class ReplyTone {
    @SerialName("mirror") MIRROR,
    @SerialName("friendly") FRIENDLY,
    @SerialName("formal") FORMAL,
    @SerialName("professional") PROFESSIONAL,
    @SerialName("short") SHORT,
    @SerialName("funny") FUNNY,
}

@Serializable
enum class Relationship {
    @SerialName("friend") FRIEND,
    @SerialName("family") FAMILY,
    @SerialName("colleague") COLLEAGUE,
    @SerialName("boss") BOSS,
    @SerialName("customer") CUSTOMER,
    @SerialName("elder") ELDER,
}

@Serializable
enum class ReplyGoal {
    @SerialName("accept") ACCEPT,
    @SerialName("decline") DECLINE,
    @SerialName("ask_time") ASK_TIME,
    @SerialName("apologize") APOLOGIZE,
    @SerialName("thank") THANK,
    @SerialName("ask_details") ASK_DETAILS,
}

@Serializable
data class ReplyRequest(
    /** The message received (copied); empty when the user only typed what they want to say. */
    val message: String = "",
    /** What the user typed so far: their own words for the reply, to finish and polish. */
    val draft: String? = null,
    val tone: ReplyTone = ReplyTone.MIRROR,
    /** "auto" mirrors the incoming message. */
    val language: String = "auto",
    /** "Latn" or "Deva"; null keeps the message's script. */
    val script: String? = null,
    val relationship: Relationship? = null,
    val goal: ReplyGoal? = null,
    val register: String? = null,
)

@Serializable
data class ReplyResponse(val variants: List<String>, val detectedLanguage: String = "", val quota: QuotaStatus? = null)

@Serializable
data class ImageAskRequest(
    /** Base64 of the image bytes. */
    val image: String,
    val mimeType: String,
    val question: String,
    val answerLanguage: String = "auto",
)

@Serializable
data class ImageAskResponse(val answer: String, val quota: QuotaStatus? = null)

/** Image Studio templates; the server turns each into a scene. Greeting text is overlaid on the phone. */
@Serializable
enum class ImageTemplate {
    @SerialName("dashain") DASHAIN,
    @SerialName("tihar") TIHAR,
    @SerialName("holi") HOLI,
    @SerialName("teej") TEEJ,
    @SerialName("new_year") NEW_YEAR,
    @SerialName("birthday") BIRTHDAY,
    @SerialName("wedding") WEDDING,
    @SerialName("thank_you") THANK_YOU,
    @SerialName("christmas") CHRISTMAS,
    @SerialName("eid") EID,
    @SerialName("diwali") DIWALI,
    @SerialName("product") PRODUCT,
    @SerialName("custom") CUSTOM,
}

@Serializable
enum class ImageStyle {
    @SerialName("festive") FESTIVE,
    @SerialName("illustration") ILLUSTRATION,
    @SerialName("watercolor") WATERCOLOR,
    @SerialName("photo") PHOTO,
    @SerialName("minimal") MINIMAL,
}

@Serializable
data class ImageGenerateRequest(
    val template: ImageTemplate,
    val prompt: String = "",
    val style: ImageStyle = ImageStyle.FESTIVE,
    /** "1:1", "4:5", "9:16" or "16:9". */
    val aspect: String = "1:1",
)

@Serializable
data class ImageGenerateResponse(val mimeType: String, val image: String, val aiGenerated: Boolean = true, val quota: QuotaStatus? = null)

/** Write for me: what kind of text to write from the user's short instruction. */
@Serializable
enum class ComposeKind {
    @SerialName("message") MESSAGE,
    @SerialName("email") EMAIL,
    @SerialName("leave") LEAVE,
    @SerialName("application") APPLICATION,
    @SerialName("follow_up") FOLLOW_UP,
    @SerialName("apology") APOLOGY,
    @SerialName("thanks") THANKS,
    @SerialName("quotation") QUOTATION,
}

@Serializable
data class ComposeRequest(
    val instruction: String,
    val kind: ComposeKind = ComposeKind.MESSAGE,
    val language: String = "auto",
    /** "Latn", "Deva", "Beng" or "Arab"; null follows the instruction. */
    val script: String? = null,
    val register: String? = null,
)

@Serializable
data class ComposeResponse(val subject: String = "", val body: String, val quota: QuotaStatus? = null)

@Serializable
data class ResearchRequest(val query: String, val language: String = "auto")

@Serializable
data class ResearchSource(val title: String, val url: String)

@Serializable
data class ResearchResponse(val answer: String, val sources: List<ResearchSource> = emptyList(), val quota: QuotaStatus? = null)

@Serializable
enum class StudyMode {
    @SerialName("summary") SUMMARY,
    @SerialName("explain") EXPLAIN,
    @SerialName("key_points") KEY_POINTS,
    @SerialName("quiz") QUIZ,
    @SerialName("flashcards") FLASHCARDS,
}

@Serializable
enum class StudyLevel {
    @SerialName("school") SCHOOL,
    @SerialName("college") COLLEGE,
    @SerialName("general") GENERAL,
}

@Serializable
data class StudyRequest(
    val mode: StudyMode,
    val text: String? = null,
    /** Base64 of a page photo (PNG, JPEG, WebP) or a PDF. */
    val file: String? = null,
    val mimeType: String? = null,
    val language: String = "auto",
    val level: StudyLevel = StudyLevel.GENERAL,
)

@Serializable
data class StudyQuestion(val question: String, val options: List<String>, val answer: Int, val explanation: String = "")

@Serializable
data class StudyCard(val front: String, val back: String)

@Serializable
data class StudyResponse(
    val title: String = "",
    val text: String = "",
    val questions: List<StudyQuestion> = emptyList(),
    val cards: List<StudyCard> = emptyList(),
    val quota: QuotaStatus? = null,
)

/** How the assistant should treat the latest message. */
@Serializable
enum class AskMode {
    @SerialName("chat") CHAT,
    @SerialName("explain") EXPLAIN,
    @SerialName("summarize") SUMMARIZE,
    @SerialName("complete") COMPLETE,
    @SerialName("decide") DECIDE,
}

@Serializable
data class ChatMessage(val role: String, val text: String) {
    companion object {
        const val USER = "user"
        const val ASSISTANT = "assistant"
    }
}

/** One of the user's own planner tasks, shared with the assistant (title and time only, never notes). */
@Serializable
data class ScheduleItem(val title: String, val date: String, val time: String? = null, val done: Boolean = false)

@Serializable
data class AskRequest(
    val messages: List<ChatMessage>,
    val mode: AskMode = AskMode.CHAT,
    val language: String = "auto",
    val today: String? = null,
    val schedule: List<ScheduleItem> = emptyList(),
)

/** A task suggested by the planner or the assistant; added only when the user taps Add. */
@Serializable
data class PlannedTask(
    val title: String,
    val date: String? = null,
    val time: String? = null,
    val notes: String = "",
    val category: String = "personal",
)

@Serializable
data class AskResponse(val answer: String, val tasks: List<PlannedTask> = emptyList(), val quota: QuotaStatus? = null)

@Serializable
data class PlanRequest(val text: String, val today: String, val language: String = "auto")

@Serializable
data class PlanResponse(val summary: String = "", val tasks: List<PlannedTask> = emptyList(), val quota: QuotaStatus? = null)

@Serializable
data class ThemeGenerateRequest(val description: String)

@Serializable
data class ThemeGenerateResponse(val theme: ai.intentkey.core.theme.ThemeSpec, val quota: QuotaStatus? = null)
