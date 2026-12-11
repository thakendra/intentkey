package ai.intentkey.ime.ui

import ai.intentkey.R
import ai.intentkey.core.action.Relationship
import ai.intentkey.core.action.ReplyTone
import ai.intentkey.ime.Panel
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** "✨ Reply" for a message copied a moment ago. Nothing is sent until the user taps it. */
@Composable
internal fun ReplyChipRow(preview: String, callbacks: ImeUiCallbacks) {
    val palette = LocalPalette.current
    val label = stringResource(R.string.reply_chip, preview)
    Row(Modifier.fillMaxSize().padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier
                .weight(1f)
                .height(34.dp)
                .clip(RoundedCornerShape(17.dp))
                .background(Color(palette.key))
                .border(1.5.dp, Color(palette.accent), RoundedCornerShape(17.dp))
                .clickable(role = Role.Button, onClick = callbacks::onReplyChip)
                .semantics(mergeDescendants = true) { contentDescription = label }
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.AutoAwesome, null, tint = Color(palette.accent), modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(label, color = Color(palette.label), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = callbacks::onDismissReplyChip, modifier = Modifier.size(40.dp)) {
            Icon(Icons.Filled.Close, stringResource(R.string.reply_chip_dismiss), tint = Color(palette.hint), modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
internal fun ReplyPanel(panel: Panel.Reply, chrome: ChromeState, callbacks: ImeUiCallbacks) {
    val palette = LocalPalette.current
    PanelScaffold(title = stringResource(R.string.reply_title), onClose = callbacks::onClosePanel) {
        if (panel.needsMessage) {
            PanelText(stringResource(R.string.reply_how))
            return@PanelScaffold
        }
        if (panel.message.isNotEmpty()) {
            Text(stringResource(R.string.reply_to_message, panel.message), color = Color(palette.onSurfaceMuted), fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (panel.draft.isNotEmpty()) {
            Text(stringResource(R.string.reply_from_draft, panel.draft), color = Color(palette.onSurfaceMuted), fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(8.dp))
        ChipRow {
            ReplyTone.entries.forEach { tone ->
                // With no message to mirror, "match their style" means keeping the user's own.
                val label = if (tone == ReplyTone.MIRROR && panel.message.isEmpty()) R.string.reply_tone_keep_mine else toneLabel(tone)
                Chip(stringResource(label), panel.tone == tone) { callbacks.onReplyTone(tone) }
            }
        }
        ChipRow {
            Relationship.entries.forEach { rel -> Chip(stringResource(relationshipLabel(rel)), panel.relationship == rel) { callbacks.onReplyRelationship(rel) } }
            ai.intentkey.core.action.ComposeHints.nativeScript(chrome.activeLanguage)?.let { native ->
                Chip(stringResource(scriptLabel(native)), panel.script == native) { callbacks.onReplyScript(native) }
                Chip(stringResource(R.string.reply_script_latn), panel.script == "Latn") { callbacks.onReplyScript("Latn") }
            }
        }
        Spacer(Modifier.height(6.dp))
        when {
            panel.loading -> Row(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalArrangement = Arrangement.Center) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = Color(palette.accent))
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.reply_loading), color = Color(palette.onSurfaceMuted), fontSize = 14.sp)
            }
            panel.error != null -> Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                PanelText(errorMessage(panel.error))
                OutlinedButton(onClick = callbacks::onRetryReply) { Text(stringResource(R.string.action_retry)) }
            }
            else -> panel.variants.forEachIndexed { index, reply ->
                Box(
                    Modifier
                        .padding(top = 6.dp)
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(palette.key))
                        .clickable(role = Role.Button, onClickLabel = stringResource(R.string.reply_insert)) { callbacks.onInsertReply(index) }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(reply, color = Color(palette.onSurface), fontSize = 15.sp)
                }
            }
        }
        if (!panel.loading && panel.error == null && panel.variants.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            PanelText(stringResource(R.string.reply_note), muted = true, size = 12)
        }
    }
}

@Composable
internal fun ChipRow(content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) { content() }
}

@Composable
internal fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Box(
        Modifier
            .heightIn(min = 34.dp)
            .clip(RoundedCornerShape(17.dp))
            .background(Color(if (selected) palette.accent else palette.key))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { if (selected) contentDescription = "$label, selected" }
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = Color(if (selected) palette.onAccent else palette.label), fontSize = 13.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
    }
}

internal fun scriptLabel(script: String) = when (script) {
    "Beng" -> R.string.reply_script_beng
    "Arab" -> R.string.reply_script_arab
    else -> R.string.reply_script_deva
}

private fun toneLabel(tone: ReplyTone) = when (tone) {
    ReplyTone.MIRROR -> R.string.reply_tone_mirror
    ReplyTone.FRIENDLY -> R.string.reply_tone_friendly
    ReplyTone.FORMAL -> R.string.reply_tone_formal
    ReplyTone.PROFESSIONAL -> R.string.reply_tone_professional
    ReplyTone.SHORT -> R.string.reply_tone_short
    ReplyTone.FUNNY -> R.string.reply_tone_funny
}

private fun relationshipLabel(relationship: Relationship) = when (relationship) {
    Relationship.FRIEND -> R.string.reply_rel_friend
    Relationship.FAMILY -> R.string.reply_rel_family
    Relationship.COLLEAGUE -> R.string.reply_rel_colleague
    Relationship.BOSS -> R.string.reply_rel_boss
    Relationship.CUSTOMER -> R.string.reply_rel_customer
    Relationship.ELDER -> R.string.reply_rel_elder
}

/** My images: greetings made in Image Studio. Tap one to insert it into the chat. */
@Composable
internal fun ImagesPanel(panel: Panel.Images, callbacks: ImeUiCallbacks) {
    val palette = LocalPalette.current
    PanelScaffold(
        title = stringResource(R.string.tools_images),
        onClose = callbacks::onClosePanel,
        footer = { androidx.compose.material3.TextButton(onClick = callbacks::onOpenImageStudio) { Text(stringResource(R.string.images_panel_open)) } },
    ) {
        if (panel.paths.isEmpty()) {
            PanelText(stringResource(R.string.images_panel_empty))
            return@PanelScaffold
        }
        val insert = stringResource(R.string.reply_insert)
        panel.paths.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { path ->
                    val thumb = androidx.compose.runtime.remember(path) { thumbnail(path) }
                    Box(
                        Modifier
                            .weight(1f)
                            .height(108.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(palette.key))
                            .clickable(role = Role.Button, onClickLabel = insert) { callbacks.onInsertImage(path) },
                    ) {
                        thumb?.let {
                            androidx.compose.foundation.Image(
                                it.asImageBitmap(),
                                contentDescription = stringResource(R.string.images_saved_desc),
                                modifier = Modifier.fillMaxSize(),
                                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                            )
                        }
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** A small, memory-light preview; the keyboard process stays lean. */
private fun thumbnail(path: String): android.graphics.Bitmap? {
    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeFile(path, bounds)
    var sample = 1
    while (bounds.outWidth / sample > 360) sample *= 2
    return android.graphics.BitmapFactory.decodeFile(path, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
}
