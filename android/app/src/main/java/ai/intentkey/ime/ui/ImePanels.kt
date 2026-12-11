package ai.intentkey.ime.ui

import ai.intentkey.R
import ai.intentkey.core.action.Formality
import ai.intentkey.core.action.IntentAction
import ai.intentkey.core.lang.LanguageCatalog
import ai.intentkey.core.policy.AiBlockedReason
import ai.intentkey.ime.ActionController
import ai.intentkey.ime.ActionUiState
import ai.intentkey.ime.Panel
import ai.intentkey.net.ActionError
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Anchor
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.EventNote
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.ShortText
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ViewSidebar
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Full-height panel shown in place of the keys. */
@Composable
fun ImePanel(actions: ActionUiState, chrome: ChromeState, callbacks: ImeUiCallbacks) {
    val palette = LocalPalette.current
    Box(Modifier.fillMaxSize().background(Color(palette.surface))) {
        when (val panel = actions.panel) {
            Panel.None -> Unit
            Panel.MoreActions -> MoreActionsPanel(chrome, actions, callbacks)
            is Panel.Consent -> ConsentPanel(panel, chrome, callbacks)
            is Panel.TranslateSetup -> TranslateSetupPanel(panel, callbacks)
            is Panel.SimplifySetup -> SimplifyPanel(panel, callbacks)
            is Panel.Tones -> TonesPanel(panel, callbacks)
            is Panel.Blocked -> BlockedPanel(panel.reason, callbacks)
            is Panel.Preview -> PreviewPanel(panel, callbacks)
            is Panel.Failure -> FailurePanel(panel, callbacks)
            is Panel.AnchorEditor -> AnchorEditorPanel(panel, callbacks)
            is Panel.Clarity -> ClarityPanel(panel, chrome, callbacks)
            is Panel.Recovery -> RecoveryPanel(panel, callbacks)
            is Panel.History -> HistoryPanel(panel, callbacks)
            is Panel.Reply -> ReplyPanel(panel, chrome, callbacks)
            is Panel.Images -> ImagesPanel(panel, callbacks)
            is Panel.Write -> WritePanel(panel, chrome, callbacks)
            is Panel.Research -> ResearchPanel(panel, callbacks)
            is Panel.Clipboard -> ClipboardPanel(panel, callbacks)
            is Panel.Ask -> AskPanel(panel, callbacks)
            is Panel.Tasks -> TasksPanel(panel, callbacks)
            is Panel.Phrases -> PhrasesPanel(panel, callbacks)
            is Panel.AppStyle -> AppStylePanel(panel, callbacks)
            is Panel.Dictation -> DictationPanel(panel.state, chrome, callbacks)
        }
    }
}

@Composable
internal fun PanelScaffold(
    title: String,
    onClose: () -> Unit,
    footer: (@Composable () -> Unit)? = null,
    headerExtra: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = LocalPalette.current
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().height(44.dp).padding(start = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title,
                color = Color(palette.onSurface),
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f)) { headerExtra?.invoke() }
            IconButton(onClick = onClose) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.action_close), tint = Color(palette.onSurface))
            }
        }
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            content()
            Spacer(Modifier.height(8.dp))
        }
        if (footer != null) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) { footer() }
        }
    }
}

@Composable
internal fun PanelText(text: String, muted: Boolean = false, size: Int = 15) {
    val palette = LocalPalette.current
    Text(text, color = Color(if (muted) palette.onSurfaceMuted else palette.onSurface), fontSize = size.sp, lineHeight = (size + 6).sp)
}

@Composable
internal fun Label(text: String) {
    val palette = LocalPalette.current
    Text(
        text.uppercase(),
        color = Color(palette.onSurfaceMuted),
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.6.sp,
        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp).semantics { heading() },
    )
}

@Composable
private fun ToolRow(icon: ImageVector, title: String, description: String, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = Color(palette.accent), modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Color(palette.onSurface), fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text(description, color = Color(palette.onSurfaceMuted), fontSize = 13.sp)
        }
    }
}

@Composable
private fun MoreActionsPanel(chrome: ChromeState, actions: ActionUiState, callbacks: ImeUiCallbacks) {
    val palette = LocalPalette.current
    PanelScaffold(title = stringResource(R.string.ime_more_title), onClose = callbacks::onClosePanel) {
        Label(stringResource(R.string.tools_section_actions))
        chrome.toolbar.forEach { action ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(role = Role.Button) { callbacks.onAction(action) }
                    .padding(vertical = 8.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(action.labelRes()), color = Color(palette.onSurface), fontSize = 16.sp, fontWeight = FontWeight.Medium)
                    Text(stringResource(action.descriptionRes()), color = Color(palette.onSurfaceMuted), fontSize = 13.sp)
                }
            }
        }
        if (ai.intentkey.core.action.ComposeHints.nativeScript(chrome.activeLanguage) != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(role = Role.Button) { callbacks.onAction(IntentAction.TRANSLITERATE) }
                    .padding(vertical = 8.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    val label = when (chrome.activeLanguage) {
                        "bn" -> R.string.intent_transliterate_bn
                        "ur" -> R.string.intent_transliterate_ur
                        else -> IntentAction.TRANSLITERATE.labelRes()
                    }
                    Text(stringResource(label), color = Color(palette.onSurface), fontSize = 16.sp, fontWeight = FontWeight.Medium)
                    Text(stringResource(IntentAction.TRANSLITERATE.descriptionRes()), color = Color(palette.onSurfaceMuted), fontSize = 13.sp)
                }
            }
        }
        HorizontalDivider(Modifier.padding(vertical = 6.dp))
        Label(stringResource(R.string.tools_section_tools))
        val anchorTitle = if (actions.anchorCount > 0) stringResource(R.string.ime_anchor_count, actions.anchorCount) else stringResource(R.string.tools_anchors)
        ToolRow(Icons.Filled.AutoAwesome, stringResource(R.string.ask_title), stringResource(R.string.tools_ask_desc), callbacks::onAskAi)
        ToolRow(Icons.Filled.Forum, stringResource(R.string.tools_reply), stringResource(R.string.tools_reply_desc), callbacks::onSmartReplyTool)
        ToolRow(Icons.Filled.EventNote, stringResource(R.string.tasks_title), stringResource(R.string.tools_tasks_desc), callbacks::onPlanTasks)
        ToolRow(Icons.Filled.EditNote, stringResource(R.string.tools_write), stringResource(R.string.tools_write_desc), callbacks::onWriteForMe)
        ToolRow(Icons.Filled.TravelExplore, stringResource(R.string.tools_research), stringResource(R.string.tools_research_desc), callbacks::onResearch)
        ToolRow(Icons.Filled.ContentPaste, stringResource(R.string.tools_clipboard), stringResource(R.string.tools_clipboard_desc), callbacks::onOpenClipboard)
        ToolRow(Icons.Filled.Anchor, anchorTitle, stringResource(R.string.tools_anchors_desc), callbacks::onOpenAnchors)
        ToolRow(Icons.Filled.Style, stringResource(R.string.tools_tones), stringResource(R.string.tools_tones_desc), callbacks::onOpenTones)
        ToolRow(Icons.Filled.Mic, stringResource(R.string.tools_dictate), stringResource(R.string.tools_dictate_desc), callbacks::onDictate)
        ToolRow(Icons.Filled.ShortText, stringResource(R.string.tools_phrases), stringResource(R.string.tools_phrases_desc), callbacks::onOpenPhrases)
        ToolRow(Icons.Filled.Inventory2, stringResource(R.string.tools_park), stringResource(R.string.tools_park_desc), callbacks::onParkDraft)
        ToolRow(Icons.AutoMirrored.Filled.Undo, stringResource(R.string.tools_recover), stringResource(R.string.tools_recover_desc), callbacks::onOpenRecovery)
        ToolRow(Icons.Filled.History, stringResource(R.string.edit_history), stringResource(R.string.tools_history_desc), callbacks::onOpenHistory)
        ToolRow(Icons.Filled.Tune, stringResource(R.string.tools_app_style), stringResource(R.string.tools_app_style_desc), callbacks::onOpenAppStyle)
        if (!chrome.zeroTraceLocked) {
            ToolRow(
                Icons.Filled.Shield,
                stringResource(if (chrome.zeroTrace) R.string.tools_zero_trace_off else R.string.tools_zero_trace_on),
                stringResource(R.string.tools_zero_trace_desc),
                callbacks::onToggleZeroTrace,
            )
        }
        if (chrome.hasConsent) {
            ToolRow(
                if (chrome.cloudPaused) Icons.Filled.PlayCircle else Icons.Filled.PauseCircle,
                stringResource(if (chrome.cloudPaused) R.string.tools_resume else R.string.tools_pause),
                stringResource(R.string.tools_pause_desc),
                callbacks::onTogglePause,
            )
        }
        ToolRow(Icons.Filled.EmojiEmotions, stringResource(R.string.key_emoji), stringResource(R.string.tools_emoji_desc), callbacks::onEmoji)
        ToolRow(
            Icons.Filled.ViewSidebar,
            stringResource(if (chrome.oneHanded) R.string.tools_one_handed_off else R.string.tools_one_handed_on),
            stringResource(R.string.tools_one_handed_desc),
            callbacks::onToggleOneHanded,
        )
        ToolRow(Icons.Filled.Settings, stringResource(R.string.tools_settings), stringResource(R.string.tools_settings_desc), callbacks::onOpenApp)
    }
}

@Composable
private fun ConsentPanel(panel: Panel.Consent, chrome: ChromeState, callbacks: ImeUiCallbacks) {
    val processor = chrome.processorName ?: stringResource(R.string.processor_default)
    PanelScaffold(
        title = stringResource(R.string.ime_consent_title),
        onClose = callbacks::onClosePanel,
        footer = {
            TextButton(onClick = callbacks::onPrivacyDetails) { Text(stringResource(R.string.ime_consent_details)) }
            OutlinedButton(onClick = callbacks::onClosePanel) { Text(stringResource(R.string.action_not_now)) }
            Button(onClick = { callbacks.onAllowOnline(panel.action) }) { Text(stringResource(R.string.ime_consent_allow)) }
        },
    ) {
        PanelText(stringResource(R.string.ime_consent_body, processor))
        Spacer(Modifier.height(8.dp))
        PanelText(stringResource(R.string.ime_consent_zero_trace), muted = true, size = 13)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TranslateSetupPanel(panel: Panel.TranslateSetup, callbacks: ImeUiCallbacks) {
    val prefs = panel.prefs
    PanelScaffold(
        title = stringResource(R.string.intent_translate),
        onClose = callbacks::onClosePanel,
        footer = {
            Button(onClick = { callbacks.onTranslateConfirmed(prefs, panel.registerId) }, enabled = prefs.target in panel.targets) {
                Text(stringResource(R.string.translate_go))
            }
        },
    ) {
        Label(stringResource(R.string.translate_from))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (listOf(ActionController.AUTO) + panel.sources).forEach { code ->
                FilterChip(
                    selected = prefs.source == code,
                    onClick = { callbacks.onTranslateChanged(prefs.copy(source = code), panel.registerId) },
                    label = { Text(if (code == ActionController.AUTO) stringResource(R.string.translate_detect) else languageName(code)) },
                )
            }
        }
        Label(stringResource(R.string.translate_to))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            panel.targets.forEach { code ->
                val preview = code in panel.previewTargets
                FilterChip(
                    selected = prefs.target == code,
                    onClick = { callbacks.onTranslateChanged(prefs.copy(target = code), null) },
                    label = { Text(if (preview) stringResource(R.string.translate_preview_target, languageName(code)) else languageName(code)) },
                )
            }
        }
        if (prefs.target in panel.previewTargets) PanelText(stringResource(R.string.translate_preview_note), muted = true, size = 13)
        if (panel.registers.isNotEmpty()) {
            Label(stringResource(R.string.register_title))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = panel.registerId == null,
                    onClick = { callbacks.onTranslateChanged(prefs, null) },
                    label = { Text(stringResource(R.string.register_none)) },
                )
                panel.registers.forEach { register ->
                    FilterChip(
                        selected = panel.registerId == register.id,
                        onClick = { callbacks.onTranslateChanged(prefs, register.id) },
                        label = { Text(register.label) },
                    )
                }
            }
            panel.registers.firstOrNull { it.id == panel.registerId }?.let { PanelText(it.description, muted = true, size = 13) }
        } else {
            Label(stringResource(R.string.translate_formality))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Formality.entries.forEach { formality ->
                    FilterChip(
                        selected = prefs.formality == formality,
                        onClick = { callbacks.onTranslateChanged(prefs.copy(formality = formality), panel.registerId) },
                        label = { Text(stringResource(formality.labelRes())) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SimplifyPanel(panel: Panel.SimplifySetup, callbacks: ImeUiCallbacks) {
    val labels = listOf(R.string.simplify_1, R.string.simplify_2, R.string.simplify_3, R.string.simplify_4, R.string.simplify_5)
    PanelScaffold(
        title = stringResource(R.string.intent_simplify),
        onClose = callbacks::onClosePanel,
        footer = { Button(onClick = { callbacks.onSimplifyConfirmed(panel.level) }) { Text(stringResource(R.string.intent_simplify)) } },
    ) {
        PanelText(stringResource(R.string.simplify_body), muted = true)
        Label(stringResource(R.string.simplify_level))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            labels.forEachIndexed { index, label ->
                FilterChip(selected = panel.level == index + 1, onClick = { callbacks.onSimplifyChanged(index + 1) }, label = { Text(stringResource(label)) })
            }
        }
    }
}

@Composable
private fun TonesPanel(panel: Panel.Tones, callbacks: ImeUiCallbacks) {
    val palette = LocalPalette.current
    PanelScaffold(title = stringResource(R.string.tools_tones), onClose = callbacks::onClosePanel) {
        if (panel.presets.isEmpty()) {
            PanelText(stringResource(R.string.tones_empty), muted = true)
            TextButton(onClick = callbacks::onOpenApp) { Text(stringResource(R.string.tones_create)) }
        }
        panel.presets.forEach { preset ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(role = Role.Button) { callbacks.onToneChosen(preset) }
                    .padding(vertical = 8.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(preset.name, color = Color(palette.onSurface), fontSize = 16.sp, fontWeight = FontWeight.Medium)
                    val traits = traitSummary(preset.traits)
                    if (traits.isNotEmpty()) Text(traits, color = Color(palette.onSurfaceMuted), fontSize = 13.sp)
                }
                if (preset.fromOrg) Text(stringResource(R.string.tones_from_org), color = Color(palette.onSurfaceMuted), fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun BlockedPanel(reason: AiBlockedReason, callbacks: ImeUiCallbacks) {
    PanelScaffold(
        title = stringResource(R.string.ime_actions_unavailable),
        onClose = callbacks::onClosePanel,
        footer = { Button(onClick = callbacks::onClosePanel) { Text(stringResource(R.string.action_close)) } },
    ) {
        val message = when (reason) {
            AiBlockedReason.SECURE_FIELD -> R.string.ime_blocked_secure
            AiBlockedReason.PRIVATE_FIELD -> R.string.ime_blocked_private
            AiBlockedReason.SPECIALIZED_FIELD -> R.string.ime_blocked_specialized
            AiBlockedReason.RAW_INPUT -> R.string.ime_blocked_raw
        }
        PanelText(stringResource(message))
    }
}

@Composable
private fun FailurePanel(panel: Panel.Failure, callbacks: ImeUiCallbacks) {
    PanelScaffold(
        title = panel.action?.let { stringResource(it.labelRes()) } ?: stringResource(R.string.app_name),
        onClose = callbacks::onClosePanel,
        footer = {
            if (panel.copyText != null) {
                OutlinedButton(onClick = callbacks::onCopy) {
                    Text(stringResource(if (panel.copied) R.string.ime_copied else R.string.action_copy))
                }
            }
            if (panel.canOpenEditor) OutlinedButton(onClick = callbacks::onOpenEditor) { Text(stringResource(R.string.action_open_editor)) }
            when {
                panel.error == ActionError.ConsentRequired && panel.action != null ->
                    Button(onClick = { callbacks.onAllowOnline(panel.action) }) { Text(stringResource(R.string.error_turn_on)) }
                panel.error == ActionError.Paused -> Button(onClick = callbacks::onTogglePause) { Text(stringResource(R.string.tools_resume)) }
                panel.error == ActionError.OnDeviceUnavailable -> Button(onClick = callbacks::onUseOnline) { Text(stringResource(R.string.action_use_online)) }
                panel.canRetry -> Button(onClick = callbacks::onRetry) { Text(stringResource(R.string.action_retry)) }
                else -> Button(onClick = callbacks::onClosePanel) { Text(stringResource(R.string.action_close)) }
            }
        },
    ) {
        Box(Modifier.padding(top = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
            PanelText(errorMessage(panel.error))
        }
    }
}

@Composable
internal fun errorMessage(error: ActionError): String = when (error) {
    ActionError.Offline -> stringResource(R.string.error_offline)
    ActionError.Timeout -> stringResource(R.string.error_timeout)
    is ActionError.Quota -> stringResource(R.string.error_quota, error.limit, resetTime(error.resetsAt) ?: stringResource(R.string.error_quota_reset_unknown))
    is ActionError.UnsupportedRewrite -> stringResource(R.string.error_unsupported_rewrite, languageName(error.language))
    is ActionError.UnsupportedPair -> if (error.alternatives.isEmpty()) {
        stringResource(R.string.error_unsupported_pair, languageName(error.source), languageName(error.target))
    } else {
        stringResource(
            R.string.error_unsupported_pair_alternatives,
            languageName(error.source),
            languageName(error.target),
            error.alternatives.joinToString(", ") { languageName(it) },
        )
    }
    is ActionError.TooLong -> stringResource(R.string.error_too_long, error.length, error.max)
    ActionError.NoContext -> stringResource(R.string.error_no_context)
    ActionError.NothingToEdit -> stringResource(R.string.error_nothing)
    ActionError.Declined -> stringResource(R.string.error_declined)
    ActionError.Service -> stringResource(R.string.error_service)
    ActionError.Stale -> stringResource(R.string.error_stale)
    ActionError.ConsentRequired -> stringResource(R.string.error_consent_needed)
    ActionError.Paused -> stringResource(R.string.error_paused)
    ActionError.DemoOnly -> stringResource(R.string.error_demo_only)
    ActionError.OrgDisabled -> stringResource(R.string.error_org_disabled)
    ActionError.ZeroTraceRequired -> stringResource(R.string.error_zero_trace_required)
    ActionError.OnDeviceUnavailable -> stringResource(R.string.error_on_device_unavailable)
    is ActionError.ImageQuota -> stringResource(R.string.error_image_quota, error.limit, resetTime(error.resetsAt) ?: stringResource(R.string.error_quota_reset_unknown))
    ActionError.NotEnabled -> stringResource(R.string.error_not_enabled)
    ActionError.ZeroTraceUnsupported -> stringResource(R.string.error_zero_trace_unsupported)
    ActionError.ImageTooLarge -> stringResource(R.string.error_image_too_large)
    ActionError.SpendLimit -> stringResource(R.string.error_spend_limit)
}

private fun resetTime(iso: String?): String? {
    if (iso.isNullOrBlank()) return null
    return runCatching {
        val instant = java.time.Instant.parse(iso)
        java.time.format.DateTimeFormatter.ofLocalizedTime(java.time.format.FormatStyle.SHORT)
            .withZone(java.time.ZoneId.systemDefault())
            .format(instant)
    }.getOrNull()
}

@Composable
internal fun traitSummary(traits: ai.intentkey.core.action.VoiceTraits): String {
    val context = androidx.compose.ui.platform.LocalContext.current
    val parts = ArrayList<String>()
    fun describe(value: Int, low: Int, high: Int) {
        if (value < 2) parts += context.getString(low) else if (value > 2) parts += context.getString(high)
    }
    describe(traits.formality, R.string.voice_formality_low, R.string.voice_formality_high)
    describe(traits.warmth, R.string.voice_warmth_low, R.string.voice_warmth_high)
    describe(traits.directness, R.string.voice_directness_low, R.string.voice_directness_high)
    describe(traits.brevity, R.string.voice_brevity_low, R.string.voice_brevity_high)
    return parts.joinToString(" · ")
}

fun languageName(code: String): String =
    if (code == ActionController.AUTO) code else LanguageCatalog.byCode(code)?.englishName ?: code.uppercase()

fun Formality.labelRes(): Int = when (this) {
    Formality.DEFAULT -> R.string.formality_default
    Formality.FORMAL -> R.string.formality_formal
    Formality.INFORMAL -> R.string.formality_informal
}

