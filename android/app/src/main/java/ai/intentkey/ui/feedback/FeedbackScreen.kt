package ai.intentkey.ui.feedback

import ai.intentkey.BuildConfig
import ai.intentkey.R
import ai.intentkey.appGraph
import ai.intentkey.core.action.FeedbackRequest
import ai.intentkey.ui.components.BodyText
import ai.intentkey.ui.components.ScreenScaffold
import ai.intentkey.ui.components.SectionHeader
import ai.intentkey.ui.components.SwitchRow
import android.os.Build
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private val CATEGORIES = listOf(
    "bug" to R.string.feedback_cat_bug,
    "idea" to R.string.feedback_cat_idea,
    "ai_quality" to R.string.feedback_cat_ai,
    "keyboard" to R.string.feedback_cat_keyboard,
    "other" to R.string.feedback_cat_other,
)

/** Send feedback: a rating, a category and optional words. Sent only when the user taps Send. */
@Composable
fun FeedbackScreen(onBack: () -> Unit) {
    val graph = LocalContext.current.appGraph
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var rating by rememberSaveable { mutableIntStateOf(0) }
    var category by rememberSaveable { mutableStateOf("idea") }
    var message by rememberSaveable { mutableStateOf("") }
    var includeDevice by rememberSaveable { mutableStateOf(true) }
    var sending by remember { mutableStateOf(false) }
    val sent = stringResource(R.string.feedback_sent)
    val failed = stringResource(R.string.feedback_failed)
    val device = "${Build.MANUFACTURER} ${Build.MODEL}".trim().take(60)

    ScreenScaffold(title = stringResource(R.string.feedback_title), onBack = onBack, snackbar = snackbar) {
        BodyText(stringResource(R.string.feedback_intro), muted = true)
        SectionHeader(stringResource(R.string.feedback_rating))
        Row {
            (1..5).forEach { star ->
                val label = stringResource(R.string.feedback_star, star)
                IconButton(
                    onClick = { rating = star },
                    modifier = Modifier.semantics {
                        role = Role.RadioButton
                        selected = rating == star
                    },
                ) {
                    Icon(
                        if (star <= rating) Icons.Filled.Star else Icons.Filled.StarBorder,
                        contentDescription = label,
                        tint = if (star <= rating) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(32.dp),
                    )
                }
            }
        }
        SectionHeader(stringResource(R.string.feedback_about))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CATEGORIES.forEach { (id, label) -> FilterChip(selected = category == id, onClick = { category = id }, label = { Text(stringResource(label)) }) }
        }
        OutlinedTextField(
            value = message,
            onValueChange = { message = it.take(2000) },
            label = { Text(stringResource(R.string.feedback_message)) },
            placeholder = { Text(stringResource(R.string.feedback_message_hint)) },
            supportingText = { Text("${message.length} / 2000") },
            minLines = 4,
            modifier = Modifier.fillMaxWidth(),
        )
        SwitchRow(
            title = stringResource(R.string.feedback_include_device),
            subtitle = stringResource(R.string.feedback_device_value, BuildConfig.VERSION_NAME, Build.VERSION.RELEASE, device),
            checked = includeDevice,
            onCheckedChange = { includeDevice = it },
        )
        BodyText(stringResource(R.string.feedback_privacy), muted = true)
        Button(
            enabled = rating > 0 && !sending,
            onClick = {
                sending = true
                scope.launch {
                    val ok = graph.transforms.sendFeedback(
                        FeedbackRequest(
                            rating = rating,
                            category = category,
                            message = message.trim(),
                            appVersion = BuildConfig.VERSION_NAME.take(20).takeIf { includeDevice },
                            androidVersion = Build.VERSION.RELEASE.take(20).takeIf { includeDevice },
                            device = device.takeIf { includeDevice },
                        ),
                    )
                    sending = false
                    if (ok) {
                        rating = 0
                        message = ""
                    }
                    snackbar.showSnackbar(if (ok) sent else failed)
                }
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) { Text(stringResource(if (sending) R.string.feedback_sending else R.string.feedback_send)) }
    }
}
