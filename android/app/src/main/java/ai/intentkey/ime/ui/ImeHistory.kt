package ai.intentkey.ime.ui

import ai.intentkey.R
import ai.intentkey.core.history.TextVersion
import ai.intentkey.core.history.VersionReason
import ai.intentkey.ime.Panel
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val EditBarHeight = 40.dp

/** Undo, Redo, Reply and AI Edit, above the suggestion row. Dimmed when unavailable. */
@Composable
fun EditBar(chrome: ChromeState, callbacks: ImeUiCallbacks) {
    val palette = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().height(EditBarHeight).background(Color(palette.background)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EditBarButton(Icons.AutoMirrored.Filled.Undo, stringResource(R.string.edit_undo), chrome.canUndo, callbacks::onEditUndo)
        EditBarButton(Icons.AutoMirrored.Filled.Redo, stringResource(R.string.edit_redo), chrome.canRedo, callbacks::onEditRedo)
        EditBarButton(Icons.Filled.Forum, stringResource(R.string.reply_short), chrome.aiBlockedReason == null, callbacks::onSmartReplyTool)
        EditBarButton(Icons.Filled.AutoAwesome, stringResource(R.string.edit_ai), chrome.aiBlockedReason == null, callbacks::onAiEdit)
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.EditBarButton(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Row(
        Modifier
            .weight(1f)
            .height(EditBarHeight)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = label }
            .alpha(if (enabled) 1f else 0.38f),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = Color(palette.label), modifier = Modifier.size(18.dp))
        Spacer(Modifier.size(6.dp))
        Text(label, color = Color(palette.label), fontSize = 13.sp, maxLines = 1)
    }
}

/** Text History: earlier versions of this field, newest first; restoring asks first. */
@Composable
internal fun HistoryPanel(panel: Panel.History, callbacks: ImeUiCallbacks) {
    val palette = LocalPalette.current
    val confirming = panel.confirming
    PanelScaffold(
        title = stringResource(R.string.history_title),
        onClose = if (confirming != null) callbacks::onCancelRestore else callbacks::onClosePanel,
        footer = when {
            confirming != null -> {
                {
                    TextButton(onClick = callbacks::onCancelRestore) { Text(stringResource(R.string.action_cancel)) }
                    Button(onClick = callbacks::onConfirmRestore) { Text(stringResource(R.string.history_restore)) }
                }
            }
            panel.earlierAiEdits > 0 -> {
                { TextButton(onClick = callbacks::onOpenRecovery) { Text(stringResource(R.string.history_earlier_ai, panel.earlierAiEdits)) } }
            }
            else -> null
        },
    ) {
        PanelText(stringResource(R.string.history_subtitle), muted = true, size = 13)
        if (panel.failed) {
            Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { PanelText(stringResource(R.string.history_failed)) }
        }
        when {
            !panel.recording -> PanelText(stringResource(R.string.history_off))
            confirming != null -> {
                Label(stringResource(R.string.history_current))
                VersionCard(panel.current ?: stringResource(R.string.history_unreadable), null)
                Label(stringResource(R.string.history_restore_to, versionLabel(confirming)))
                VersionCard(confirming.text, null)
                PanelText(stringResource(R.string.history_restore_note), muted = true, size = 13)
            }
            else -> {
                Label(stringResource(R.string.history_current))
                VersionCard(panel.current ?: stringResource(R.string.history_unreadable), null)
                if (panel.versions.isEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    PanelText(stringResource(R.string.history_empty), muted = true)
                } else {
                    Label(stringResource(R.string.history_earlier))
                    panel.versions.forEach { version ->
                        VersionCard(version.text, versionLabel(version)) { callbacks.onPreviewVersion(version.id) }
                    }
                }
            }
        }
    }
}

@Composable
private fun VersionCard(text: String, label: String?, onClick: (() -> Unit)? = null) {
    val palette = LocalPalette.current
    Column(
        Modifier
            .padding(top = 6.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color(palette.key))
            .let { if (onClick != null) it.clickable(role = Role.Button, onClick = onClick) else it }
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        if (label != null) Text(label, color = Color(palette.onSurfaceMuted), fontSize = 12.sp)
        Text(text.ifEmpty { "—" }, color = Color(palette.onSurface), fontSize = 14.sp, maxLines = if (onClick != null) 3 else 8)
    }
}

@Composable
private fun versionLabel(version: TextVersion): String {
    val reason = stringResource(
        when (version.reason) {
            VersionReason.ORIGINAL -> R.string.history_reason_original
            VersionReason.PAUSE -> R.string.history_reason_pause
            VersionReason.BEFORE_REPLACE -> R.string.history_reason_before_ai
            VersionReason.AFTER_REPLACE -> R.string.history_reason_after_ai
            VersionReason.BEFORE_DELETE -> R.string.history_reason_before_delete
            VersionReason.BEFORE_RESTORE -> R.string.history_reason_before_restore
        },
    )
    val now = System.currentTimeMillis()
    val time = if (now - version.atMillis < DateUtils.MINUTE_IN_MILLIS) stringResource(R.string.history_just_now)
    else DateUtils.getRelativeTimeSpanString(version.atMillis, now, DateUtils.MINUTE_IN_MILLIS).toString()
    return "$reason · $time"
}
