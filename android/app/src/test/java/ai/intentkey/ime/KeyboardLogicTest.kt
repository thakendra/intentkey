package ai.intentkey.ime

import ai.intentkey.core.action.GlossaryItem
import ai.intentkey.core.action.IntentAction
import ai.intentkey.core.action.TransformRequest
import ai.intentkey.core.action.TransformResponse
import ai.intentkey.core.layout.KeyboardLayouts
import ai.intentkey.core.lock.LockKind
import ai.intentkey.core.lock.LockSettings
import ai.intentkey.core.policy.FieldCapabilities
import ai.intentkey.core.policy.FieldPolicy
import ai.intentkey.core.predict.CostModel
import ai.intentkey.core.predict.SuggestionEngine
import ai.intentkey.core.predict.WordDictionary
import ai.intentkey.core.register.CulturalRegister
import ai.intentkey.core.shortcuts.Phrase
import ai.intentkey.core.snapshot.IntentSnapshot
import ai.intentkey.core.voice.VoiceProfile
import ai.intentkey.data.ParkedDraft
import ai.intentkey.data.TonePreset
import ai.intentkey.data.TranslationPrefs
import ai.intentkey.net.ActionError
import ai.intentkey.net.TransformOutcome
import ai.intentkey.net.Transformer
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import java.io.File
import java.time.LocalDate
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private val engine: SuggestionEngine by lazy {
    val dictionary = File("src/main/assets/dict/en.tsv").useLines { WordDictionary.parse(it) }
    SuggestionEngine(dictionary, CostModel(KeyboardLayouts.letterRows("en")))
}

class InputControllerTest {

    private class Listener : InputController.Listener {
        val kept = ArrayList<String>()
        override fun onShiftChanged(state: ShiftState) = Unit
        override fun onContextChanged() = Unit
        override fun onWordKept(word: String) { kept += word }
        override fun onUserActivity() = Unit
    }

    private fun controller(editor: FakeEditor, prefs: TypingPrefs = TypingPrefs(), locale: Locale = Locale.ENGLISH): Pair<InputController, Listener> {
        val listener = Listener()
        val controller = InputController({ prefs }, listener, clock = { 0L })
        controller.editor = editor
        controller.locale = locale
        controller.suggest = { engine.suggest(it, emptySet(), allowAutocorrect = true) }
        controller.startInput(FieldPolicy.evaluate(FieldPolicy.TYPE_CLASS_TEXT, 0), false, 0, false, editor.selectionStart, editor.selectionEnd)
        return controller to listener
    }

    private fun InputController.type(text: String) = text.forEach { if (it == ' ') onSpace() else onText(it.toString()) }

    @Test
    fun `types, auto-capitalizes and autocorrects`() {
        val editor = FakeEditor()
        val (input, _) = controller(editor)
        input.type("teh cat ")
        assertEquals("The cat ", editor.toString())
    }

    @Test
    fun `delete right after a correction restores and protects the word`() {
        val editor = FakeEditor()
        val (input, listener) = controller(editor)
        input.type("hi teh ")
        assertEquals("Hi the ", editor.toString())
        input.onDelete()
        assertEquals("Hi teh", editor.toString())
        assertEquals(listOf("teh"), listener.kept)
        input.onSpace()
        assertEquals("Hi teh ", editor.toString(), "a word the user kept is not corrected again")
    }

    @Test
    fun `deletes whole emoji and composing graphemes`() {
        val editor = FakeEditor("ok 👍🏽")
        val (input, _) = controller(editor)
        input.onDelete()
        assertEquals("ok ", editor.toString())
    }

    @Test
    fun `capitalized words mid-sentence are not autocorrected`() {
        val editor = FakeEditor("I met ", capsAtStart = false)
        val (input, _) = controller(editor)
        input.onShiftTap()
        input.type("Zorvath ")
        assertEquals("I met Zorvath ", editor.toString())
    }

    @Test
    fun `french spacing adds a narrow no-break space before question marks`() {
        val editor = FakeEditor()
        val (input, _) = controller(editor, TypingPrefs(autocorrect = false, autoCapitalize = false), Locale.FRENCH)
        input.type("ça va")
        input.onText("?")
        assertEquals("ça va ?", editor.toString())
    }

    @Test
    fun `host edits drop word state instead of guessing`() {
        val editor = FakeEditor()
        val (input, _) = controller(editor, TypingPrefs(autoCapitalize = false))
        input.type("hel")
        editor.hostReplace("something else")
        input.onSelectionUpdate(14, 14, -1, -1)
        input.type("x")
        assertEquals("something elsex", editor.toString())
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ActionControllerTest {

    private class Env(override var editor: Editor?, private val transformer: Transformer) : ActionController.Environment {
        var selectionOverride: Pair<Int, Int>? = null
        override val capabilities: FieldCapabilities = FieldPolicy.evaluate(FieldPolicy.TYPE_CLASS_TEXT, 0)
        override val selection: Pair<Int, Int>
            get() = selectionOverride ?: (editor as FakeEditor).let { it.selectionStart to it.selectionEnd }
        override val activeLanguage = "en"
        override val lockSettings = LockSettings()
        override var voiceProfile: VoiceProfile? = null
        override val sessionRegister: String? = null
        override val glossary = listOf(GlossaryItem("IntentKey"))
        override val maxChars = 1500
        override var hasConsent = true
        override val onlineAllowed get() = hasConsent
        override val zeroTrace = false
        override var preferOnDevice = false
        override val translation = TranslationPrefs()
        override val simplifyLevel = 2
        override val preserveScripts = true
        override val preserveLoanwords = true
        override val isPracticeField = false
        override val packageName = "com.example.chat"
        override val appLabel = "Chat"
        val snapshots = ArrayList<IntentSnapshot>()
        val shared = ArrayList<String>()
        override fun transformer() = transformer
        /** Actions a fake Gemini Nano can run, and what it returns (null = it declines). */
        var nano: Map<IntentAction, String?> = emptyMap()
        override fun onDeviceEngine(action: IntentAction, language: String) = when {
            action in nano -> OnDeviceEngine.GEMINI_NANO
            action == IntentAction.FIX && language == "en" -> OnDeviceEngine.RULES
            else -> null
        }
        override suspend fun localTransform(kind: OnDeviceEngine, action: IntentAction, text: String, language: String) = when (kind) {
            OnDeviceEngine.GEMINI_NANO -> nano[action]
            OnDeviceEngine.RULES -> if (action == IntentAction.FIX) ai.intentkey.core.local.LocalFixer(engine).fix(text) else null
        }
        override fun supportsRewrite(language: String) = language == "en" || language == "es"
        override fun translationSources() = listOf("en", "es")
        override fun translationTargets(source: String) = if (source == "en") listOf("es") else listOf("en")
        override fun previewTargets(source: String) = emptySet<String>()
        override fun registersFor(language: String) = emptyList<CulturalRegister>()
        override fun saveTranslation(prefs: TranslationPrefs) = Unit
        override fun saveSimplifyLevel(level: Int) = Unit
        override fun tonePresets() = emptyList<TonePreset>()
        override fun profiles() = emptyList<VoiceProfile>()
        override fun saveAppStyle(key: String, label: String, profileId: String?, registerId: String?) = Unit
        override fun phrases() = emptyList<Phrase>()
        override fun orgPhrases() = null to emptyList<Phrase>()
        override fun parkedDrafts() = emptyList<ParkedDraft>()
        override fun park(text: String) = Unit
        override fun deleteParked(id: String) = Unit
        override fun insertAtCursor(text: String) { (editor as FakeEditor).commitText(text) }
        override fun saveSnapshot(snapshot: IntentSnapshot) { snapshots.add(0, snapshot) }
        override fun snapshots() = snapshots
        override fun deleteSnapshot(id: String) { snapshots.removeAll { it.id == id } }
        override fun textHistory() = Triple<String?, List<ai.intentkey.core.history.TextVersion>, Boolean>(null, emptyList(), false)
        override fun restoreVersion(id: Long) = false
        override fun imagePaths() = emptyList<String>()
        override fun insertImage(path: String) = false
        var replies: (ai.intentkey.core.action.ReplyRequest) -> ai.intentkey.net.AssistOutcome<ai.intentkey.core.action.ReplyResponse> =
            { ai.intentkey.net.AssistOutcome.Success(ai.intentkey.core.action.ReplyResponse(listOf("Huncha dai!", "Aauchu.", "Bholi bhetaula."))) }
        val replyRequests = ArrayList<ai.intentkey.core.action.ReplyRequest>()
        override suspend fun reply(request: ai.intentkey.core.action.ReplyRequest) = replies(request).also { replyRequests += request }
        val composeRequests = ArrayList<ai.intentkey.core.action.ComposeRequest>()
        override suspend fun compose(request: ai.intentkey.core.action.ComposeRequest): ai.intentkey.net.AssistOutcome<ai.intentkey.core.action.ComposeResponse> {
            composeRequests += request
            return ai.intentkey.net.AssistOutcome.Success(ai.intentkey.core.action.ComposeResponse(subject = "Leave request", body = "Dear Sir,\n\nI request leave for tomorrow."))
        }
        var researchOutcome: ai.intentkey.net.AssistOutcome<ai.intentkey.core.action.ResearchResponse> = ai.intentkey.net.AssistOutcome.Success(
            ai.intentkey.core.action.ResearchResponse("Kathmandu is the capital.", listOf(ai.intentkey.core.action.ResearchSource("example.com", "https://example.com/"))),
        )
        val researchRequests = ArrayList<ai.intentkey.core.action.ResearchRequest>()
        override suspend fun research(request: ai.intentkey.core.action.ResearchRequest) = researchOutcome.also { researchRequests += request }
        val clips = ClipboardHistory(clock = { 1_000L })
        val pins = ArrayList<ai.intentkey.data.PinnedClip>()
        override fun clipboard() = Triple(clips.recent(), pins.toList(), true)
        override suspend fun pinClip(text: String) { pins += ai.intentkey.data.PinnedClip("p${pins.size}", text, 0) }
        override suspend fun unpinClip(id: String) { pins.removeAll { it.id == id } }
        override fun forgetClip(id: Long) = clips.remove(id)
        override fun clearClips() = clips.clear()
        override fun insertVerbatim(text: String) { (editor as FakeEditor).commitText(text) }
        val askRequests = ArrayList<ai.intentkey.core.action.AskRequest>()
        override suspend fun ask(request: ai.intentkey.core.action.AskRequest): ai.intentkey.net.AssistOutcome<ai.intentkey.core.action.AskResponse> {
            askRequests += request
            val answer = if (request.mode == ai.intentkey.core.action.AskMode.COMPLETE) "see you there." else "Answer to: " + request.messages.last().text
            return ai.intentkey.net.AssistOutcome.Success(ai.intentkey.core.action.AskResponse(answer))
        }
        override suspend fun plan(request: ai.intentkey.core.action.PlanRequest) = ai.intentkey.net.AssistOutcome.Success(
            ai.intentkey.core.action.PlanResponse(tasks = listOf(ai.intentkey.core.action.PlannedTask("Call Ram", "2026-10-21", "15:00"), ai.intentkey.core.action.PlannedTask("Buy milk"))),
        )
        val addedTasks = ArrayList<ai.intentkey.core.action.PlannedTask>()
        override suspend fun addTasks(tasks: List<ai.intentkey.core.action.PlannedTask>) { addedTasks += tasks }
        override fun schedule() = listOf(ai.intentkey.core.action.ScheduleItem("Gym", "2026-10-21", "07:30"))
        var clip: String? = null
        override fun recentClip() = clip
        val assistantPrompts = ArrayList<String>()
        override fun openAssistant(prompt: String) { assistantPrompts += prompt }
        val ratings = ArrayList<Pair<String, Boolean>>()
        override fun rateAi(feature: String, helpful: Boolean) { ratings += feature to helpful }
        val opened = ArrayList<String>()
        override fun openUrl(url: String) { opened += url }
        override fun setSessionProfile(id: String?) = Unit
        override fun isCommonWord(word: String, language: String) = engine.let { null }
        override fun commitPendingWord() = Unit
        override fun noteExternalEdit(newCursor: Int) = Unit
        override fun copyToClipboard(text: String) = Unit
        override fun share(text: String) { shared += text }
        override fun actionLabel(action: IntentAction) = action.wireId
        override fun today(): LocalDate = LocalDate.of(2026, 10, 20)
        override fun now() = 1_000L
        override fun locale(): Locale = Locale.ENGLISH
    }

    private class Recorder(var reply: (TransformRequest) -> TransformOutcome) : Transformer {
        val requests = ArrayList<TransformRequest>()
        override suspend fun transform(request: TransformRequest): TransformOutcome {
            requests += request
            return reply(request)
        }
    }

    private fun success(text: String) = TransformOutcome.Success(TransformResponse(text = text, detectedSourceLanguage = "en"))

    private fun setup(text: String, reply: (TransformRequest) -> TransformOutcome): Triple<TestScope, ActionController, Pair<Env, Recorder>> {
        val scope = TestScope(StandardTestDispatcher())
        val recorder = Recorder(reply)
        val env = Env(FakeEditor(text), recorder)
        return Triple(scope, ActionController(scope, env), env to recorder)
    }

    @Test
    fun `insert replaces only the sentence, saves a snapshot, and undo restores it`() {
        val (scope, actions, pair) = setup("Hi team. can u send it") { success("Can you send it?") }
        val (env, _) = pair
        actions.onActionTapped(IntentAction.FIX)
        scope.advanceUntilIdle()
        assertIs<Panel.Preview>(actions.state.value.panel)
        actions.onInsert()
        assertEquals("Hi team. Can you send it?", env.editor.toString())
        assertEquals("can u send it", env.snapshots.single().original)
        actions.onUndoInsert()
        assertEquals("Hi team. can u send it", env.editor.toString())
        assertTrue(env.snapshots.isEmpty(), "an undone insert leaves no recovery entry")
    }

    @Test
    fun `insert replaces the sentence even when the host left a composing region at the cursor`() {
        // Seen in Google Messages: cursor mid-word, an empty composing span the keyboard didn't create.
        val (scope, actions, pair) = setup("by friday? i dont need the slides") { success("I don't need the slides.") }
        val editor = pair.first.editor as FakeEditor
        editor.setSelection(30, 30) // "sli|des"
        editor.hostComposingRegion(30, 30)
        actions.onActionTapped(IntentAction.FIX)
        scope.advanceUntilIdle()
        actions.onInsert()
        assertEquals("by friday? I don't need the slides.", editor.toString())
        actions.onUndoInsert()
        assertEquals("by friday? i dont need the slides", editor.toString())
    }

    @Test
    fun `a stale field is never overwritten`() {
        val (scope, actions, pair) = setup("can u send it") { success("Can you send it?") }
        val (env, _) = pair
        actions.onActionTapped(IntentAction.FIX)
        scope.advanceUntilIdle()
        (env.editor as FakeEditor).hostReplace("can u send it now please")
        actions.onInsert()
        assertEquals("can u send it now please", env.editor.toString())
        val failure = assertIs<Panel.Failure>(actions.state.value.panel)
        assertEquals(ActionError.Stale, failure.error)
        assertEquals("Can you send it?", failure.copyText)
    }

    @Test
    fun `pinned anchors are sent and a dropped anchor blocks one-tap insert`() {
        val (scope, actions, pair) = setup("I will send the deck") { success("I'll send the deck.") }
        val (env, recorder) = pair
        actions.onOpenAnchors()
        val editor = assertIs<Panel.AnchorEditor>(actions.state.value.panel)
        actions.onToggleAnchorToken(editor.tokens.indexOfFirst { it.text == "I" })
        actions.onToggleAnchorToken(editor.tokens.indexOfFirst { it.text == "will" })
        actions.onSaveAnchors()
        assertEquals(1, actions.state.value.anchorCount)
        actions.onActionTapped(IntentAction.FIX)
        scope.advanceUntilIdle()
        val request = recorder.requests.single()
        assertTrue(request.protectedItems.any { it.kind == LockKind.ANCHOR && it.text == "I will" })
        assertEquals(listOf("IntentKey"), request.glossary.map { it.term })
        val preview = assertIs<Panel.Preview>(actions.state.value.panel)
        assertTrue(preview.lock.requiresConfirmation)
        actions.onInsert()
        assertTrue(assertIs<Panel.Preview>(actions.state.value.panel).confirmingInsert)
        assertEquals("I will send the deck", env.editor.toString())
        actions.onInsert()
        assertEquals("I'll send the deck.", env.editor.toString())
    }

    @Test
    fun `on-device fix sends nothing and unavailable actions ask before going online`() {
        val (scope, actions, pair) = setup("i dont need it") { success("unused") }
        val (env, recorder) = pair
        env.preferOnDevice = true
        actions.onActionTapped(IntentAction.FIX)
        scope.advanceUntilIdle()
        val preview = assertIs<Panel.Preview>(actions.state.value.panel)
        assertEquals("I don't need it.", preview.proposed)
        assertTrue(preview.receipt.onDevice)
        assertTrue(recorder.requests.isEmpty())

        actions.onActionTapped(IntentAction.SHORTEN)
        scope.advanceUntilIdle()
        assertEquals(ActionError.OnDeviceUnavailable, assertIs<Panel.Failure>(actions.state.value.panel).error)
        assertTrue(recorder.requests.isEmpty(), "never a silent fallback to online")
        actions.onUseOnline()
        scope.advanceUntilIdle()
        assertEquals(IntentAction.SHORTEN, recorder.requests.single().action)
    }

    @Test
    fun `gemini nano runs without consent, sends nothing, and still goes through meaning lock`() {
        val (scope, actions, pair) = setup("i dont think we should ship it today") { success("unused") }
        val (env, recorder) = pair
        env.hasConsent = false
        env.nano = mapOf(IntentAction.SHORTEN to "We shouldn't ship today.")
        actions.onActionTapped(IntentAction.SHORTEN)
        scope.advanceUntilIdle()
        val preview = assertIs<Panel.Preview>(actions.state.value.panel)
        assertEquals(OnDeviceEngine.GEMINI_NANO, preview.receipt.engine)
        assertTrue(preview.receipt.onDevice)
        assertTrue(recorder.requests.isEmpty())
        assertTrue(preview.lock.checks.isNotEmpty(), "on-device results are verified like online ones")
    }

    @Test
    fun `when gemini nano declines, going online asks for consent once and then stays online`() {
        val (scope, actions, pair) = setup("can u send it") { success("Can you send it?") }
        val (env, recorder) = pair
        env.hasConsent = false
        env.nano = mapOf(IntentAction.SHORTEN to null)
        actions.onActionTapped(IntentAction.SHORTEN)
        scope.advanceUntilIdle()
        assertEquals(ActionError.OnDeviceUnavailable, assertIs<Panel.Failure>(actions.state.value.panel).error)
        actions.onUseOnline()
        assertIs<Panel.Consent>(actions.state.value.panel)
        env.hasConsent = true
        actions.onConsentGranted(IntentAction.SHORTEN)
        scope.advanceUntilIdle()
        assertEquals(IntentAction.SHORTEN, recorder.requests.single().action)
        assertIs<Panel.Preview>(actions.state.value.panel)
    }

    @Test
    fun `smart reply asks consent first, then inserts the picked reply at the cursor`() {
        val (scope, actions, pair) = setup("") { success("unused") }
        val (env, _) = pair
        env.hasConsent = false
        actions.onSmartReply("Dai bholi meeting ma aaunu huncha?")
        assertIs<Panel.Consent>(actions.state.value.panel)
        assertTrue(env.replyRequests.isEmpty(), "nothing is sent before consent")
        env.hasConsent = true
        actions.onConsentGranted(IntentAction.CLARIFY)
        scope.advanceUntilIdle()
        val panel = assertIs<Panel.Reply>(actions.state.value.panel)
        assertEquals(3, panel.variants.size)
        assertEquals(ai.intentkey.core.action.ReplyTone.MIRROR, env.replyRequests.single().tone)

        actions.onReplyTone(ai.intentkey.core.action.ReplyTone.FORMAL)
        actions.onReplyRelationship(ai.intentkey.core.action.Relationship.ELDER)
        scope.advanceUntilIdle()
        assertEquals(ai.intentkey.core.action.Relationship.ELDER, env.replyRequests.last().relationship)
        assertEquals(ai.intentkey.core.action.ReplyTone.FORMAL, env.replyRequests.last().tone)

        actions.onInsertReply(0)
        assertEquals("Huncha dai!", env.editor.toString())
        assertEquals(Notice.REPLY_INSERTED, actions.state.value.notice)
    }

    @Test
    fun `smart reply turns typed words into a reply that replaces them, alone or with a copied message`() {
        val (scope, actions, pair) = setup("cant come sick") { success("unused") }
        val (env, _) = pair
        actions.onSmartReply(null)
        scope.advanceUntilIdle()
        val panel = assertIs<Panel.Reply>(actions.state.value.panel)
        assertEquals("cant come sick", panel.draft)
        assertEquals("cant come sick", env.replyRequests.single().draft)
        assertEquals("", env.replyRequests.single().message)
        actions.onInsertReply(0)
        assertEquals("Huncha dai!", env.editor.toString(), "the reply replaces the typed words")
        actions.onUndoInsert()
        assertEquals("cant come sick", env.editor.toString())

        actions.onSmartReply("Are you coming to the party?")
        scope.advanceUntilIdle()
        assertEquals("Are you coming to the party?" to "cant come sick", env.replyRequests.last().let { it.message to it.draft })
    }

    @Test
    fun `smart reply without a copied message explains how, and errors can be retried`() {
        val (scope, actions, pair) = setup("") { success("unused") }
        val (env, _) = pair
        actions.onSmartReply(null)
        assertTrue(assertIs<Panel.Reply>(actions.state.value.panel).needsMessage)
        assertTrue(env.replyRequests.isEmpty())

        env.replies = { ai.intentkey.net.AssistOutcome.Failure(ActionError.Offline) }
        actions.onSmartReply("ok?")
        scope.advanceUntilIdle()
        assertEquals(ActionError.Offline, assertIs<Panel.Reply>(actions.state.value.panel).error)
        env.replies = { ai.intentkey.net.AssistOutcome.Success(ai.intentkey.core.action.ReplyResponse(listOf("Yes!"))) }
        actions.onRetryReply()
        scope.advanceUntilIdle()
        assertEquals(listOf("Yes!"), assertIs<Panel.Reply>(actions.state.value.panel).variants)
    }

    @Test
    fun `write for me replaces the typed instruction with the draft, and undo brings it back`() {
        val (scope, actions, pair) = setup("Hi sir\nleave letter bholi bimar chu") { success("unused") }
        val (env, _) = pair
        actions.onWriteForMe()
        scope.advanceUntilIdle()
        val panel = assertIs<Panel.Write>(actions.state.value.panel)
        assertEquals("leave letter bholi bimar chu", env.composeRequests.single().instruction, "only the paragraph before the cursor is sent")
        assertEquals(ai.intentkey.core.action.ComposeKind.LEAVE, panel.kind)
        assertEquals("Leave request", panel.subject)

        actions.onWriteKind(ai.intentkey.core.action.ComposeKind.EMAIL)
        scope.advanceUntilIdle()
        assertEquals(ai.intentkey.core.action.ComposeKind.EMAIL, env.composeRequests.last().kind)

        actions.onInsertWrite()
        assertEquals("Hi sir\nDear Sir,\n\nI request leave for tomorrow.", env.editor.toString())
        actions.onUndoInsert()
        assertEquals("Hi sir\nleave letter bholi bimar chu", env.editor.toString())
    }

    @Test
    fun `write for me with nothing typed explains how, and dictated text inserts at the cursor`() {
        val (scope, actions, pair) = setup("") { success("unused") }
        val (env, _) = pair
        actions.onWriteForMe()
        assertTrue(assertIs<Panel.Write>(actions.state.value.panel).needsInstruction)
        assertTrue(env.composeRequests.isEmpty())

        env.hasConsent = false
        actions.onWriteForMe(dictated = "email the client about the quotation")
        assertIs<Panel.Consent>(actions.state.value.panel)
        assertTrue(env.composeRequests.isEmpty(), "nothing is sent before consent")
        env.hasConsent = true
        actions.onConsentGranted(IntentAction.CLARIFY)
        scope.advanceUntilIdle()
        assertEquals(ai.intentkey.core.action.ComposeKind.EMAIL, assertIs<Panel.Write>(actions.state.value.panel).kind)
        actions.onInsertWrite()
        assertEquals("Dear Sir,\n\nI request leave for tomorrow.", env.editor.toString())
    }

    @Test
    fun `a web answer replaces the typed question and keeps its sources`() {
        val (scope, actions, pair) = setup("capital of Nepal?") { success("unused") }
        val (env, _) = pair
        actions.onResearch()
        scope.advanceUntilIdle()
        val panel = assertIs<Panel.Research>(actions.state.value.panel)
        assertEquals("capital of Nepal?", env.researchRequests.single().query)
        assertEquals("https://example.com/", panel.sources.single().url)
        actions.onOpenSource("http://insecure.example/")
        actions.onOpenSource("https://example.com/")
        assertEquals(listOf("https://example.com/"), env.opened, "only https sources open")
        actions.onInsertResearch()
        assertEquals("Kathmandu is the capital.", env.editor.toString())

        env.researchOutcome = ai.intentkey.net.AssistOutcome.Failure(ActionError.NotEnabled)
        (env.editor as FakeEditor).hostReplace("weather today")
        actions.onResearch()
        scope.advanceUntilIdle()
        assertEquals(ActionError.NotEnabled, assertIs<Panel.Research>(actions.state.value.panel).error)
    }

    @Test
    fun `clipboard memory inserts, pins and forgets clips`() {
        val (scope, actions, pair) = setup("") { success("unused") }
        val (env, _) = pair
        env.clips.add("Thamel, Kathmandu", 900L)
        env.clips.add("see you at 5", 950L)
        actions.onOpenClipboard()
        val panel = assertIs<Panel.Clipboard>(actions.state.value.panel)
        assertEquals(listOf("see you at 5", "Thamel, Kathmandu"), panel.recent.map { it.text })

        actions.onPinClip("Thamel, Kathmandu")
        scope.advanceUntilIdle()
        assertEquals("Thamel, Kathmandu", assertIs<Panel.Clipboard>(actions.state.value.panel).pinned.single().text)
        actions.onForgetClip(panel.recent.first().id)
        assertEquals(1, assertIs<Panel.Clipboard>(actions.state.value.panel).recent.size)

        actions.onInsertClip("Thamel, Kathmandu")
        assertEquals("Thamel, Kathmandu", env.editor.toString())
        assertEquals(Notice.CLIP_INSERTED, actions.state.value.notice)
    }

    @Test
    fun `the practice box answers every action without crashing`() = kotlinx.coroutines.test.runTest {
        val practice = PracticeTransformer()
        for (action in IntentAction.entries) {
            for (text in listOf("hey can u send me the report by friday? i dont need the slides", "i dont need the slides", "something else")) {
                val outcome = practice.transform(TransformRequest(action, text, "en"))
                if (outcome is TransformOutcome.Failure) assertEquals(ActionError.DemoOnly, outcome.error)
            }
        }
        val fixed = practice.transform(TransformRequest(IntentAction.FIX, "i dont need the slides", "en"))
        assertEquals("I don't need the slides.", assertIs<TransformOutcome.Success>(fixed).response.text)
    }

    @Test
    fun `ask AI answers the typed request in place, completes sentences and explains copied messages`() {
        val (scope, actions, pair) = setup("email to landlord about the leaking tap") { success("unused") }
        val (env, _) = pair
        actions.onAskAi()
        scope.advanceUntilIdle()
        val panel = assertIs<Panel.Ask>(actions.state.value.panel)
        assertEquals(ai.intentkey.core.action.AskMode.CHAT, panel.mode)
        assertEquals("Gym", env.askRequests.single().schedule.single().title, "the planner schedule goes with the question")
        actions.onRateAnswer(false)
        actions.onRateAnswer(false)
        assertEquals(false, assertIs<Panel.Ask>(actions.state.value.panel).helpful)
        assertEquals(listOf("ask" to false), env.ratings, "one vote is sent, without the text")
        actions.onInsertAnswer()
        assertEquals("Answer to: email to landlord about the leaking tap", env.editor.toString())
        actions.onUndoInsert()
        assertEquals("email to landlord about the leaking tap", env.editor.toString())

        (env.editor as FakeEditor).hostReplace("I will meet you at the gate and")
        actions.onAskAi()
        actions.onAskMode(ai.intentkey.core.action.AskMode.COMPLETE)
        scope.advanceUntilIdle()
        actions.onInsertAnswer()
        assertEquals("I will meet you at the gate and see you there.", env.editor.toString(), "a completion is added after the text")

        (env.editor as FakeEditor).hostReplace("")
        env.clip = "Your parcel is held at customs, pay duty within 7 days"
        actions.onAskAi()
        scope.advanceUntilIdle()
        val fromClip = assertIs<Panel.Ask>(actions.state.value.panel)
        assertTrue(fromClip.fromClipboard)
        assertEquals(ai.intentkey.core.action.AskMode.EXPLAIN, fromClip.mode, "a copied message is explained by default")
        actions.onContinueInApp()
        assertEquals(listOf(env.clip), env.assistantPrompts)
    }

    @Test
    fun `tasks are found in a message and added one by one or all at once`() {
        val (scope, actions, pair) = setup("bholi 3 baje Ram lai call, milk kinne") { success("unused") }
        val (env, _) = pair
        actions.onPlanTasks()
        scope.advanceUntilIdle()
        val panel = assertIs<Panel.Tasks>(actions.state.value.panel)
        assertEquals(2, panel.tasks.size)
        actions.onAddPlanned(0)
        scope.advanceUntilIdle()
        assertEquals(setOf(0), assertIs<Panel.Tasks>(actions.state.value.panel).added)
        actions.onAddAllPlanned()
        scope.advanceUntilIdle()
        assertEquals(listOf("Call Ram", "Buy milk"), env.addedTasks.map { it.title }, "Add all adds only what is left")
        assertEquals(Notice.TASKS_ADDED, actions.state.value.notice)
        assertEquals("bholi 3 baje Ram lai call, milk kinne", env.editor.toString(), "the field is never changed")

        (env.editor as FakeEditor).hostReplace("")
        actions.onPlanTasks()
        assertTrue(assertIs<Panel.Tasks>(actions.state.value.panel).needsText)
    }

    @Test
    fun `clipboard memory forgets copies after an hour`() {
        var now = 0L
        val history = ClipboardHistory(clock = { now })
        history.add("one", 0L)
        history.add("two", 0L)
        history.add("one", 10L)
        assertEquals(listOf("one", "two"), history.recent().map { it.text })
        now = 60 * 60 * 1000L + 5
        assertEquals(listOf("one"), history.recent().map { it.text })
    }

    @Test
    fun `clarity check is local and applies only a chosen clarification`() {
        val (_, actions, pair) = setup("See you next Friday at 3") { success("unused") }
        val (env, recorder) = pair
        env.hasConsent = false
        actions.onActionTapped(IntentAction.CLARITY)
        val clarity = assertIs<Panel.Clarity>(actions.state.value.panel)
        assertTrue(recorder.requests.isEmpty())
        assertEquals("See you next Friday at 3", env.editor.toString())
        val index = clarity.findings.indexOfFirst { it.text == "at 3" }
        actions.onApplyClarification(index, "at 3 pm")
        assertEquals("See you next Friday at 3 pm", env.editor.toString())
        assertEquals(clarity.findings.size - 1, assertIs<Panel.Clarity>(actions.state.value.panel).findings.size)
    }

    @Test
    fun `clarity check covers the whole message, not just the sentence at the cursor`() {
        val (_, actions, pair) = setup("Can we meet next Friday at 3? Send it to them after the call.") { success("unused") }
        val (env, _) = pair
        val clarity = assertIs<Panel.Clarity>(run { actions.onActionTapped(IntentAction.CLARITY); actions.state.value.panel })
        assertEquals(listOf("next Friday", "at 3"), clarity.findings.map { it.text })
        actions.onApplyClarification(clarity.findings.indexOfFirst { it.text == "at 3" }, "at 3 pm")
        assertEquals("Can we meet next Friday at 3 pm? Send it to them after the call.", env.editor.toString())
    }

    @Test
    fun `recovery restores the earlier text and its anchors`() {
        val (scope, actions, pair) = setup("I will call Ana") { success("I'll call Ana.") }
        val (env, _) = pair
        actions.onOpenAnchors()
        val editor = assertIs<Panel.AnchorEditor>(actions.state.value.panel)
        actions.onToggleAnchorToken(editor.tokens.indexOfFirst { it.text == "will" })
        actions.onSaveAnchors()
        actions.onActionTapped(IntentAction.FIX)
        scope.advanceUntilIdle()
        actions.onInsert()
        actions.onInsert()
        assertEquals("I'll call Ana.", env.editor.toString())
        (env.editor as FakeEditor).commitText(" Bye")
        val snapshot = assertNotNull(env.snapshots.firstOrNull())
        assertEquals(listOf("will"), snapshot.anchors)
        actions.onRestoreSnapshot(snapshot.id)
        assertEquals("I will call Ana Bye", env.editor.toString())
        assertEquals(1, actions.state.value.anchorCount)
    }

    @Test
    fun `voice mirror can pull a rewrite closer to the profile`() {
        val (scope, actions, pair) = setup("can you send the file") { success("Dear colleague, I would be grateful if you could kindly send the file.") }
        val (env, recorder) = pair
        env.voiceProfile = VoiceProfile("p", "Friends", ai.intentkey.core.action.VoiceTraits(formality = 0, warmth = 3))
        actions.onActionTapped(IntentAction.WARMER)
        scope.advanceUntilIdle()
        val preview = assertIs<Panel.Preview>(actions.state.value.panel)
        val mirror = assertNotNull(preview.mirror)
        assertTrue(mirror.drifts.isNotEmpty())
        actions.onCloserToVoice()
        scope.advanceUntilIdle()
        val second = recorder.requests.last()
        assertEquals(ai.intentkey.core.action.VoiceStrength.STRONG, second.voiceStrength)
        assertTrue(second.avoidPhrases.isNotEmpty())
        actions.onShareDiff()
        assertTrue(env.shared.single().startsWith("Meaning Diff"))
    }

    @Test
    fun `consent is asked at the point of need`() = runTest {
        val (_, actions, pair) = setup("hello") { success("Hello.") }
        pair.first.hasConsent = false
        actions.onActionTapped(IntentAction.SHORTEN)
        assertIs<Panel.Consent>(actions.state.value.panel)
        assertTrue(pair.second.requests.isEmpty())
    }
}
