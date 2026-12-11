package ai.intentkey.ui

import ai.intentkey.ime.IntentKeyIme
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

/** Whether IntentKey is enabled in system settings, and whether it is the current keyboard. */
data class KeyboardStatus(val enabled: Boolean, val selected: Boolean)

object KeyboardSetup {

    private fun component(context: Context) = ComponentName(context, IntentKeyIme::class.java)

    fun status(context: Context): KeyboardStatus = runCatching {
        val manager = context.getSystemService(InputMethodManager::class.java) ?: return KeyboardStatus(false, false)
        val ours = component(context)
        val enabled = manager.enabledInputMethodList.any { it.component == ours }
        val selected = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            manager.currentInputMethodInfo?.component == ours
        } else {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
                ?.let(ComponentName::unflattenFromString) == ours
        }
        KeyboardStatus(enabled, enabled && selected)
    }.getOrDefault(KeyboardStatus(false, false))

    fun openKeyboardSettings(context: Context) {
        context.startActivitySafely(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
    }

    fun showPicker(context: Context) {
        context.getSystemService(InputMethodManager::class.java)?.showInputMethodPicker()
    }
}

/** Keyboard status that refreshes when the app resumes or regains focus (e.g. after the picker). */
@Composable
fun rememberKeyboardStatus(): KeyboardStatus {
    val context = LocalContext.current
    var status by remember { mutableStateOf(KeyboardSetup.status(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { status = KeyboardSetup.status(context) }
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused) { status = KeyboardSetup.status(context) }
    // The keyboard picker is a system dialog: watch the settings it changes, so every card and
    // sheet updates the moment the user picks a keyboard, without waiting for a focus change.
    androidx.compose.runtime.DisposableEffect(context) {
        val observer = object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                status = KeyboardSetup.status(context)
            }
        }
        val resolver = context.contentResolver
        runCatching {
            resolver.registerContentObserver(Settings.Secure.getUriFor(Settings.Secure.DEFAULT_INPUT_METHOD), false, observer)
            resolver.registerContentObserver(Settings.Secure.getUriFor(Settings.Secure.ENABLED_INPUT_METHODS), false, observer)
        }
        onDispose {
            runCatching { resolver.unregisterContentObserver(observer) }
        }
    }
    return status
}

fun Context.openUrl(url: String) = startActivitySafely(Intent(Intent.ACTION_VIEW, Uri.parse(url)))

fun Context.startActivitySafely(intent: Intent): Boolean = try {
    startActivity(intent)
    true
} catch (_: ActivityNotFoundException) {
    false
}
