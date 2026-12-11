package ai.intentkey.ui

import ai.intentkey.R
import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * Making IntentKey the keyboard, in as few taps as Android allows: one button that always does the
 * next step. Android requires the user to turn a new keyboard on in Settings once; when they come
 * back, the keyboard picker opens by itself so the second step is a single tap.
 */
@Composable
fun KeyboardSwitchCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val status = rememberKeyboardStatus()
    var waitingForEnable by rememberSaveable { mutableStateOf(false) }
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(waitingForEnable, status.enabled, status.selected, focused) {
        if (waitingForEnable && status.enabled && !status.selected && focused) {
            waitingForEnable = false
            delay(300) // The picker needs the window to have focus again after Settings closes.
            KeyboardSetup.showPicker(context)
        }
    }
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = if (status.selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.primaryContainer),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (status.selected) Icons.Filled.CheckCircle else Icons.Filled.Keyboard, null, Modifier.size(26.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    stringResource(if (status.selected) R.string.switch_ready_title else R.string.switch_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (status.selected) {
                Text(stringResource(R.string.switch_ready_body), style = MaterialTheme.typography.bodyMedium)
                return@Column
            }
            SwitchStep(1, stringResource(R.string.switch_step_enable), done = status.enabled)
            SwitchStep(2, stringResource(R.string.switch_step_choose), done = status.selected)
            Button(
                onClick = {
                    if (!status.enabled) {
                        waitingForEnable = true
                        KeyboardSetup.openKeyboardSettings(context)
                    } else {
                        KeyboardSetup.showPicker(context)
                    }
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            ) { Text(stringResource(if (status.enabled) R.string.switch_button_choose else R.string.switch_button_enable), style = MaterialTheme.typography.titleMedium) }
            Text(
                stringResource(if (status.enabled) R.string.switch_hint_choose else R.string.switch_hint_enable),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SwitchStep(number: Int, label: String, done: Boolean) {
    val state = stringResource(if (done) R.string.switch_step_done else R.string.switch_step_todo)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.semantics(mergeDescendants = true) { stateDescription = state }) {
        Box(
            Modifier.size(26.dp).clip(CircleShape).background(if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface),
            contentAlignment = Alignment.Center,
        ) {
            if (done) Icon(Icons.Filled.Check, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onPrimary)
            else Text(number.toString(), style = MaterialTheme.typography.labelLarge)
        }
        Spacer(Modifier.width(10.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, fontWeight = if (done) FontWeight.Normal else FontWeight.Medium)
    }
}

/** Shown when the app opens and IntentKey isn't the keyboard yet; closes itself once it is. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KeyboardSwitchSheet(onDismiss: () -> Unit) {
    val status = rememberKeyboardStatus()
    LaunchedEffect(status.selected) {
        if (status.selected) {
            delay(1200) // Let the "ready" state show before closing.
            onDismiss()
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 16.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            KeyboardSwitchCard()
            if (!status.selected) {
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text(stringResource(R.string.switch_not_now)) }
            }
        }
    }
}

/**
 * Opens the keyboard picker from outside the app (the app icon's "Switch keyboard" shortcut and the
 * Quick Settings tile), then closes. If IntentKey isn't turned on yet, opens the app's setup instead.
 */
class SwitchKeyboardActivity : Activity() {
    private var pickerShown = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!KeyboardSetup.status(this).enabled) {
            startActivity(Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_DESTINATION, Routes.ENABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            finish()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        when {
            hasFocus && !pickerShown -> {
                pickerShown = true
                KeyboardSetup.showPicker(this)
            }
            // Focus comes back when the picker closes.
            hasFocus && pickerShown -> finish()
        }
    }

    companion object {
        fun intent(context: Context) = Intent(context, SwitchKeyboardActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

/** Quick Settings tile: shows whether IntentKey is the keyboard; a tap opens the keyboard picker. */
class KeyboardTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        val status = KeyboardSetup.status(this)
        tile.state = if (status.selected) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= 29) tile.subtitle = getString(if (status.selected) R.string.switch_tile_on else R.string.switch_tile_off)
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        val intent = SwitchKeyboardActivity.intent(this)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
