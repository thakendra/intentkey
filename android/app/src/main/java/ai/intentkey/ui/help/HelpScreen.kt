package ai.intentkey.ui.help

import ai.intentkey.BuildConfig
import ai.intentkey.R
import ai.intentkey.core.lang.LanguageCatalog
import ai.intentkey.ui.components.BodyText
import ai.intentkey.ui.components.ScreenScaffold
import ai.intentkey.ui.components.SectionHeader
import ai.intentkey.ui.components.SwitchRow
import ai.intentkey.ui.languages.SupportMatrix
import ai.intentkey.ui.startActivitySafely
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private val faq = listOf(
    R.string.faq_q1 to R.string.faq_a1,
    R.string.faq_q2 to R.string.faq_a2,
    R.string.faq_q3 to R.string.faq_a3,
    R.string.faq_q4 to R.string.faq_a4,
    R.string.faq_q5 to R.string.faq_a5,
    R.string.faq_q6 to R.string.faq_a6,
    R.string.faq_q7 to R.string.faq_a7,
    R.string.faq_q8 to R.string.faq_a8,
    R.string.faq_q9 to R.string.faq_a9,
    R.string.faq_q10 to R.string.faq_a10,
    R.string.faq_q11 to R.string.faq_a11,
    R.string.faq_q12 to R.string.faq_a12,
    R.string.faq_q13 to R.string.faq_a13,
)

@Composable
fun HelpScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var query by rememberSaveable { mutableStateOf("") }
    var expanded by rememberSaveable { mutableStateOf(-1) }
    var feedback by rememberSaveable { mutableStateOf("") }
    var diagnostics by rememberSaveable { mutableStateOf(false) }
    val entries = faq.map { (q, a) -> stringResource(q) to stringResource(a) }
    val noEmail = stringResource(R.string.help_no_email_app, BuildConfig.SUPPORT_EMAIL)
    val subject = stringResource(R.string.help_feedback_subject)
    val details = "App ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\nAndroid ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\nDevice ${Build.MANUFACTURER} ${Build.MODEL}"

    ScreenScaffold(title = stringResource(R.string.help_title), onBack = onBack, snackbar = snackbar) {
        OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            label = { Text(stringResource(R.string.help_search)) },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            modifier = Modifier.fillMaxWidth(),
        )
        val visible = entries.withIndex().filter { (_, e) -> query.isBlank() || e.first.contains(query, true) || e.second.contains(query, true) }
        if (visible.isEmpty()) BodyText(stringResource(R.string.help_no_results), muted = true)
        visible.forEach { (index, entry) ->
            Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { expanded = if (expanded == index) -1 else index }.padding(vertical = 8.dp)) {
                Text(entry.first, style = MaterialTheme.typography.titleMedium)
                if (expanded == index || query.isNotBlank()) BodyText(entry.second, muted = true)
            }
        }
        SectionHeader(stringResource(R.string.help_matrix_title))
        SupportMatrix(LanguageCatalog.all)

        SectionHeader(stringResource(R.string.help_feedback_title))
        OutlinedTextField(
            value = feedback, onValueChange = { feedback = it.take(2000) }, minLines = 3,
            label = { Text(stringResource(R.string.help_feedback_hint)) }, modifier = Modifier.fillMaxWidth(),
        )
        SwitchRow(stringResource(R.string.help_include_diagnostics), diagnostics, { diagnostics = it })
        if (diagnostics) {
            BodyText(stringResource(R.string.help_diagnostics_preview), muted = true)
            BodyText(details)
        }
        Button(onClick = {
            val body = feedback + if (diagnostics) "\n\n---\n$details" else ""
            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).apply {
                putExtra(Intent.EXTRA_EMAIL, arrayOf(BuildConfig.SUPPORT_EMAIL))
                putExtra(Intent.EXTRA_SUBJECT, subject)
                putExtra(Intent.EXTRA_TEXT, body)
            }
            if (!context.startActivitySafely(intent)) scope.launch { snackbar.showSnackbar(noEmail) }
        }, enabled = feedback.isNotBlank()) { Text(stringResource(R.string.help_send)) }
    }
}

@Composable
fun LicensesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scowl = remember {
        runCatching { context.assets.open("dict/SCOWL-Copyright.txt").bufferedReader().use { it.readText() } }.getOrDefault("")
    }
    ScreenScaffold(title = stringResource(R.string.settings_licenses), onBack = onBack) {
        BodyText(stringResource(R.string.licenses_body))
        Text(scowl, style = MaterialTheme.typography.bodySmall)
    }
}
