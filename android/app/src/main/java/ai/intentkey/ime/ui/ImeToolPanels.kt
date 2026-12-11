package ai.intentkey.ime.ui

import ai.intentkey.R
import ai.intentkey.core.clarity.FindingCategory
import ai.intentkey.ime.DictationError
import ai.intentkey.ime.DictationState
import ai.intentkey.ime.Panel
import ai.intentkey.ime.SpeechEngine
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.DateFormat
import java.util.Date

/** Intent Anchors: tap words to pin them; neighbouring pinned words become one anchor. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AnchorEditorPanel(panel: Panel.AnchorEditor, callbacks: ImeUiCallbacks) {
    val palette = LocalPalette.current
    val pinnedLabel = stringResource(R.string.anchors_pinned)
    val autoLabel = stringResource(R.string.anchors_auto)
    PanelScaffold(
        title = stringResource(R.string.tools_anchors),
        onClose = callbacks::onClosePanel,
        footer = {
            TextButton(onClick = callbacks::onClearAnchors) { Text(stringResource(R.string.anchors_clear)) }
            Button(onClick = callbacks::onSaveAnchors) { Text(stringResource(R.string.action_done)) }
        },
    ) {
        PanelText(stringResource(R.string.anchors_body), muted = true, size = 13)
        Spacer(Modifier.width(1.dp).heightIn(min = 8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            panel.tokens.forEachIndexed { index, token ->
                val state = when {
                    token.pinned -> pinnedLabel
                    token.autoLocked -> autoLabel
                    else -> ""
                }
                Box(
                    modifier = Modifier
                        .heightIn(min = 40.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(if (token.pinned) palette.accent else palette.key))
                        .let { if (token.autoLocked && !token.pinned) it.border(1.dp, Color(palette.hint), RoundedCornerShape(8.dp)) else it }
                        .clickable(role = Role.Checkbox) { callbacks.onToggleAnchorToken(index) }
                        .semantics { selected = token.pinned; if (state.isNotEmpty()) stateDescription = state }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        (if (token.pinned) "⚓ " else "") + token.text,
                        color = Color(if (token.pinned) palette.onAccent else palette.label),
                        fontSize = 15.sp,
                        fontWeight = if (token.pinned) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }
        PanelText(stringResource(R.string.anchors_auto_note), muted = true, size = 12)
    }
}

/** Ambiguity Radar results: suggestions only; nothing changes unless the user taps one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ClarityPanel(panel: Panel.Clarity, chrome: ChromeState, callbacks: ImeUiCallbacks) {
    val palette = LocalPalette.current
    PanelScaffold(
        title = stringResource(R.string.intent_clarity),
        onClose = callbacks::onClosePanel,
        footer = {
            if (panel.canCheckOnline && !panel.checkedOnline) {
                OutlinedButton(onClick = callbacks::onCheckClarityOnline, enabled = !panel.checkingOnline) {
                    Text(stringResource(if (panel.checkingOnline) R.string.clarity_checking else R.string.clarity_check_online))
                }
            }
            Button(onClick = callbacks::onClosePanel) { Text(stringResource(R.string.action_done)) }
        },
    ) {
        Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            PanelText(
                when (panel.findings.size) {
                    0 -> stringResource(R.string.clarity_none)
                    1 -> stringResource(R.string.clarity_one)
                    else -> stringResource(R.string.clarity_count, panel.findings.size)
                },
            )
        }
        PanelText(stringResource(R.string.clarity_note), muted = true, size = 12)
        if (panel.stale) PanelText(stringResource(R.string.clarity_stale), size = 13)
        if (panel.checkedOnline) PanelText(stringResource(R.string.clarity_online_done), muted = true, size = 12)
        panel.findings.forEachIndexed { index, finding ->
            Column(
                Modifier
                    .padding(top = 10.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(palette.key))
                    .padding(10.dp),
            ) {
                Text("“${finding.text}”", color = Color(palette.onSurface), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    finding.explanation ?: stringResource(categoryText(finding.category)),
                    color = Color(palette.onSurfaceMuted),
                    fontSize = 13.sp,
                )
                if (finding.clarifications.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                        finding.clarifications.forEach { option ->
                            val description = stringResource(R.string.clarity_apply, option)
                            FilterChip(
                                selected = false,
                                onClick = { callbacks.onApplyClarification(index, option) },
                                label = { Text(option) },
                                modifier = Modifier.semantics { contentDescription = description },
                            )
                        }
                    }
                }
            }
        }
        if (chrome.practiceField) PanelText(stringResource(R.string.clarity_practice), muted = true, size = 12)
    }
}

private fun categoryText(category: FindingCategory): Int = when (category) {
    FindingCategory.RELATIVE_DATE -> R.string.clarity_relative_date
    FindingCategory.AMBIGUOUS_TIME -> R.string.clarity_ambiguous_time
    FindingCategory.AMBIGUOUS_NUMERIC_DATE -> R.string.clarity_numeric_date
    FindingCategory.VAGUE_TIMING -> R.string.clarity_vague_timing
    FindingCategory.IDIOM -> R.string.clarity_idiom
    FindingCategory.REGIONAL_MEANING -> R.string.clarity_regional
    FindingCategory.UNCLEAR_REFERENCE -> R.string.clarity_reference
    FindingCategory.DOUBLE_NEGATIVE -> R.string.clarity_double_negative
    FindingCategory.SHOUTING -> R.string.clarity_shouting
    FindingCategory.TONE_RISK -> R.string.clarity_tone
    FindingCategory.OTHER -> R.string.clarity_other
}

/** Intent Recovery: earlier versions from this app, newest first. */
@Composable
internal fun RecoveryPanel(panel: Panel.Recovery, callbacks: ImeUiCallbacks) {
    val palette = LocalPalette.current
    PanelScaffold(
        title = stringResource(R.string.tools_recover),
        onClose = callbacks::onClosePanel,
        footer = if (panel.notFound != null) {
            { OutlinedButton(onClick = callbacks::onCopy) { Text(stringResource(if (panel.copied) R.string.ime_copied else R.string.recovery_copy_original)) } }
        } else null,
    ) {
        PanelText(stringResource(R.string.recovery_body), muted = true, size = 13)
        if (panel.notFound != null) {
            Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { PanelText(stringResource(R.string.recovery_not_found)) }
        }
        if (panel.snapshots.isEmpty()) PanelText(stringResource(R.string.recovery_empty))
        panel.snapshots.forEach { snapshot ->
            Row(
                Modifier
                    .padding(top = 8.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(palette.key))
                    .padding(start = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                    val action = ai.intentkey.core.action.IntentAction.fromWireId(snapshot.action)
                    val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(snapshot.createdAtMillis))
                    Text(
                        (action?.let { stringResource(it.labelRes()) } ?: snapshot.action) + " · " + time +
                            (if (snapshot.anchors.isNotEmpty()) " · " + stringResource(R.string.ime_anchor_count, snapshot.anchors.size) else ""),
                        color = Color(palette.onSurfaceMuted),
                        fontSize = 12.sp,
                    )
                    Text(snapshot.original, color = Color(palette.onSurface), fontSize = 14.sp, maxLines = 2)
                }
                TextButton(onClick = { callbacks.onRestoreSnapshot(snapshot.id) }) { Text(stringResource(R.string.recovery_restore)) }
                IconButton(onClick = { callbacks.onDeleteSnapshot(snapshot.id) }) {
                    Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.action_delete), tint = Color(palette.onSurfaceMuted))
                }
            }
        }
    }
}

/** Phrase library, organization phrases and parked drafts. Tapping inserts at the cursor. */
@Composable
internal fun PhrasesPanel(panel: Panel.Phrases, callbacks: ImeUiCallbacks) {
    val palette = LocalPalette.current
    PanelScaffold(
        title = stringResource(R.string.tools_phrases),
        onClose = callbacks::onClosePanel,
        footer = {
            TextButton(onClick = callbacks::onOpenApp) { Text(stringResource(R.string.phrases_manage)) }
            OutlinedButton(onClick = callbacks::onParkDraft) { Text(stringResource(R.string.tools_park)) }
        },
    ) {
        @Composable
        fun item(title: String, text: String, onDelete: (() -> Unit)? = null) {
            Row(
                Modifier
                    .padding(top = 6.dp)
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(palette.key))
                    .clickable(role = Role.Button) { callbacks.onInsertPhrase(text) }
                    .padding(start = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                    if (title.isNotEmpty()) Text(title, color = Color(palette.onSurface), fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Text(text.replace("{cursor}", "…"), color = Color(palette.onSurfaceMuted), fontSize = 13.sp, maxLines = 2)
                }
                if (onDelete != null) {
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.action_delete), tint = Color(palette.onSurfaceMuted))
                    }
                }
            }
        }
        Label(stringResource(R.string.phrases_yours))
        if (panel.phrases.isEmpty()) PanelText(stringResource(R.string.phrases_empty), muted = true, size = 13)
        panel.phrases.forEach { item(it.title, it.text) }
        if (panel.orgPhrases.isNotEmpty()) {
            Label(stringResource(R.string.phrases_from_org, panel.orgName.orEmpty()))
            panel.orgPhrases.forEach { item(it.title, it.text) }
        }
        Label(stringResource(R.string.phrases_parked))
        if (panel.parked.isEmpty()) PanelText(stringResource(R.string.phrases_parked_empty), muted = true, size = 13)
        panel.parked.forEach { draft ->
            val time = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(draft.createdAtMillis))
            item(time, draft.text) { callbacks.onDeleteParked(draft.id) }
        }
    }
}

/** Cross-App Style Memory for the app in front: a voice profile and cultural register. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AppStylePanel(panel: Panel.AppStyle, callbacks: ImeUiCallbacks) {
    PanelScaffold(
        title = stringResource(R.string.app_style_title, panel.appLabel),
        onClose = callbacks::onClosePanel,
        footer = { Button(onClick = callbacks::onSaveAppStyle) { Text(stringResource(R.string.action_save)) } },
    ) {
        PanelText(stringResource(R.string.app_style_body), muted = true, size = 13)
        Label(stringResource(R.string.app_style_profile))
        if (panel.profiles.isEmpty()) PanelText(stringResource(R.string.app_style_no_profiles), muted = true, size = 13)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = panel.profileId == null, onClick = { callbacks.onAppStyleChanged(null, panel.registerId) }, label = { Text(stringResource(R.string.app_style_default)) })
            panel.profiles.forEach { profile ->
                FilterChip(selected = panel.profileId == profile.id, onClick = { callbacks.onAppStyleChanged(profile.id, panel.registerId) }, label = { Text(profile.name) })
            }
        }
        if (panel.registers.isNotEmpty()) {
            Label(stringResource(R.string.register_title))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = panel.registerId == null, onClick = { callbacks.onAppStyleChanged(panel.profileId, null) }, label = { Text(stringResource(R.string.register_none)) })
                panel.registers.forEach { register ->
                    FilterChip(selected = panel.registerId == register.id, onClick = { callbacks.onAppStyleChanged(panel.profileId, register.id) }, label = { Text(register.label) })
                }
            }
        }
    }
}

/** Dictation: visible recording state, stop/cancel, and transcript review before anything is inserted. */
@Composable
internal fun DictationPanel(state: DictationState, chrome: ChromeState, callbacks: ImeUiCallbacks) {
    val palette = LocalPalette.current
    val engineText = @Composable { engine: SpeechEngine ->
        stringResource(if (engine == SpeechEngine.ON_DEVICE) R.string.dictation_on_device else R.string.dictation_service)
    }
    when (state) {
        is DictationState.Listening -> PanelScaffold(
            title = stringResource(R.string.dictation_listening),
            onClose = callbacks::onDictationCancel,
            footer = {
                OutlinedButton(onClick = callbacks::onDictationCancel) { Text(stringResource(R.string.action_cancel)) }
                Button(onClick = callbacks::onDictationStop) { Text(stringResource(R.string.dictation_stop)) }
            },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                Icon(Icons.Filled.Mic, contentDescription = null, tint = Color(palette.accent), modifier = Modifier.size(28.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.dictation_recording, engineText(state.engine)), color = Color(palette.onSurface), fontSize = 15.sp)
            }
            Meter(0.05f + state.level * 0.95f, palette.accent)
            if (state.partial.isNotBlank()) PanelText(state.partial)
        }
        is DictationState.Review -> PanelScaffold(
            title = stringResource(R.string.dictation_review),
            onClose = callbacks::onDictationCancel,
            footer = {
                TextButton(onClick = callbacks::onDictate) { Text(stringResource(R.string.dictation_again)) }
                Button(onClick = { callbacks.onDictationInsert(state.cleaned ?: state.transcript) }) { Text(stringResource(R.string.action_insert)) }
            },
        ) {
            PanelText(stringResource(R.string.dictation_review_body, engineText(state.engine)), muted = true, size = 13)
            Label(stringResource(R.string.dictation_transcript))
            PanelText(state.transcript)
            state.cleaned?.let {
                Label(stringResource(R.string.dictation_cleaned))
                PanelText(it)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                OutlinedButton(onClick = callbacks::onDictationCleanLocal, enabled = !state.cleaning) { Text(stringResource(R.string.dictation_clean_local)) }
                if (chrome.hasConsent && !chrome.preferOnDevice) {
                    OutlinedButton(onClick = callbacks::onDictationCleanOnline, enabled = !state.cleaning) { Text(stringResource(R.string.dictation_clean_online)) }
                }
            }
            // Voice-to-Action: say what you want ("leave letter, I'm sick tomorrow") and get it written.
            if (!chrome.preferOnDevice) {
                OutlinedButton(onClick = { callbacks.onDictationWrite(state.cleaned ?: state.transcript) }, enabled = !state.cleaning, modifier = Modifier.padding(top = 6.dp)) {
                    Text(stringResource(R.string.dictation_write))
                }
            }
        }
        DictationState.NeedsPermission -> SimpleDictationPanel(
            R.string.dictation_permission, R.string.dictation_allow_mic, callbacks::onDictationAllowMic, callbacks,
        )
        DictationState.OnlineSpeechNeeded -> SimpleDictationPanel(
            R.string.dictation_online_needed, R.string.dictation_allow_online, callbacks::onDictationAllowOnline, callbacks,
        )
        DictationState.Unavailable -> SimpleDictationPanel(R.string.dictation_unavailable, null, null, callbacks)
        DictationState.Disabled -> SimpleDictationPanel(R.string.dictation_disabled, null, null, callbacks)
        is DictationState.Failed -> SimpleDictationPanel(
            when (state.error) {
                DictationError.NO_MATCH -> R.string.dictation_no_match
                DictationError.NETWORK -> R.string.dictation_network
                DictationError.AUDIO -> R.string.dictation_audio
                DictationError.BUSY -> R.string.dictation_busy
                DictationError.OTHER -> R.string.dictation_other
            },
            R.string.dictation_again, callbacks::onDictate, callbacks,
        )
    }
}

@Composable
private fun SimpleDictationPanel(message: Int, actionLabel: Int?, onAction: (() -> Unit)?, callbacks: ImeUiCallbacks) {
    PanelScaffold(
        title = stringResource(R.string.tools_dictate),
        onClose = callbacks::onDictationCancel,
        footer = {
            if (actionLabel != null && onAction != null) Button(onClick = onAction) { Text(stringResource(actionLabel)) }
            else Button(onClick = callbacks::onDictationCancel) { Text(stringResource(R.string.action_close)) }
        },
    ) {
        Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { PanelText(stringResource(message)) }
    }
}
