package ai.intentkey.ui.images

import ai.intentkey.R
import ai.intentkey.appGraph
import ai.intentkey.core.action.ImageAskRequest
import ai.intentkey.ime.ui.errorMessage
import ai.intentkey.net.AssistOutcome
import ai.intentkey.ui.components.BodyText
import ai.intentkey.ui.components.InfoCard
import ai.intentkey.ui.components.ScreenScaffold
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Ask about an image: the user picks or shares a picture and asks a question about it.
 * The picture is sent only when the user taps Ask. (Image generation was removed.)
 */
@Composable
fun ImageStudioScreen(onBack: () -> Unit, sharedImage: Uri? = null) {
    val context = LocalContext.current
    val graph = context.appGraph
    val data by graph.privateData.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    ScreenScaffold(title = stringResource(R.string.studio_images_title), onBack = onBack, snackbar = snackbar) {
        BodyText(stringResource(R.string.studio_images_subtitle), muted = true)
        if (data != null && data?.cloudConsent == null) {
            InfoCard(
                title = stringResource(R.string.images_consent_title),
                body = stringResource(R.string.images_consent_body, data?.serviceConfig?.processing?.processors?.firstOrNull() ?: stringResource(R.string.processor_default)),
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
        AskTab(sharedImage)
    }
}

private val QUESTIONS = listOf(
    R.string.ask_q_say,
    R.string.ask_q_reply,
    R.string.ask_q_summary,
    R.string.ask_q_nepali,
    R.string.ask_q_simple,
)

@Composable
private fun AskTab(sharedImage: Uri?) {
    val context = LocalContext.current
    val graph = context.appGraph
    val scope = rememberCoroutineScope()
    var prepared by remember { mutableStateOf<Pair<ByteArray, Bitmap>?>(null) }
    var question by rememberSaveable { mutableStateOf("") }
    var answer by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<ai.intentkey.net.ActionError?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            prepared = withContext(Dispatchers.IO) { ImageTools.prepareForUpload(context, uri) }
            answer = null
            error = if (prepared == null) ai.intentkey.net.ActionError.ImageTooLarge else null
        }
    }
    LaunchedEffect(sharedImage) {
        if (sharedImage != null) prepared = withContext(Dispatchers.IO) { ImageTools.prepareForUpload(context, sharedImage) }
    }

    BodyText(stringResource(R.string.ask_body))
    val current = prepared
    if (current == null) {
        OutlinedButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
            Icon(Icons.Filled.AddPhotoAlternate, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.ask_pick))
        }
        BodyText(stringResource(R.string.ask_share_hint), muted = true)
        return
    }
    Image(
        current.second.asImageBitmap(),
        contentDescription = stringResource(R.string.ask_image_desc),
        modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp).clip(RoundedCornerShape(14.dp)),
        contentScale = ContentScale.Fit,
    )
    TextButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text(stringResource(R.string.ask_change)) }
    ChipLine {
        QUESTIONS.forEach { id ->
            val text = stringResource(id)
            FilterChip(selected = question == text, onClick = { question = text }, label = { Text(text) })
        }
    }
    OutlinedTextField(
        value = question,
        onValueChange = { question = it.take(500) },
        label = { Text(stringResource(R.string.ask_question)) },
        modifier = Modifier.fillMaxWidth(),
    )
    Button(
        onClick = {
            busy = true
            error = null
            answer = null
            scope.launch {
                val image = withContext(Dispatchers.Default) { Base64.encodeToString(current.first, Base64.NO_WRAP) }
                when (val outcome = graph.transforms.askImage(ImageAskRequest(image, "image/jpeg", question.trim()))) {
                    is AssistOutcome.Success -> answer = outcome.value
                    is AssistOutcome.Failure -> error = outcome.error
                }
                busy = false
            }
        },
        enabled = !busy && question.isNotBlank(),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
        else Text(stringResource(R.string.ask_send))
    }
    BodyText(stringResource(R.string.ask_privacy), muted = true)
    error?.let { Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { BodyText(errorMessage(it)) } }
    answer?.let { text ->
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }) {
            Column(Modifier.padding(16.dp)) {
                Text(text, style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = {
                    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("IntentKey", text))
                }) {
                    Icon(Icons.Filled.ContentCopy, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.ask_copy))
                }
            }
        }
    }
}

@Composable
private fun ChipLine(content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}
