package ai.intentkey.ui.editor

import ai.intentkey.R
import ai.intentkey.appGraph
import ai.intentkey.ui.components.BodyText
import ai.intentkey.ui.components.ScreenScaffold
import ai.intentkey.ui.theme.IntentKeyTheme
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch

/** A plain text box for apps that don't expose their text to keyboards. The clipboard is read only on Paste. */
class EditorActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val graph = appGraph
        setContent {
            val settings by graph.settings.state.collectAsStateWithLifecycle()
            IntentKeyTheme(settings?.theme ?: ai.intentkey.data.ThemeMode.SYSTEM) {
                var text by rememberSaveable { mutableStateOf("") }
                val snackbar = remember { SnackbarHostState() }
                val scope = rememberCoroutineScope()
                val clipboard = getSystemService(ClipboardManager::class.java)
                val copied = stringResource(R.string.editor_copied)
                val empty = stringResource(R.string.editor_clipboard_empty)
                ScreenScaffold(title = stringResource(R.string.editor_title), onBack = ::finish, snackbar = snackbar) {
                    BodyText(stringResource(R.string.editor_body), muted = true)
                    OutlinedTextField(
                        value = text, onValueChange = { text = it }, minLines = 6,
                        label = { Text(stringResource(R.string.editor_hint)) }, modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            val clip = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this@EditorActivity)?.toString()
                            if (clip.isNullOrEmpty()) scope.launch { snackbar.showSnackbar(empty) } else text += clip
                        }) { Text(stringResource(R.string.editor_paste)) }
                        OutlinedButton(onClick = { text = "" }) { Text(stringResource(R.string.editor_clear)) }
                        Button(onClick = {
                            clipboard?.setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), text))
                            scope.launch { snackbar.showSnackbar(copied) }
                        }, enabled = text.isNotEmpty()) { Text(stringResource(R.string.editor_copy)) }
                    }
                }
            }
        }
    }
}
