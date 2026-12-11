package ai.intentkey.ui.study

import ai.intentkey.R
import ai.intentkey.appGraph
import ai.intentkey.core.action.StudyCard
import ai.intentkey.core.action.StudyLevel
import ai.intentkey.core.action.StudyMode
import ai.intentkey.core.action.StudyQuestion
import ai.intentkey.core.action.StudyRequest
import ai.intentkey.core.action.StudyResponse
import ai.intentkey.core.study.DeckCard
import ai.intentkey.core.study.Leitner
import ai.intentkey.core.study.StudyDeck
import ai.intentkey.ime.ui.errorMessage
import ai.intentkey.net.ActionError
import ai.intentkey.net.AssistOutcome
import ai.intentkey.ui.components.BodyText
import ai.intentkey.ui.components.InfoCard
import ai.intentkey.ui.components.ScreenScaffold
import ai.intentkey.ui.components.SectionHeader
import ai.intentkey.ui.images.ImageTools
import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/** A page photo or PDF the user attached; only sent when they tap Make it. */
private class Attachment(val name: String, val mimeType: String, val base64: String)

private const val MAX_FILE_BYTES = 3_400_000
private const val MAX_NOTES = 20_000

/**
 * Study assistant: notes, a photo of a page or a PDF become a summary, a simple explanation, key
 * points, a quiz or flashcards. Flashcards can be saved on the phone and reviewed with spaced repetition.
 */
@Composable
fun StudyScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val graph = context.appGraph
    val data by graph.privateData.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var tab by rememberSaveable { mutableStateOf(0) }

    ScreenScaffold(title = stringResource(R.string.study_title), onBack = onBack, snackbar = snackbar) {
        BodyText(stringResource(R.string.study_subtitle), muted = true)
        val due = data?.studyDecks?.sumOf { it.dueCount(System.currentTimeMillis()) } ?: 0
        PrimaryTabRow(selectedTabIndex = tab, containerColor = MaterialTheme.colorScheme.background) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text(stringResource(R.string.study_tab_new)) })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text(if (due > 0) stringResource(R.string.study_tab_decks_due, due) else stringResource(R.string.study_tab_decks)) })
        }
        if (tab == 1) {
            DecksTab(data?.studyDecks.orEmpty())
            return@ScreenScaffold
        }
        if (data != null && data?.cloudConsent == null) {
            InfoCard(
                title = stringResource(R.string.study_consent_title),
                body = stringResource(R.string.study_consent_body, data?.serviceConfig?.processing?.processors?.firstOrNull() ?: stringResource(R.string.processor_default)),
                icon = Icons.Filled.AutoAwesome,
            )
            Button(onClick = {
                scope.launch {
                    val version = graph.privateData.current.serviceConfig?.processing?.policyVersion ?: "2026-10-24"
                    graph.privateData.grantConsent(version, System.currentTimeMillis())
                }
            }) { Text(stringResource(R.string.ime_consent_allow)) }
            return@ScreenScaffold
        }
        NewTab(snackbar, onSaved = { tab = 1 })
    }
}

@Composable
private fun NewTab(snackbar: SnackbarHostState, onSaved: () -> Unit) {
    val context = LocalContext.current
    val graph = context.appGraph
    val scope = rememberCoroutineScope()
    var notes by rememberSaveable { mutableStateOf("") }
    var attachment by remember { mutableStateOf<Attachment?>(null) }
    var mode by rememberSaveable { mutableStateOf(StudyMode.SUMMARY) }
    var level by rememberSaveable { mutableStateOf(StudyLevel.SCHOOL) }
    var language by rememberSaveable { mutableStateOf("auto") }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<ActionError?>(null) }
    var result by remember { mutableStateOf<StudyResponse?>(null) }
    val tooLarge = stringResource(R.string.study_file_too_large)
    val unreadable = stringResource(R.string.study_file_unreadable)

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            // Large enough to keep small print readable, small enough for the upload limit.
            val prepared = withContext(Dispatchers.Default) { ImageTools.prepareForUpload(context, uri, maxSide = 2000) }
            when {
                prepared == null -> snackbar.showSnackbar(unreadable)
                prepared.first.size > MAX_FILE_BYTES -> snackbar.showSnackbar(tooLarge)
                else -> attachment = Attachment(displayName(context, uri) ?: "photo.jpg", "image/jpeg", Base64.encodeToString(prepared.first, Base64.NO_WRAP))
            }
        }
    }
    val pdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val bytes = withContext(Dispatchers.IO) { readLimited(context, uri, MAX_FILE_BYTES) }
            when {
                bytes == null -> snackbar.showSnackbar(tooLarge)
                bytes.size < 5 || String(bytes, 0, 5, Charsets.ISO_8859_1) != "%PDF-" -> snackbar.showSnackbar(unreadable)
                else -> attachment = Attachment(displayName(context, uri) ?: "notes.pdf", "application/pdf", Base64.encodeToString(bytes, Base64.NO_WRAP))
            }
        }
    }

    SectionHeader(stringResource(R.string.study_material))
    OutlinedTextField(
        value = notes,
        onValueChange = { notes = it.take(MAX_NOTES) },
        label = { Text(stringResource(R.string.study_notes_hint)) },
        minLines = 4,
        maxLines = 10,
        modifier = Modifier.fillMaxWidth(),
    )
    val current = attachment
    if (current != null) {
        Surface(shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (current.mimeType == "application/pdf") Icons.Filled.PictureAsPdf else Icons.Filled.AddPhotoAlternate, null)
                Spacer(Modifier.width(8.dp))
                Text(current.name, modifier = Modifier.weight(1f), maxLines = 1)
                IconButton(onClick = { attachment = null }) { Icon(Icons.Filled.Close, stringResource(R.string.study_remove_file)) }
            }
        }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                Icon(Icons.Filled.AddPhotoAlternate, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.study_add_photo))
            }
            OutlinedButton(onClick = { pdfPicker.launch(arrayOf("application/pdf")) }) {
                Icon(Icons.Filled.PictureAsPdf, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.study_add_pdf))
            }
        }
    }

    SectionHeader(stringResource(R.string.study_mode))
    ChipRow {
        StudyMode.entries.forEach { m -> FilterChip(selected = mode == m, onClick = { mode = m }, label = { Text(stringResource(modeLabel(m))) }) }
    }
    ChipRow {
        StudyLevel.entries.forEach { l -> FilterChip(selected = level == l, onClick = { level = l }, label = { Text(stringResource(levelLabel(l))) }) }
    }
    ChipRow {
        STUDY_LANGUAGES.forEach { (code, label) ->
            FilterChip(selected = language == code, onClick = { language = code }, label = { Text(if (code == "auto") stringResource(R.string.study_lang_auto) else label) })
        }
    }

    val hasMaterial = notes.isNotBlank() || attachment != null
    Button(
        onClick = {
            loading = true
            error = null
            result = null
            val request = StudyRequest(
                mode = mode,
                text = notes.trim().takeIf { it.isNotEmpty() },
                file = attachment?.base64,
                mimeType = attachment?.mimeType,
                language = language,
                level = level,
            )
            scope.launch {
                when (val outcome = graph.transforms.study(request, notes.length)) {
                    is AssistOutcome.Success -> result = outcome.value
                    is AssistOutcome.Failure -> error = outcome.error
                }
                loading = false
            }
        },
        enabled = hasMaterial && !loading,
        modifier = Modifier.fillMaxWidth(),
    ) { Text(stringResource(R.string.study_make)) }
    if (!hasMaterial) BodyText(stringResource(R.string.study_need_material), muted = true)

    when {
        loading -> Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
            Text(stringResource(R.string.study_loading))
        }
        error != null -> Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { BodyText(errorMessage(error!!)) }
        result != null -> Result(result!!, snackbar, onSave = { title, cards ->
            scope.launch {
                graph.privateData.saveDeck(StudyDeck(UUID.randomUUID().toString(), title, System.currentTimeMillis(), cards.map { DeckCard(it.front, it.back) }))
                onSaved()
            }
        })
    }
}

@Composable
private fun Result(result: StudyResponse, snackbar: SnackbarHostState, onSave: (String, List<StudyCard>) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val copied = stringResource(R.string.ime_copied)
    val title = result.title.ifBlank { stringResource(R.string.study_untitled) }
    SectionHeader(title)
    if (result.text.isNotBlank()) {
        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
            Text(result.text, modifier = Modifier.padding(14.dp), style = MaterialTheme.typography.bodyLarge)
        }
        TextButton(onClick = {
            context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(title, result.text))
            scope.launch { snackbar.showSnackbar(copied) }
        }) {
            Icon(Icons.Filled.ContentCopy, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.action_copy))
        }
    }
    if (result.questions.isNotEmpty()) Quiz(result.questions)
    if (result.cards.isNotEmpty()) {
        result.cards.forEach { card -> FlipCard(card.front, card.back) }
        Button(onClick = { onSave(title, result.cards) }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.study_save_deck, result.cards.size))
        }
    }
    BodyText(stringResource(R.string.study_note), muted = true)
}

/** One question at a time is too slow on a phone: all questions show, each answered with a tap. */
@Composable
private fun Quiz(questions: List<StudyQuestion>) {
    val answers = remember(questions) { mutableStateMapOf<Int, Int>() }
    questions.forEachIndexed { index, q ->
        Surface(shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${index + 1}. ${q.question}", fontWeight = FontWeight.SemiBold)
                val chosen = answers[index]
                q.options.forEachIndexed { option, text ->
                    val color = when {
                        chosen == null -> MaterialTheme.colorScheme.surface
                        option == q.answer -> MaterialTheme.colorScheme.primaryContainer
                        option == chosen -> MaterialTheme.colorScheme.errorContainer
                        else -> MaterialTheme.colorScheme.surface
                    }
                    val mark = when {
                        chosen == null -> ""
                        option == q.answer -> "✓ "
                        option == chosen -> "✗ "
                        else -> ""
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = color,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(enabled = chosen == null) { answers[index] = option },
                    ) {
                        Text(mark + text, modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp))
                    }
                }
                if (chosen != null && q.explanation.isNotBlank()) {
                    Text(q.explanation, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                }
            }
        }
    }
    if (answers.size == questions.size) {
        val score = questions.indices.count { answers[it] == questions[it].answer }
        Text(stringResource(R.string.study_score, score, questions.size), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
}

@Composable
private fun FlipCard(front: String, back: String) {
    var flipped by remember(front) { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (flipped) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(onClickLabel = stringResource(R.string.study_flip)) { flipped = !flipped },
    ) {
        Text(if (flipped) back else front, modifier = Modifier.padding(14.dp), style = MaterialTheme.typography.bodyLarge)
    }
}

/** Saved decks; due cards are reviewed weakest first (Leitner boxes). */
@Composable
private fun DecksTab(decks: List<StudyDeck>) {
    val graph = LocalContext.current.appGraph
    val scope = rememberCoroutineScope()
    var reviewing by remember { mutableStateOf<String?>(null) }
    val deck = decks.firstOrNull { it.id == reviewing }
    if (deck != null) {
        Review(deck, onDone = { reviewing = null }, onUpdate = { updated -> scope.launch { graph.privateData.saveDeck(updated) } })
        return
    }
    if (decks.isEmpty()) {
        BodyText(stringResource(R.string.study_decks_empty), muted = true)
        return
    }
    val now = System.currentTimeMillis()
    decks.forEach { d ->
        Surface(shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            Row(Modifier.fillMaxWidth().clickable { reviewing = d.id }.padding(start = 14.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(d.title, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.study_deck_counts, d.cards.size, d.dueCount(now)), style = MaterialTheme.typography.bodySmall)
                }
                IconButton(onClick = { scope.launch { graph.privateData.deleteDeck(d.id) } }) {
                    Icon(Icons.Filled.Delete, stringResource(R.string.study_delete_deck))
                }
            }
        }
    }
}

@Composable
private fun Review(deck: StudyDeck, onDone: () -> Unit, onUpdate: (StudyDeck) -> Unit) {
    // The session's order is fixed when it starts, so saving a card doesn't reshuffle the queue.
    val queue = remember(deck.id) { Leitner.dueOrder(deck, System.currentTimeMillis()).toMutableList() }
    var position by remember(deck.id) { mutableStateOf(0) }
    var shown by remember(deck.id) { mutableStateOf(false) }
    var current by remember(deck.id) { mutableStateOf(deck) }
    SectionHeader(deck.title)
    val index = queue.getOrNull(position)
    if (index == null) {
        BodyText(stringResource(R.string.study_review_done))
        Button(onClick = onDone) { Text(stringResource(R.string.study_back_to_decks)) }
        return
    }
    val card = current.cards[index]
    Text(stringResource(R.string.study_review_progress, position + 1, queue.size), style = MaterialTheme.typography.bodySmall)
    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(card.front, style = MaterialTheme.typography.titleMedium)
            if (shown) Text(card.back, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
    }
    if (!shown) {
        Button(onClick = { shown = true }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.study_show_answer)) }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            listOf(false to R.string.study_missed, true to R.string.study_knew).forEach { (knew, label) ->
                val action = {
                    val reviewed = Leitner.review(card, knew, System.currentTimeMillis())
                    current = current.copy(cards = current.cards.toMutableList().also { it[index] = reviewed })
                    onUpdate(current)
                    // A missed card comes back at the end of this session.
                    if (!knew) queue.add(index)
                    position += 1
                    shown = false
                }
                if (knew) Button(onClick = action, modifier = Modifier.weight(1f)) { Text(stringResource(label)) }
                else OutlinedButton(onClick = action, modifier = Modifier.weight(1f)) { Text(stringResource(label)) }
            }
        }
    }
    TextButton(onClick = onDone) { Text(stringResource(R.string.study_back_to_decks)) }
}

@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

private val STUDY_LANGUAGES = listOf("auto" to "", "en" to "English", "ne" to "नेपाली", "hi" to "हिन्दी", "bn" to "বাংলা", "ur" to "اردو")

private fun modeLabel(mode: StudyMode) = when (mode) {
    StudyMode.SUMMARY -> R.string.study_mode_summary
    StudyMode.EXPLAIN -> R.string.study_mode_explain
    StudyMode.KEY_POINTS -> R.string.study_mode_key_points
    StudyMode.QUIZ -> R.string.study_mode_quiz
    StudyMode.FLASHCARDS -> R.string.study_mode_flashcards
}

private fun levelLabel(level: StudyLevel) = when (level) {
    StudyLevel.SCHOOL -> R.string.study_level_school
    StudyLevel.COLLEGE -> R.string.study_level_college
    StudyLevel.GENERAL -> R.string.study_level_general
}

private fun displayName(context: android.content.Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    }
}.getOrNull()

/** Reads at most [limit] bytes; null when the file is bigger (or can't be read). */
private fun readLimited(context: android.content.Context, uri: Uri, limit: Int): ByteArray? = runCatching {
    context.contentResolver.openInputStream(uri)?.use { input ->
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            out.write(buffer, 0, read)
            if (out.size() > limit) return@use null
        }
        out.toByteArray()
    }
}.getOrNull()
