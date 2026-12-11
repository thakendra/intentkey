package ai.intentkey.ime.ui

import ai.intentkey.R
import ai.intentkey.core.action.IntentAction
import ai.intentkey.core.action.IntentAction.Companion.VISIBLE_IN_TOOLBAR
import ai.intentkey.core.situation.SituationAdvisor
import ai.intentkey.ime.ActionUiState
import ai.intentkey.ime.Notice
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Anchor
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.EventNote
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val TopBarHeight = 44.dp

/**
 * The row above the keys: the IntentKey button, then suggestions, the action toolbar, a loading
 * state with Cancel, or the "Inserted · Undo" offer. The large-toolbar setting wraps actions onto
 * two rows of bigger targets for switch access and voice control.
 */
@Composable
fun ImeTopBar(chrome: ChromeState, actions: ActionUiState, callbacks: ImeUiCallbacks) {
    val palette = LocalPalette.current
    val toolbarShown = chrome.toolbarOpen || (chrome.strip.slots.isEmpty() && chrome.strip.correction == null)
    val large = chrome.largeToolbar && toolbarShown && actions.loading == null && actions.inserted == null && actions.notice == null
    Column {
        if (chrome.editBar) EditBar(chrome, callbacks)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = TopBarHeight)
                .background(Color(palette.background)),
            verticalAlignment = if (large) Alignment.Top else Alignment.CenterVertically,
        ) {
            IntentKeyButton(open = chrome.toolbarOpen, enabled = chrome.aiBlockedReason == null, onClick = callbacks::onToggleToolbar)
            Box(Modifier.weight(1f).let { if (large) it else it.height(TopBarHeight) }, contentAlignment = Alignment.CenterStart) {
                when {
                    actions.loading != null -> LoadingRow(actions.loading, callbacks)
                    actions.inserted != null -> NoticeRow(
                        stringResource(R.string.ime_inserted), stringResource(R.string.action_undo), callbacks::onUndoInsert,
                        onLongAction = callbacks::onOpenRecovery,
                    )
                    actions.notice != null -> NoticeRow(noticeText(actions.notice), null, null)
                    chrome.replyClip != null && !chrome.toolbarOpen && chrome.strip.slots.isEmpty() && chrome.strip.correction == null ->
                        ReplyChipRow(chrome.replyClip, callbacks)
                    large -> LargeToolbar(chrome, actions, callbacks)
                    toolbarShown -> ToolbarRow(chrome, actions, callbacks)
                    else -> SuggestionRow(chrome.strip, callbacks)
                }
            }
        }
    }
}

@Composable
private fun noticeText(notice: Notice): String = stringResource(
    when (notice) {
        Notice.INSERTED -> R.string.ime_inserted
        Notice.REPLY_INSERTED -> R.string.reply_inserted
        Notice.CLIP_INSERTED -> R.string.clipboard_inserted
        Notice.TASKS_ADDED -> R.string.tasks_added
        Notice.IMAGE_INSERTED -> R.string.images_inserted
        Notice.IMAGE_COPIED -> R.string.images_copied
        Notice.UNDONE -> R.string.ime_undone
        Notice.UNDO_FAILED -> R.string.ime_undo_failed
        Notice.REDONE -> R.string.notice_redone
        Notice.REDO_FAILED -> R.string.notice_redo_failed
        Notice.COPIED -> R.string.ime_copied
        Notice.RESTORED -> R.string.notice_restored
        Notice.PARKED -> R.string.notice_parked
        Notice.CLARIFIED -> R.string.notice_clarified
        Notice.ANCHORS_SAVED -> R.string.notice_anchors_saved
        Notice.STYLE_SAVED -> R.string.notice_style_saved
        Notice.SHARED -> R.string.notice_shared
    },
)

@Composable
private fun IntentKeyButton(open: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val description = stringResource(if (open) R.string.ime_toolbar_close else R.string.ime_toolbar_open)
    Box(
        modifier = Modifier
            .size(TopBarHeight)
            .clickable(role = Role.Button, onClickLabel = description, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_intentkey_glyph),
            contentDescription = null,
            tint = Color(if (open) palette.accent else palette.label).copy(alpha = if (enabled) 1f else 0.45f),
            modifier = Modifier.size(24.dp),
        )
    }
}

@Composable
private fun ToolbarRow(chrome: ChromeState, actions: ActionUiState, callbacks: ImeUiCallbacks) {
    val order = SituationAdvisor.reorder(chrome.toolbar, chrome.suggested)
    val suggested = chrome.suggested.map { it.action }.toSet()
    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        // Only the chips scroll; More and the privacy status always stay in view.
        Row(
            modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            AiTools(callbacks, large = false)
            order.take(VISIBLE_IN_TOOLBAR).forEach { action ->
                ActionChip(action, action in suggested, large = false) { callbacks.onAction(action) }
            }
        }
        MoreButton(callbacks)
        StatusPills(chrome, actions, callbacks, compact = true)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LargeToolbar(chrome: ChromeState, actions: ActionUiState, callbacks: ImeUiCallbacks) {
    val order = SituationAdvisor.reorder(chrome.toolbar, chrome.suggested)
    val suggested = chrome.suggested.map { it.action }.toSet()
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        AiTools(callbacks, large = true)
        order.take(VISIBLE_IN_TOOLBAR + 2).forEach { action ->
            ActionChip(action, action in suggested, large = true) { callbacks.onAction(action) }
        }
        MoreButton(callbacks, large = true)
        StatusPills(chrome, actions, callbacks)
    }
}

/** Ask AI, Reply, Write, Tasks and Clipboard: icon and a short label, always first in the toolbar. */
@Composable
private fun AiTools(callbacks: ImeUiCallbacks, large: Boolean) {
    ToolButton(Icons.Filled.AutoAwesome, stringResource(R.string.ask_short), large, accent = true, onClick = callbacks::onAskAi)
    ToolButton(Icons.Filled.Forum, stringResource(R.string.reply_short), large, onClick = callbacks::onSmartReplyTool)
    ToolButton(Icons.Filled.EditNote, stringResource(R.string.write_short), large, onClick = callbacks::onWriteForMe)
    ToolButton(Icons.Filled.EventNote, stringResource(R.string.tasks_short), large, onClick = callbacks::onPlanTasks)
    ToolButton(Icons.Filled.ContentPaste, stringResource(R.string.clipboard_short), large, onClick = callbacks::onOpenClipboard)
}

@Composable
private fun ToolButton(icon: ImageVector, label: String, large: Boolean, accent: Boolean = false, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Column(
        modifier = Modifier
            .widthIn(min = if (large) 64.dp else 48.dp)
            .heightIn(min = if (large) 48.dp else 40.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(if (accent) palette.accent else palette.key))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = label }
            .padding(horizontal = 8.dp, vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = null, tint = Color(if (accent) palette.onAccent else palette.label), modifier = Modifier.size(if (large) 20.dp else 17.dp))
        Text(label, color = Color(if (accent) palette.onAccent else palette.label), fontSize = if (large) 12.sp else 10.sp, maxLines = 1, lineHeight = 12.sp)
    }
}

@Composable
private fun ActionChip(action: IntentAction, suggested: Boolean, large: Boolean, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val label = stringResource(action.labelRes())
    val description = if (suggested) stringResource(R.string.ime_suggested_action, label) else label
    Row(
        modifier = Modifier
            .heightIn(min = if (large) 48.dp else 34.dp)
            .clip(RoundedCornerShape(if (large) 24.dp else 17.dp))
            .background(Color(palette.key))
            .let { if (suggested) it.border(BorderStroke(1.5.dp, Color(palette.accent)), RoundedCornerShape(if (large) 24.dp else 17.dp)) else it }
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .padding(horizontal = if (large) 18.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (suggested) {
            Icon(Icons.Filled.Lightbulb, contentDescription = null, tint = Color(palette.accent), modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
        }
        Text(label, color = Color(palette.label), fontSize = if (large) 17.sp else 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun MoreButton(callbacks: ImeUiCallbacks, large: Boolean = false) {
    val palette = LocalPalette.current
    val more = stringResource(R.string.ime_more)
    Box(
        modifier = Modifier
            .size(width = if (large) 56.dp else 40.dp, height = if (large) 48.dp else 36.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(role = Role.Button, onClick = callbacks::onMore)
            .semantics { contentDescription = more },
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Filled.MoreHoriz, contentDescription = null, tint = Color(palette.label))
    }
}

/**
 * Mode indicators: never color alone. In the full toolbar each shows its label; in the compact
 * phone toolbar the icon stands alone (labels stay in the accessibility description). Each is
 * also a toggle where that makes sense.
 */
@Composable
private fun StatusPills(chrome: ChromeState, actions: ActionUiState, callbacks: ImeUiCallbacks, compact: Boolean = false) {
    if (chrome.practiceField) {
        // A short label in the phone toolbar, so it never pushes the action buttons out of view.
        val full = stringResource(R.string.ime_demo_badge)
        Pill(null, if (compact) stringResource(R.string.ime_demo_badge_short) else full, null, full)
        return
    }
    if (actions.anchorCount > 0) {
        val label = stringResource(R.string.ime_anchor_count, actions.anchorCount)
        Pill(Icons.Filled.Anchor, if (compact) actions.anchorCount.toString() else label, callbacks::onOpenAnchors, label)
    }
    chrome.profileName?.let { Pill(Icons.Filled.Person, it, callbacks::onCycleProfile, stringResource(R.string.ime_profile_switch, it), iconOnly = compact) }
    when {
        chrome.preferOnDevice -> Pill(Icons.Filled.PhoneAndroid, stringResource(R.string.ime_badge_on_device), null, iconOnly = compact)
        chrome.cloudPaused -> Pill(Icons.Filled.PauseCircle, stringResource(R.string.ime_badge_paused), callbacks::onTogglePause, stringResource(R.string.ime_resume_online), iconOnly = compact)
        chrome.zeroTrace -> Pill(Icons.Filled.Shield, stringResource(R.string.ime_badge_zero_trace), if (chrome.zeroTraceLocked) null else callbacks::onToggleZeroTrace, stringResource(R.string.ime_zero_trace_desc), iconOnly = compact)
        chrome.onlineOn -> Pill(Icons.Filled.Cloud, stringResource(R.string.ime_badge_online), callbacks::onTogglePause, stringResource(R.string.ime_pause_online), iconOnly = compact)
    }
}

@Composable
private fun Pill(icon: ImageVector?, label: String, onClick: (() -> Unit)?, description: String = label, iconOnly: Boolean = false) {
    val palette = LocalPalette.current
    val showText = !iconOnly || icon == null
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .heightIn(min = 32.dp)
            .let { if (showText) it else it.widthIn(min = 32.dp) }
            .clip(RoundedCornerShape(16.dp))
            .let { if (onClick != null) it.clickable(role = Role.Button, onClick = onClick) else it }
            .semantics(mergeDescendants = true) { contentDescription = description }
            .padding(horizontal = if (showText) 8.dp else 6.dp),
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = Color(palette.hint), modifier = Modifier.size(if (showText) 14.dp else 18.dp))
            if (showText) Spacer(Modifier.width(3.dp))
        }
        if (showText) Text(label, color = Color(palette.hint), fontSize = 12.sp, maxLines = 1)
    }
}

@Composable
private fun SuggestionRow(strip: StripState, callbacks: ImeUiCallbacks) {
    val palette = LocalPalette.current
    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        strip.correction?.let { correction ->
            val description = stringResource(R.string.ime_undo_correction, correction.original)
            Row(
                modifier = Modifier
                    .padding(horizontal = 4.dp)
                    .height(34.dp)
                    .clip(RoundedCornerShape(17.dp))
                    .background(Color(palette.key))
                    .clickable(role = Role.Button, onClick = callbacks::onUndoCorrection)
                    .semantics(mergeDescendants = true) { contentDescription = description }
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = null, tint = Color(palette.label), modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(correction.original, color = Color(palette.label), fontSize = 15.sp, maxLines = 1)
            }
        }
        strip.slots.forEachIndexed { index, slot ->
            if (index > 0) Box(Modifier.width(1.dp).height(20.dp).background(Color(palette.hint).copy(alpha = 0.4f)))
            val description = when {
                slot.expansion != null -> stringResource(R.string.ime_shortcut_expand, slot.expansion)
                slot.keepsTyped -> stringResource(R.string.ime_keep_typed, slot.text)
                else -> slot.text
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clickable(role = Role.Button) { callbacks.onSuggestion(slot) }
                    .semantics { contentDescription = description },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = when {
                        slot.expansion != null -> "→ " + slot.expansion.replace("{cursor}", "")
                        slot.keepsTyped -> "“${slot.text}”"
                        else -> slot.text
                    },
                    color = Color(if (slot.isAutocorrect || slot.expansion != null) palette.accent else palette.label),
                    fontWeight = if (slot.isAutocorrect) FontWeight.Bold else FontWeight.Normal,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun LoadingRow(action: IntentAction, callbacks: ImeUiCallbacks) {
    val palette = LocalPalette.current
    val label = stringResource(action.loadingRes())
    Row(
        modifier = Modifier.fillMaxSize().semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color(palette.accent))
        Spacer(Modifier.width(10.dp))
        Text(label, color = Color(palette.label), fontSize = 15.sp, modifier = Modifier.weight(1f), maxLines = 1)
        TextButton(onClick = callbacks::onCancelLoading) { Text(stringResource(R.string.action_cancel)) }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun NoticeRow(text: String, actionLabel: String?, onAction: (() -> Unit)?, onLongAction: (() -> Unit)? = null) {
    val palette = LocalPalette.current
    Row(
        modifier = Modifier.fillMaxSize().semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = Color(palette.label), fontSize = 15.sp, modifier = Modifier.weight(1f).padding(start = 4.dp))
        if (actionLabel != null && onAction != null) {
            val history = stringResource(R.string.ime_undo_history)
            Box(
                modifier = Modifier
                    .heightIn(min = 40.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .combinedClickable(
                        role = Role.Button,
                        onClick = onAction,
                        onLongClick = onLongAction,
                        onLongClickLabel = history,
                    )
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(actionLabel, color = Color(palette.accent), fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}
