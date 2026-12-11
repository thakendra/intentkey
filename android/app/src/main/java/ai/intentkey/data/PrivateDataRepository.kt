package ai.intentkey.data

import ai.intentkey.core.action.GlossaryItem
import ai.intentkey.core.action.OrgMembership
import ai.intentkey.core.action.QuotaStatus
import ai.intentkey.core.action.ServiceConfig
import ai.intentkey.core.action.VoiceTraits
import ai.intentkey.core.lock.LockSettings
import ai.intentkey.core.shortcuts.Phrase
import ai.intentkey.core.shortcuts.Shortcut
import ai.intentkey.core.snapshot.IntentSnapshot
import ai.intentkey.core.snapshot.SnapshotPolicy
import ai.intentkey.core.voice.VoiceProfile
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.util.UUID

/**
 * Data that stays on this device: excluded from backup and device transfer, deleted by
 * "Delete data on this phone". It never holds message text, except what the user explicitly saves:
 * phrases, parked drafts, voice samples and Intent Recovery snapshots (which expire).
 */
val Context.privateDataStore: DataStore<Preferences> by preferencesDataStore(name = "private")

@Serializable
data class CloudConsent(val policyVersion: String, val acceptedAtMillis: Long)

/** Content-free receipt of one online action ("What was sent?"), kept for the privacy dashboard. */
@Serializable
data class ActionLedgerEntry(
    val action: String,
    val charactersSent: Int,
    val sourceLanguage: String,
    val targetLanguage: String? = null,
    val atMillis: Long,
    val succeeded: Boolean,
    val voiceTraitsSent: Boolean = false,
    val register: String? = null,
    val protectedValues: Int = 0,
    val glossaryTerms: Int = 0,
)

@Serializable
data class LockPreferences(
    val names: Boolean = true,
    val numbers: Boolean = true,
    val dates: Boolean = true,
    val links: Boolean = true,
    val negation: Boolean = true,
    val phrases: List<String> = emptyList(),
) {
    fun toLockSettings() = LockSettings(names, numbers, dates, links, negation, phrases)
}

/** A reusable tone: traits plus an optional cultural register, applied as a TONE rewrite. */
@Serializable
data class TonePreset(
    val id: String,
    val name: String,
    val traits: VoiceTraits,
    val register: String? = null,
    /** Set for tone guides published by the user's organization; those are read-only. */
    val fromOrg: Boolean = false,
)

/**
 * Cross-App Style Memory. [key] is "app:<package>" or "field:<email|short|long>". Only the package
 * name the keyboard is connected to is used; IntentKey never reads other app content.
 */
@Serializable
data class AppStyleRule(
    val key: String,
    val label: String,
    val profileId: String? = null,
    val registerId: String? = null,
    val toolbarOrder: String? = null,
)

@Serializable
data class ParkedDraft(val id: String, val text: String, val createdAtMillis: Long)

@Serializable
enum class AuditType {
    CONSENT_GRANTED, CONSENT_REVOKED, CLOUD_PAUSED, CLOUD_RESUMED, ZERO_TRACE_ON, ZERO_TRACE_OFF,
    LOCAL_DATA_DELETED, SERVER_DATA_DELETED, DATA_EXPORTED, ORG_JOINED, ORG_LEFT, MICROPHONE_ALLOWED,
    VOICE_SAMPLES_DELETED, SNAPSHOTS_CLEARED, USAGE_SHARING_ON, USAGE_SHARING_OFF, CHAT_HISTORY_OFF,
}

/** Privacy audit log: what changed and when. No content. */
@Serializable
data class AuditEvent(val type: AuditType, val atMillis: Long, val detail: String? = null)

/**
 * A saved note (Universal Clipboard & Memory): text the user keeps for pasting again, with an
 * optional title and tag. Pinned notes show first in the app and in the keyboard's clipboard.
 * Recent clipboard copies are not notes; they stay in memory only.
 */
@Serializable
data class PinnedClip(
    val id: String,
    val text: String,
    val pinnedAtMillis: Long,
    val title: String = "",
    /** One of [NOTE_TAGS], or empty. */
    val tag: String = "",
    val pinned: Boolean = true,
    val updatedAtMillis: Long = pinnedAtMillis,
)

/** Tags offered for notes; free text isn't needed for a phone's handful of saved snippets. */
val NOTE_TAGS = listOf("text", "address", "link", "template", "contact", "idea")

@Serializable
data class InstalledPack(val language: String, val version: Int, val file: String, val bytes: Long)

enum class Plan { FREE, PLUS }

data class PrivateData(
    val cloudConsent: CloudConsent? = null,
    val cloudPaused: Boolean = false,
    val zeroTrace: Boolean = false,
    val preferOnDevice: Boolean = false,
    val allowOnlineSpeech: Boolean = false,
    val voiceEnabled: Boolean = false,
    val voiceConfigured: Boolean = false,
    val profiles: List<VoiceProfile> = emptyList(),
    val activeProfileId: String? = null,
    val tonePresets: List<TonePreset> = emptyList(),
    val appStyles: List<AppStyleRule> = emptyList(),
    val lock: LockPreferences = LockPreferences(),
    val glossary: List<GlossaryItem> = emptyList(),
    val protectedWords: Set<String> = emptySet(),
    /** Devanagari spellings the user picked for romanized words (Nepali typing), on this phone only. */
    val transliterations: Map<String, String> = emptyMap(),
    val phrases: List<Phrase> = emptyList(),
    val shortcuts: List<Shortcut> = emptyList(),
    val parkedDrafts: List<ParkedDraft> = emptyList(),
    val pinnedClips: List<PinnedClip> = emptyList(),
    /** Planner tasks (Daily Life Copilot), on this phone only. */
    val tasks: List<ai.intentkey.core.planner.Task> = emptyList(),
    /** Flashcard decks saved from the Study assistant. */
    val studyDecks: List<ai.intentkey.core.study.StudyDeck> = emptyList(),
    val snapshots: List<IntentSnapshot> = emptyList(),
    val receipts: List<ActionLedgerEntry> = emptyList(),
    val audit: List<AuditEvent> = emptyList(),
    val installToken: String? = null,
    val quota: QuotaStatus? = null,
    val plan: Plan = Plan.FREE,
    val planExpiresAt: String? = null,
    val serviceConfig: ServiceConfig? = null,
    val org: OrgMembership? = null,
    val packs: List<InstalledPack> = emptyList(),
    /** Opt-in: send daily usage counts (never text) to help fix setup drop-off and crashes. */
    val shareUsage: Boolean = false,
    /** The Home card asking about [shareUsage] was answered or dismissed. */
    val usagePromptAnswered: Boolean = false,
    /** Assistant conversations are saved on this phone (on by default; can be turned off and cleared). */
    val keepChatHistory: Boolean = true,
) {
    /** Consent given and not paused. Organization policy is applied separately. */
    val onlineActionsOn: Boolean get() = cloudConsent != null && !cloudPaused
    val lastAction: ActionLedgerEntry? get() = receipts.firstOrNull()
    val activeProfile: VoiceProfile? get() = profiles.firstOrNull { it.id == activeProfileId } ?: profiles.firstOrNull()
    /** Kept for screens that edit a single profile. */
    val voice: VoiceTraits get() = activeProfile?.traits ?: VoiceTraits.Neutral
    val allTonePresets: List<TonePreset>
        get() = tonePresets + org?.policy?.toneGuides.orEmpty().map { TonePreset("org:" + it.id, it.name, it.traits, it.register, fromOrg = true) }
}

class PrivateDataRepository(
    private val store: DataStore<Preferences>,
    private val scope: CoroutineScope,
    private val json: Json,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    val state: StateFlow<PrivateData> = store.data
        .catch { emit(emptyPreferences()) }
        .map(::read)
        .stateIn(scope, SharingStarted.Eagerly, PrivateData())

    val current: PrivateData get() = state.value

    // ---- Consent, pause, Zero-Trace -------------------------------------------------------------

    suspend fun grantConsent(policyVersion: String, nowMillis: Long) = store.edit {
        it.putJson(CONSENT, CloudConsent(policyVersion, nowMillis), CloudConsent.serializer())
        it.remove(PAUSED)
        it.audit(AuditType.CONSENT_GRANTED, policyVersion)
    }

    suspend fun revokeConsent() = store.edit {
        it.remove(CONSENT)
        it.audit(AuditType.CONSENT_REVOKED)
    }

    suspend fun setPaused(paused: Boolean) = store.edit {
        it[PAUSED] = paused
        it.audit(if (paused) AuditType.CLOUD_PAUSED else AuditType.CLOUD_RESUMED)
    }

    suspend fun setZeroTrace(on: Boolean) = store.edit {
        it[ZERO_TRACE] = on
        it.audit(if (on) AuditType.ZERO_TRACE_ON else AuditType.ZERO_TRACE_OFF)
    }

    suspend fun setPreferOnDevice(on: Boolean) = store.edit { it[PREFER_ON_DEVICE] = on }

    suspend fun setAllowOnlineSpeech(on: Boolean) = store.edit { it[ONLINE_SPEECH] = on }

    suspend fun recordAudit(type: AuditType, detail: String? = null) = store.edit { it.audit(type, detail) }

    suspend fun setShareUsage(on: Boolean) = store.edit {
        it[SHARE_USAGE] = on
        it[USAGE_PROMPT_ANSWERED] = true
        it.audit(if (on) AuditType.USAGE_SHARING_ON else AuditType.USAGE_SHARING_OFF)
    }

    suspend fun dismissUsagePrompt() = store.edit { it[USAGE_PROMPT_ANSWERED] = true }

    suspend fun setKeepChatHistory(on: Boolean) = store.edit {
        it[KEEP_CHAT_HISTORY] = on
        if (!on) it.audit(AuditType.CHAT_HISTORY_OFF)
    }

    // ---- Personal Voice profiles and tones -------------------------------------------------------

    suspend fun saveProfile(profile: VoiceProfile, makeActive: Boolean = false) = store.edit { prefs ->
        val list = prefs.getList(PROFILES, VoiceProfile.serializer())
        val updated = if (list.any { it.id == profile.id }) list.map { if (it.id == profile.id) profile else it } else list + profile
        prefs.putList(PROFILES, updated, VoiceProfile.serializer())
        if (makeActive || prefs[ACTIVE_PROFILE] == null) prefs[ACTIVE_PROFILE] = profile.id
        prefs[VOICE_CONFIGURED] = true
    }

    suspend fun deleteProfile(id: String) = store.edit { prefs ->
        val remaining = prefs.getList(PROFILES, VoiceProfile.serializer()).filter { it.id != id }
        prefs.putList(PROFILES, remaining, VoiceProfile.serializer())
        if (prefs[ACTIVE_PROFILE] == id) {
            val next = remaining.firstOrNull()?.id
            if (next == null) prefs.remove(ACTIVE_PROFILE) else prefs[ACTIVE_PROFILE] = next
        }
        // App rules pointing at the deleted profile fall back to the default.
        prefs.putList(APP_STYLES, prefs.getList(APP_STYLES, AppStyleRule.serializer()).map { if (it.profileId == id) it.copy(profileId = null) else it }, AppStyleRule.serializer())
        if (remaining.isEmpty()) {
            prefs.remove(VOICE_ENABLED)
            prefs.remove(VOICE_CONFIGURED)
        }
    }

    suspend fun setActiveProfile(id: String) = store.edit { it[ACTIVE_PROFILE] = id }

    suspend fun setVoiceEnabled(enabled: Boolean) = store.edit { it[VOICE_ENABLED] = enabled }

    /** Single-profile convenience used by onboarding: updates (or creates) the active profile. */
    suspend fun setVoice(traits: VoiceTraits, enabled: Boolean) {
        val active = current.activeProfile ?: VoiceProfile(UUID.randomUUID().toString(), DEFAULT_PROFILE_NAME)
        saveProfile(active.copy(traits = traits), makeActive = true)
        setVoiceEnabled(enabled)
    }

    suspend fun deleteVoice() = store.edit {
        it.remove(PROFILES)
        it.remove(ACTIVE_PROFILE)
        it.remove(VOICE_ENABLED)
        it.remove(VOICE_CONFIGURED)
        it.audit(AuditType.VOICE_SAMPLES_DELETED)
    }

    suspend fun saveTonePreset(preset: TonePreset) = store.edit { prefs ->
        val list = prefs.getList(TONES, TonePreset.serializer())
        prefs.putList(TONES, if (list.any { it.id == preset.id }) list.map { if (it.id == preset.id) preset else it } else list + preset, TonePreset.serializer())
    }

    suspend fun deleteTonePreset(id: String) = store.edit { prefs ->
        prefs.putList(TONES, prefs.getList(TONES, TonePreset.serializer()).filter { it.id != id }, TonePreset.serializer())
    }

    suspend fun saveAppStyle(rule: AppStyleRule) = store.edit { prefs ->
        val list = prefs.getList(APP_STYLES, AppStyleRule.serializer()).filter { it.key != rule.key }
        prefs.putList(APP_STYLES, list + rule, AppStyleRule.serializer())
    }

    suspend fun deleteAppStyle(key: String) = store.edit { prefs ->
        prefs.putList(APP_STYLES, prefs.getList(APP_STYLES, AppStyleRule.serializer()).filter { it.key != key }, AppStyleRule.serializer())
    }

    // ---- Meaning Lock, glossary, dictionary ------------------------------------------------------

    suspend fun setLock(lock: LockPreferences) = store.edit { it.putJson(LOCK, lock, LockPreferences.serializer()) }

    suspend fun setGlossary(items: List<GlossaryItem>) = store.edit { it.putList(GLOSSARY, items, GlossaryItem.serializer()) }

    fun protectWord(word: String) {
        val clean = word.trim()
        if (clean.isEmpty() || clean.length > 48) return
        scope.launch { store.edit { it[PROTECTED_WORDS] = it[PROTECTED_WORDS].orEmpty() + clean } }
    }

    suspend fun unprotectWord(word: String) = store.edit { it[PROTECTED_WORDS] = it[PROTECTED_WORDS].orEmpty() - word }

    /** Remembers the Devanagari spelling the user picked for a romanized word (latest pick wins). */
    fun rememberTransliteration(roman: String, devanagari: String) {
        if (roman.isEmpty() || roman.length > 40 || devanagari.length > 60 || '\t' in roman || '\t' in devanagari) return
        scope.launch {
            store.edit { prefs ->
                val others = prefs[TRANSLITERATIONS].orEmpty().filterNot { it.startsWith("$roman\t") }
                prefs[TRANSLITERATIONS] = (others + "$roman\t$devanagari").toList().takeLast(MAX_TRANSLITERATIONS).toSet()
            }
        }
    }

    // ---- Phrases, shortcuts, parked drafts -------------------------------------------------------

    suspend fun setPhrases(phrases: List<Phrase>) = store.edit { it.putList(PHRASES, phrases, Phrase.serializer()) }

    suspend fun setShortcuts(shortcuts: List<Shortcut>) = store.edit { it.putList(SHORTCUTS, shortcuts, Shortcut.serializer()) }

    suspend fun parkDraft(text: String) = store.edit { prefs ->
        val list = prefs.getList(PARKED, ParkedDraft.serializer())
        prefs.putList(PARKED, (listOf(ParkedDraft(UUID.randomUUID().toString(), text, clock())) + list).take(MAX_PARKED), ParkedDraft.serializer())
    }

    suspend fun deleteParked(id: String) = store.edit { prefs ->
        prefs.putList(PARKED, prefs.getList(PARKED, ParkedDraft.serializer()).filter { it.id != id }, ParkedDraft.serializer())
    }

    // ---- Clipboard pins, study decks -----------------------------------------------------------

    /** Pins [text] as a note (from the keyboard's clipboard); pinning the same text again moves it up. */
    suspend fun pinClip(text: String) = store.edit { prefs ->
        val list = prefs.getList(PINNED_CLIPS, PinnedClip.serializer())
        val existing = list.firstOrNull { it.text == text }
        val note = existing?.copy(pinned = true, updatedAtMillis = clock())
            ?: PinnedClip(UUID.randomUUID().toString(), text.take(MAX_CLIP_CHARS), clock())
        prefs.putList(PINNED_CLIPS, (listOf(note) + list.filter { it.id != note.id }).take(MAX_NOTES), PinnedClip.serializer())
    }

    /** Unpinning keeps the note in Notes; it just leaves the pinned list. */
    suspend fun unpinClip(id: String) = store.edit { prefs ->
        prefs.putList(PINNED_CLIPS, prefs.getList(PINNED_CLIPS, PinnedClip.serializer()).map { if (it.id == id) it.copy(pinned = false) else it }, PinnedClip.serializer())
    }

    /** Adds or replaces a note by id. */
    suspend fun saveNote(note: PinnedClip) = store.edit { prefs ->
        val clean = note.copy(text = note.text.take(MAX_CLIP_CHARS), title = note.title.take(80), updatedAtMillis = clock())
        val list = prefs.getList(PINNED_CLIPS, PinnedClip.serializer())
        prefs.putList(PINNED_CLIPS, (listOf(clean) + list.filter { it.id != note.id }).take(MAX_NOTES), PinnedClip.serializer())
    }

    suspend fun deleteNote(id: String) = store.edit { prefs ->
        prefs.putList(PINNED_CLIPS, prefs.getList(PINNED_CLIPS, PinnedClip.serializer()).filter { it.id != id }, PinnedClip.serializer())
    }

    // ---- Planner -------------------------------------------------------------------------------

    /** Adds or replaces tasks by id. */
    suspend fun saveTasks(tasks: List<ai.intentkey.core.planner.Task>) = store.edit { prefs ->
        val ids = tasks.map { it.id }.toSet()
        val list = prefs.getList(TASKS, ai.intentkey.core.planner.Task.serializer()).filter { it.id !in ids }
        prefs.putList(TASKS, (tasks + list).take(MAX_TASKS), ai.intentkey.core.planner.Task.serializer())
    }

    suspend fun deleteTask(id: String) = store.edit { prefs ->
        prefs.putList(TASKS, prefs.getList(TASKS, ai.intentkey.core.planner.Task.serializer()).filter { it.id != id }, ai.intentkey.core.planner.Task.serializer())
    }

    /** Adds or replaces a deck (by id), newest first. */
    suspend fun saveDeck(deck: ai.intentkey.core.study.StudyDeck) = store.edit { prefs ->
        val list = prefs.getList(DECKS, ai.intentkey.core.study.StudyDeck.serializer())
        val updated = if (list.any { it.id == deck.id }) list.map { if (it.id == deck.id) deck else it } else listOf(deck) + list
        prefs.putList(DECKS, updated.take(MAX_DECKS), ai.intentkey.core.study.StudyDeck.serializer())
    }

    suspend fun deleteDeck(id: String) = store.edit { prefs ->
        prefs.putList(DECKS, prefs.getList(DECKS, ai.intentkey.core.study.StudyDeck.serializer()).filter { it.id != id }, ai.intentkey.core.study.StudyDeck.serializer())
    }

    // ---- Intent Recovery snapshots -------------------------------------------------------------

    suspend fun saveSnapshot(snapshot: IntentSnapshot) = store.edit { prefs ->
        val list = prefs.getList(SNAPSHOTS, IntentSnapshot.serializer())
        prefs.putList(SNAPSHOTS, SnapshotPolicy.prune(listOf(snapshot) + list, clock()), IntentSnapshot.serializer())
    }

    suspend fun deleteSnapshot(id: String) = store.edit { prefs ->
        prefs.putList(SNAPSHOTS, prefs.getList(SNAPSHOTS, IntentSnapshot.serializer()).filter { it.id != id }, IntentSnapshot.serializer())
    }

    suspend fun clearSnapshots() = store.edit {
        it.remove(SNAPSHOTS)
        it.audit(AuditType.SNAPSHOTS_CLEARED)
    }

    // ---- Service state -------------------------------------------------------------------------

    suspend fun setInstallToken(token: String?) = store.edit {
        if (token == null) it.remove(INSTALL_TOKEN) else it[INSTALL_TOKEN] = token
    }

    suspend fun recordAction(entry: ActionLedgerEntry, quota: QuotaStatus?) = store.edit { prefs ->
        val list = prefs.getList(RECEIPTS, ActionLedgerEntry.serializer())
        prefs.putList(RECEIPTS, (listOf(entry) + list).take(MAX_RECEIPTS), ActionLedgerEntry.serializer())
        if (quota != null) prefs.putJson(QUOTA, quota, QuotaStatus.serializer())
    }

    suspend fun setQuota(quota: QuotaStatus) = store.edit { it.putJson(QUOTA, quota, QuotaStatus.serializer()) }

    suspend fun setPlan(plan: Plan, expiresAt: String?) = store.edit {
        it[PLAN] = plan.name
        if (expiresAt == null) it.remove(PLAN_EXPIRES) else it[PLAN_EXPIRES] = expiresAt
    }

    suspend fun cacheServiceConfig(config: ServiceConfig) = store.edit {
        it.putJson(SERVICE_CONFIG, config, ServiceConfig.serializer())
    }

    suspend fun setOrg(membership: OrgMembership?) = store.edit {
        val previous = it[ORG]
        if (membership == null) {
            it.remove(ORG)
            if (previous != null) it.audit(AuditType.ORG_LEFT)
        } else {
            it.putJson(ORG, membership, OrgMembership.serializer())
            if (previous == null) it.audit(AuditType.ORG_JOINED, membership.name)
        }
    }

    suspend fun setPacks(packs: List<InstalledPack>) = store.edit { it.putList(PACKS, packs, InstalledPack.serializer()) }

    /** "Delete data on this phone". Keeps the cached service config (no user data) and the audit trail of the deletion. */
    suspend fun deleteAll() = store.edit { prefs ->
        val config = prefs[SERVICE_CONFIG]
        val packs = prefs[PACKS]
        prefs.clear()
        if (config != null) prefs[SERVICE_CONFIG] = config
        if (packs != null) prefs[PACKS] = packs
        prefs.audit(AuditType.LOCAL_DATA_DELETED)
    }

    /** User data for export. Excludes the install token, which is a credential. */
    fun exportJson(settings: KeyboardSettings): String {
        val data = current
        val export = ExportFile(
            exportedAtMillis = clock(),
            languages = settings.enabledLanguages,
            onlineActionsOn = data.onlineActionsOn,
            consent = data.cloudConsent,
            zeroTrace = data.zeroTrace,
            voiceEnabled = data.voiceEnabled,
            profiles = data.profiles,
            tonePresets = data.tonePresets,
            appStyles = data.appStyles,
            meaningLock = data.lock,
            glossary = data.glossary,
            protectedWords = data.protectedWords.sorted(),
            phrases = data.phrases,
            shortcuts = data.shortcuts,
            receipts = data.receipts,
            audit = data.audit,
            organization = data.org?.name,
        )
        return Json(json) { prettyPrint = true }.encodeToString(ExportFile.serializer(), export)
    }

    fun auditCsv(): String = buildString {
        appendLine("time_utc,event,detail")
        current.audit.forEach {
            appendLine("${java.time.Instant.ofEpochMilli(it.atMillis)},${it.type},${it.detail.orEmpty().replace(",", " ")}")
        }
    }

    private fun read(prefs: Preferences): PrivateData {
        var profiles = prefs.getList(PROFILES, VoiceProfile.serializer())
        // Migrate the single-voice format from earlier builds.
        val legacy = prefs.getJson(LEGACY_VOICE, VoiceTraits.serializer())
        if (profiles.isEmpty() && legacy != null) profiles = listOf(VoiceProfile(LEGACY_PROFILE_ID, DEFAULT_PROFILE_NAME, legacy))
        return PrivateData(
            cloudConsent = prefs.getJson(CONSENT, CloudConsent.serializer()),
            cloudPaused = prefs[PAUSED] ?: false,
            zeroTrace = prefs[ZERO_TRACE] ?: false,
            preferOnDevice = prefs[PREFER_ON_DEVICE] ?: false,
            allowOnlineSpeech = prefs[ONLINE_SPEECH] ?: false,
            voiceEnabled = prefs[VOICE_ENABLED] ?: false,
            voiceConfigured = prefs[VOICE_CONFIGURED] ?: profiles.isNotEmpty(),
            profiles = profiles,
            activeProfileId = prefs[ACTIVE_PROFILE] ?: profiles.firstOrNull()?.id,
            tonePresets = prefs.getList(TONES, TonePreset.serializer()),
            appStyles = prefs.getList(APP_STYLES, AppStyleRule.serializer()),
            lock = prefs.getJson(LOCK, LockPreferences.serializer()) ?: LockPreferences(),
            glossary = prefs.getList(GLOSSARY, GlossaryItem.serializer()),
            protectedWords = prefs[PROTECTED_WORDS].orEmpty(),
            transliterations = prefs[TRANSLITERATIONS].orEmpty().mapNotNull { entry ->
                entry.split('\t').takeIf { it.size == 2 }?.let { it[0] to it[1] }
            }.toMap(),
            phrases = prefs.getList(PHRASES, Phrase.serializer()),
            shortcuts = prefs.getList(SHORTCUTS, Shortcut.serializer()),
            parkedDrafts = prefs.getList(PARKED, ParkedDraft.serializer()),
            pinnedClips = prefs.getList(PINNED_CLIPS, PinnedClip.serializer()),
            tasks = prefs.getList(TASKS, ai.intentkey.core.planner.Task.serializer()),
            studyDecks = prefs.getList(DECKS, ai.intentkey.core.study.StudyDeck.serializer()),
            snapshots = SnapshotPolicy.prune(prefs.getList(SNAPSHOTS, IntentSnapshot.serializer()), clock()),
            receipts = prefs.getList(RECEIPTS, ActionLedgerEntry.serializer()),
            audit = prefs.getList(AUDIT, AuditEvent.serializer()),
            installToken = prefs[INSTALL_TOKEN],
            quota = prefs.getJson(QUOTA, QuotaStatus.serializer()),
            plan = prefs[PLAN]?.let { runCatching { Plan.valueOf(it) }.getOrNull() } ?: Plan.FREE,
            planExpiresAt = prefs[PLAN_EXPIRES],
            serviceConfig = prefs.getJson(SERVICE_CONFIG, ServiceConfig.serializer()),
            org = prefs.getJson(ORG, OrgMembership.serializer()),
            packs = prefs.getList(PACKS, InstalledPack.serializer()),
            shareUsage = prefs[SHARE_USAGE] ?: false,
            usagePromptAnswered = prefs[USAGE_PROMPT_ANSWERED] ?: false,
            keepChatHistory = prefs[KEEP_CHAT_HISTORY] ?: true,
        )
    }

    private fun MutablePreferences.audit(type: AuditType, detail: String? = null) {
        val list = getList(AUDIT, AuditEvent.serializer())
        putList(AUDIT, (listOf(AuditEvent(type, clock(), detail)) + list).take(MAX_AUDIT), AuditEvent.serializer())
    }

    private fun <T> Preferences.getJson(key: Preferences.Key<String>, serializer: KSerializer<T>): T? =
        this[key]?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }

    private fun <T> Preferences.getList(key: Preferences.Key<String>, serializer: KSerializer<T>): List<T> =
        getJson(key, ListSerializer(serializer)).orEmpty()

    private fun <T> MutablePreferences.putJson(key: Preferences.Key<String>, value: T, serializer: KSerializer<T>) {
        this[key] = json.encodeToString(serializer, value)
    }

    private fun <T> MutablePreferences.putList(key: Preferences.Key<String>, value: List<T>, serializer: KSerializer<T>) =
        putJson(key, value, ListSerializer(serializer))

    @Serializable
    private data class ExportFile(
        val format: String = "intentkey-export-v2",
        val exportedAtMillis: Long,
        val languages: List<String>,
        val onlineActionsOn: Boolean,
        val consent: CloudConsent?,
        val zeroTrace: Boolean,
        val voiceEnabled: Boolean,
        val profiles: List<VoiceProfile>,
        val tonePresets: List<TonePreset>,
        val appStyles: List<AppStyleRule>,
        val meaningLock: LockPreferences,
        val glossary: List<GlossaryItem>,
        val protectedWords: List<String>,
        val phrases: List<Phrase>,
        val shortcuts: List<Shortcut>,
        val receipts: List<ActionLedgerEntry>,
        val audit: List<AuditEvent>,
        val organization: String?,
    )

    companion object {
        const val DEFAULT_PROFILE_NAME = "Everyday"
        private const val LEGACY_PROFILE_ID = "legacy"
        private const val MAX_RECEIPTS = 20
        private const val MAX_AUDIT = 200
        private const val MAX_PARKED = 20
        private const val MAX_NOTES = 300
        private const val MAX_TASKS = 1000
        private val TASKS = stringPreferencesKey("planner_tasks")
        private const val MAX_CLIP_CHARS = 4000
        private const val MAX_DECKS = 50
        private val PINNED_CLIPS = stringPreferencesKey("pinned_clips")
        private val DECKS = stringPreferencesKey("study_decks")

        private val CONSENT = stringPreferencesKey("cloud_consent")
        private val PAUSED = booleanPreferencesKey("cloud_paused")
        private val ZERO_TRACE = booleanPreferencesKey("zero_trace")
        private val PREFER_ON_DEVICE = booleanPreferencesKey("prefer_on_device")
        private val ONLINE_SPEECH = booleanPreferencesKey("online_speech")
        private val LEGACY_VOICE = stringPreferencesKey("voice")
        private val PROFILES = stringPreferencesKey("voice_profiles")
        private val ACTIVE_PROFILE = stringPreferencesKey("active_profile")
        private val VOICE_ENABLED = booleanPreferencesKey("voice_enabled")
        private val VOICE_CONFIGURED = booleanPreferencesKey("voice_configured")
        private val TONES = stringPreferencesKey("tone_presets")
        private val APP_STYLES = stringPreferencesKey("app_styles")
        private val LOCK = stringPreferencesKey("lock")
        private val GLOSSARY = stringPreferencesKey("glossary")
        private val PROTECTED_WORDS = stringSetPreferencesKey("protected_words")
        private val TRANSLITERATIONS = stringSetPreferencesKey("transliterations")
        private const val MAX_TRANSLITERATIONS = 2000
        private val PHRASES = stringPreferencesKey("phrases")
        private val SHORTCUTS = stringPreferencesKey("shortcuts")
        private val PARKED = stringPreferencesKey("parked_drafts")
        private val SNAPSHOTS = stringPreferencesKey("snapshots")
        private val RECEIPTS = stringPreferencesKey("receipts")
        private val AUDIT = stringPreferencesKey("audit")
        private val INSTALL_TOKEN = stringPreferencesKey("install_token")
        private val QUOTA = stringPreferencesKey("quota")
        private val PLAN = stringPreferencesKey("plan")
        private val PLAN_EXPIRES = stringPreferencesKey("plan_expires")
        private val SERVICE_CONFIG = stringPreferencesKey("service_config")
        private val ORG = stringPreferencesKey("org")
        private val PACKS = stringPreferencesKey("packs")
        private val SHARE_USAGE = booleanPreferencesKey("share_usage")
        private val USAGE_PROMPT_ANSWERED = booleanPreferencesKey("usage_prompt_answered")
        private val KEEP_CHAT_HISTORY = booleanPreferencesKey("keep_chat_history")
    }
}
