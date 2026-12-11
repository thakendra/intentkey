package ai.intentkey.ui.copilot

import ai.intentkey.R
import ai.intentkey.appGraph
import ai.intentkey.core.theme.ThemeSpec
import ai.intentkey.data.ThemeResult
import ai.intentkey.ime.KeyboardPalette
import ai.intentkey.net.ActionError
import ai.intentkey.net.AssistOutcome
import ai.intentkey.ui.components.BodyText
import ai.intentkey.ui.components.ScreenScaffold
import ai.intentkey.ui.themes.KeyboardPreview
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * AI Theme Creator: "black and gold premium" becomes a keyboard theme. The theme passes the same
 * checks as downloaded ones (contrast included) before it can be applied.
 */
@Composable
fun ThemeCreatorScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val graph = context.appGraph
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var description by rememberSaveable { mutableStateOf("") }
    var theme by remember { mutableStateOf<ThemeSpec?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<ActionError?>(null) }
    val applied = stringResource(R.string.theme_ai_applied)
    val rejected = stringResource(R.string.theme_ai_rejected)

    fun generate(text: String) {
        loading = true
        error = null
        scope.launch {
            when (val outcome = graph.transforms.generateTheme(text.trim())) {
                is AssistOutcome.Success -> theme = outcome.value
                is AssistOutcome.Failure -> error = outcome.error
            }
            loading = false
        }
    }

    ScreenScaffold(title = stringResource(R.string.tool_theme_ai), onBack = onBack, snackbar = snackbar) {
        ConsentGate(stringResource(R.string.tools_consent_title), stringResource(R.string.tools_consent_body, processorName())) {
            androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                BodyText(stringResource(R.string.theme_ai_intro), muted = true)
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it.take(200) },
                    label = { Text(stringResource(R.string.theme_ai_describe)) },
                    trailingIcon = { MicButton(graph.settings.current.activeLanguage) { description = it.take(200) } },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(R.string.theme_ai_example_gold, R.string.theme_ai_example_pastel, R.string.theme_ai_example_neon, R.string.theme_ai_example_nature, R.string.theme_ai_example_dashain).forEach { res ->
                        val example = stringResource(res)
                        AssistChip(onClick = { description = example; generate(example) }, label = { Text(example) })
                    }
                }
                Button(enabled = description.trim().length >= 3 && !loading, onClick = { generate(description) }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.theme_ai_create))
                }
                ResultState(loading, error)
                theme?.let { spec ->
                    Text(spec.name, style = MaterialTheme.typography.titleLarge)
                    if (spec.description.isNotBlank()) BodyText(spec.description, muted = true)
                    KeyboardPreview(KeyboardPalette.fromTheme(spec), rowHeight = 40.dp, description = stringResource(R.string.theme_ai_preview, spec.name), modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            scope.launch {
                                val result = graph.themes.installGenerated(spec)
                                if (result == ThemeResult.Done && graph.themes.apply(spec.id)) snackbar.showSnackbar(applied) else snackbar.showSnackbar(rejected)
                            }
                        }) { Text(stringResource(R.string.theme_ai_apply)) }
                        OutlinedButton(onClick = { generate(description) }, enabled = !loading) { Text(stringResource(R.string.theme_ai_again)) }
                    }
                }
            }
        }
    }
}
