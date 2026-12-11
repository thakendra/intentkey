package ai.intentkey.ime.ui

import ai.intentkey.R
import ai.intentkey.core.lock.CheckConfidence
import ai.intentkey.core.lock.CheckStatus
import ai.intentkey.core.lock.LockIssue
import ai.intentkey.core.register.CulturalRegisters
import ai.intentkey.core.text.ChangeLevel
import ai.intentkey.core.text.DiffSegment
import ai.intentkey.core.text.EditScope
import ai.intentkey.core.text.ReadingBand
import ai.intentkey.core.text.ReadingLevel
import ai.intentkey.core.voice.Trait
import ai.intentkey.ime.Panel
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PreviewPanel(panel: Panel.Preview, callbacks: ImeUiCallbacks) {
    val palette = LocalPalette.current
    val isTranslation = panel.targetLanguage != null
    val title = panel.toneName ?: stringResource(panel.action.labelRes())
    PanelScaffold(
        title = title,
        onClose = callbacks::onClosePanel,
        headerExtra = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val scope = stringResource(
                    when (panel.scopeKind) {
                        EditScope.Kind.SELECTION -> R.string.preview_scope_selection
                        EditScope.Kind.SENTENCE -> R.string.preview_scope_sentence
                        EditScope.Kind.DRAFT -> R.string.preview_scope_draft
                    },
                )
                Text(scope, color = Color(palette.onSurfaceMuted), fontSize = 13.sp, maxLines = 1)
                Spacer(Modifier.width(8.dp))
                ProcessingBadge(panel)
            }
        },
        footer = {
            TextButton(onClick = callbacks::onRetry) { Text(stringResource(R.string.action_retry)) }
            OutlinedButton(onClick = callbacks::onCopy) {
                Text(stringResource(if (panel.copied) R.string.ime_copied else R.string.action_copy))
            }
            Button(onClick = callbacks::onInsert) {
                Text(stringResource(if (panel.confirmingInsert) R.string.action_insert_anyway else R.string.action_insert))
            }
        },
    ) {
        val ready = stringResource(R.string.preview_ready)
        Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite; contentDescription = ready })

        if (isTranslation) {
            FlowRow(verticalArrangement = Arrangement.Center, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val source = languageName(panel.sourceLanguage)
                Text(
                    stringResource(if (panel.sourceUncertain) R.string.preview_detected_unsure else R.string.preview_detected, source) +
                        "  →  " + languageName(panel.targetLanguage ?: ""),
                    color = Color(if (panel.sourceUncertain) palette.warning else palette.onSurfaceMuted),
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 12.dp),
                )
                TextButton(onClick = callbacks::onChangeTranslationSource) { Text(stringResource(R.string.preview_change)) }
            }
            panel.request.register?.let { id ->
                CulturalRegisters.byId(id)?.let { PanelText(stringResource(R.string.preview_register, it.label), muted = true, size = 13) }
            }
        }

        Label(stringResource(R.string.preview_original))
        Text(originalText(panel), color = Color(palette.onSurfaceMuted), fontSize = 15.sp, lineHeight = 21.sp)

        Label(stringResource(if (isTranslation) R.string.preview_translation else R.string.preview_suggestion))
        val context = LocalContext.current
        val changes = panel.diff?.changeSummary().orEmpty()
        val changeList = changes.joinToString("; ") { (from, to) ->
            when {
                from.isEmpty() -> context.getString(R.string.preview_added, to)
                to.isEmpty() -> context.getString(R.string.preview_removed, from)
                else -> context.getString(R.string.preview_changed_from_to, from, to)
            }
        }
        val changeDescription = if (changeList.isEmpty()) "" else context.getString(R.string.preview_changes_summary, changeList)
        Text(
            text = proposedText(panel),
            color = Color(palette.onSurface),
            fontSize = 17.sp,
            lineHeight = 24.sp,
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(Color(palette.key))
                .padding(12.dp)
                .fillMaxWidth()
                .semantics { if (changeDescription.isNotEmpty()) contentDescription = "${panel.proposed}. $changeDescription" },
        )
        if (panel.diff != null && !panel.diff.hasChanges) {
            PanelText(stringResource(R.string.preview_no_changes), muted = true, size = 13)
        }

        IntegritySection(panel)
        if (panel.diffMap.size > 1 || panel.diffMap.any { it.level == ChangeLevel.HEAVY }) DiffMapSection(panel)
        MirrorSection(panel, callbacks)

        if (panel.readingBefore != null && panel.readingAfter != null) {
            Label(stringResource(R.string.preview_reading_level))
            PanelText(stringResource(R.string.preview_reading_change, readingText(panel.readingBefore), readingText(panel.readingAfter)))
        }
        if (panel.culturalNotes.isNotEmpty()) {
            Label(stringResource(R.string.preview_cultural_notes))
            panel.culturalNotes.forEach { PanelText("• $it", size = 14) }
        }
        panel.notes.forEach { note ->
            Text(stringResource(R.string.preview_note, note), color = Color(palette.warning), fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
        }
        if (panel.mixedScript && panel.request.preserveScripts) PanelText(stringResource(R.string.preview_scripts_kept), muted = true, size = 13)

        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 6.dp)) {
            if (panel.scopeKind == EditScope.Kind.SENTENCE) {
                TextButton(onClick = callbacks::onUseWholeMessage) { Text(stringResource(R.string.preview_use_draft)) }
            }
            TextButton(onClick = callbacks::onShareDiff) {
                Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.preview_share_diff))
            }
        }
        ReceiptSection(panel, callbacks)
        panel.quotaRemaining?.let { PanelText(stringResource(R.string.preview_quota, it), muted = true, size = 12) }
    }
}

@Composable
private fun ProcessingBadge(panel: Panel.Preview) {
    val palette = LocalPalette.current
    val (icon, label) = when {
        panel.receipt.engine == ai.intentkey.ime.OnDeviceEngine.GEMINI_NANO -> Icons.Filled.PhoneAndroid to stringResource(R.string.ime_badge_gemini_nano)
        panel.receipt.onDevice -> Icons.Filled.PhoneAndroid to stringResource(R.string.ime_badge_on_device)
        panel.receipt.zeroTrace -> Icons.Filled.Shield to stringResource(R.string.ime_badge_zero_trace)
        else -> Icons.Filled.Cloud to stringResource(R.string.ime_badge_online)
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.semantics(mergeDescendants = true) {}) {
        Icon(icon, contentDescription = null, tint = Color(palette.onSurfaceMuted), modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(3.dp))
        Text(label, color = Color(palette.onSurfaceMuted), fontSize = 12.sp, maxLines = 1)
    }
}

/** Anchor Integrity Score plus each protected value's status, in words. */
@Composable
private fun IntegritySection(panel: Panel.Preview) {
    val palette = LocalPalette.current
    val lock = panel.lock
    val score = lock.integrityScore ?: return
    val warn = lock.requiresConfirmation
    Column(
        Modifier
            .padding(top = 10.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (warn) Color(palette.warning).copy(alpha = 0.12f) else Color(palette.key).copy(alpha = 0.6f))
            .padding(10.dp)
            .semantics(mergeDescendants = true) { if (warn) liveRegion = LiveRegionMode.Polite },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(if (warn) Icons.Filled.WarningAmber else Icons.Filled.Lock, contentDescription = null, tint = Color(if (warn) palette.warning else palette.onSurfaceMuted), modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.preview_integrity, score), color = Color(palette.onSurface), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
        Meter(score / 100f, if (warn) palette.warning else palette.inserted)
        lock.checks.forEach { check ->
            // Span checks quote the protected text; the negation check covers the whole sentence.
            val name = check.span?.text?.let { "“$it”" } ?: stringResource(R.string.lock_negation_short)
            val status = when (check.status) {
                CheckStatus.KEPT -> if (check.renderedAs != null) stringResource(R.string.check_kept_as, check.renderedAs!!) else stringResource(R.string.check_kept)
                CheckStatus.CHANGED -> stringResource(R.string.check_changed)
                CheckStatus.UNVERIFIED -> stringResource(R.string.check_unverified)
            }
            val confidence = when (check.confidence) {
                CheckConfidence.HIGH -> stringResource(R.string.confidence_high)
                CheckConfidence.MEDIUM -> stringResource(R.string.confidence_medium)
                CheckConfidence.LOW -> stringResource(R.string.confidence_low)
            }
            val pinned = if (check.span?.userPinned == true) stringResource(R.string.check_pinned) + " · " else ""
            // How it was matched only qualifies a kept check; "changed (exact match)" reads as a contradiction.
            val detail = if (check.status == CheckStatus.KEPT) " ($confidence)" else ""
            Text(
                "$pinned$name: $status$detail",
                color = Color(if (check.status == CheckStatus.CHANGED) palette.removed else palette.onSurface),
                fontSize = 13.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        lock.issues.filter { it.reason == LockIssue.Reason.NEGATION_ADDED || it.reason == LockIssue.Reason.NEGATION_REMOVED }.forEach { issue ->
            val text = if (issue.reason == LockIssue.Reason.NEGATION_REMOVED) {
                stringResource(R.string.preview_lock_negation_removed, issue.originalText.orEmpty())
            } else {
                stringResource(R.string.preview_lock_negation_added, issue.outputText.orEmpty())
            }
            Text(text, color = Color(palette.onSurface), fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
        }
        if (panel.confirmingInsert) {
            Text(
                stringResource(R.string.preview_lock_confirm),
                color = Color(palette.onSurface),
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

/** How much each sentence changed, with a named level so it never depends on color. */
@Composable
private fun DiffMapSection(panel: Panel.Preview) {
    val palette = LocalPalette.current
    Label(stringResource(R.string.preview_diff_map))
    panel.diffMap.forEachIndexed { index, change ->
        val level = stringResource(
            when (change.level) {
                ChangeLevel.UNCHANGED -> R.string.change_unchanged
                ChangeLevel.LIGHT -> R.string.change_light
                ChangeLevel.MODERATE -> R.string.change_moderate
                ChangeLevel.HEAVY -> R.string.change_heavy
            },
        )
        val label = stringResource(R.string.diff_map_row, index + 1, level, change.changedPercent)
        Column(Modifier.padding(vertical = 3.dp).clearAndSetSemantics { contentDescription = "$label. ${change.sentence}" }) {
            Text(label, color = Color(palette.onSurface), fontSize = 13.sp)
            Meter(change.changedPercent / 100f, if (change.level == ChangeLevel.HEAVY) palette.warning else palette.accent)
        }
    }
}

/** Voice Continuity Mirror: "sounds like you" and the phrases that drifted, with Keep and Closer. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MirrorSection(panel: Panel.Preview, callbacks: ImeUiCallbacks) {
    val palette = LocalPalette.current
    val mirror = panel.mirror ?: return
    Label(stringResource(R.string.mirror_title))
    Text(
        stringResource(R.string.mirror_score, mirror.score, panel.profileName.orEmpty()),
        color = Color(palette.onSurface),
        fontSize = 14.sp,
        fontWeight = FontWeight.Medium,
    )
    Meter(mirror.score / 100f, palette.accent)
    mirror.drifts.forEach { drift ->
        val trait = stringResource(
            when (drift.trait) {
                Trait.FORMALITY -> if (drift.tooHigh) R.string.drift_more_formal else R.string.drift_more_casual
                Trait.WARMTH -> if (drift.tooHigh) R.string.drift_warmer else R.string.drift_cooler
                Trait.DIRECTNESS -> if (drift.tooHigh) R.string.drift_more_direct else R.string.drift_more_hedged
                Trait.BREVITY -> R.string.drift_length
            },
        )
        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("“${drift.phrase}” — $trait", color = Color(palette.onSurface), fontSize = 13.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = { callbacks.onKeepPhrase(drift.phrase) }) { Text(stringResource(R.string.mirror_keep)) }
        }
    }
    if (mirror.drifts.isNotEmpty()) {
        OutlinedButton(onClick = callbacks::onCloserToVoice) { Text(stringResource(R.string.mirror_closer)) }
    }
}

/** "What was sent?" — expandable, built from the request itself. */
@Composable
private fun ReceiptSection(panel: Panel.Preview, callbacks: ImeUiCallbacks) {
    val palette = LocalPalette.current
    val receipt = panel.receipt
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clickable(role = Role.Button, onClick = callbacks::onToggleReceipt),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(if (receipt.onDevice) R.string.receipt_title_local else R.string.receipt_title),
            color = Color(palette.accent),
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
        )
        Icon(if (panel.showReceipt) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = null, tint = Color(palette.accent))
    }
    if (!panel.showReceipt) return
    val lines = buildList {
        if (receipt.onDevice) {
            add(stringResource(if (receipt.engine == ai.intentkey.ime.OnDeviceEngine.GEMINI_NANO) R.string.receipt_gemini_nano else R.string.receipt_on_device))
        } else {
            add(stringResource(R.string.receipt_text, receipt.characters))
            val target = receipt.targetLanguage
            add(
                if (target == null) stringResource(R.string.receipt_language, languageName(receipt.sourceLanguage))
                else stringResource(R.string.receipt_languages, languageName(receipt.sourceLanguage), languageName(target)),
            )
            if (receipt.voiceSent) add(stringResource(R.string.receipt_voice))
            receipt.register?.let { add(stringResource(R.string.receipt_register, CulturalRegisters.byId(it)?.label ?: it)) }
            if (receipt.protectedValues > 0) add(stringResource(R.string.receipt_protected, receipt.protectedValues))
            if (receipt.anchors > 0) add(stringResource(R.string.receipt_anchors, receipt.anchors))
            if (receipt.glossaryTerms > 0) add(stringResource(R.string.receipt_glossary, receipt.glossaryTerms))
            add(stringResource(if (receipt.zeroTrace) R.string.receipt_zero_trace else R.string.receipt_standard))
            add(stringResource(R.string.receipt_not_sent))
        }
    }
    Column(Modifier.padding(bottom = 6.dp)) { lines.forEach { PanelText("• $it", size = 13) } }
}

@Composable
internal fun Meter(fraction: Float, color: Int) {
    val palette = LocalPalette.current
    Box(
        Modifier
            .padding(vertical = 4.dp)
            .fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(Color(palette.hint).copy(alpha = 0.25f)),
    ) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0.02f, 1f)).height(6.dp).background(Color(color)))
    }
}

@Composable
private fun readingText(level: ReadingLevel): String {
    val band = stringResource(
        when (level.band) {
            ReadingBand.VERY_EASY -> R.string.reading_very_easy
            ReadingBand.EASY -> R.string.reading_easy
            ReadingBand.STANDARD -> R.string.reading_standard
            ReadingBand.DIFFICULT -> R.string.reading_difficult
            ReadingBand.VERY_DIFFICULT -> R.string.reading_very_difficult
        },
    )
    return level.grade?.let { stringResource(R.string.reading_grade, band, it) } ?: band
}

@Composable
private fun originalText(panel: Panel.Preview): AnnotatedString {
    val palette = LocalPalette.current
    val diff = panel.diff ?: return AnnotatedString(panel.original)
    return buildAnnotatedString {
        diff.originalView.forEach { segment ->
            if (segment.type == DiffSegment.Type.REMOVED && segment.text.isNotBlank()) {
                withStyle(SpanStyle(color = Color(palette.removed), textDecoration = TextDecoration.LineThrough)) { append(segment.text) }
            } else {
                append(segment.text)
            }
        }
    }
}

@Composable
private fun proposedText(panel: Panel.Preview): AnnotatedString {
    val palette = LocalPalette.current
    val protectedStyle = SpanStyle(background = Color(palette.accent).copy(alpha = 0.18f))
    return buildAnnotatedString {
        val diff = panel.diff
        if (diff == null) {
            append(panel.proposed)
        } else {
            diff.revisionView.forEach { segment ->
                if (segment.type == DiffSegment.Type.INSERTED && segment.text.isNotBlank()) {
                    withStyle(SpanStyle(color = Color(palette.inserted), fontWeight = FontWeight.SemiBold, textDecoration = TextDecoration.Underline)) {
                        append(segment.text)
                    }
                } else {
                    append(segment.text)
                }
            }
        }
        if (length == panel.proposed.length) {
            panel.lock.outputMarks.forEach { range -> if (range.last < length) addStyle(protectedStyle, range.first, range.last + 1) }
        }
    }
}

