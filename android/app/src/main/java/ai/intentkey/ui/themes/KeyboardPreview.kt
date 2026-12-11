package ai.intentkey.ui.themes

import ai.intentkey.core.layout.KeyboardLayouts
import ai.intentkey.core.layout.LayoutOptions
import ai.intentkey.core.policy.KeyboardMode
import ai.intentkey.ime.KeyboardPalette
import ai.intentkey.ime.KeyboardView
import android.view.inputmethod.EditorInfo
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

/**
 * A theme drawn by the real keyboard renderer: the same [KeyboardView] the keyboard uses, with a
 * representative English layout, special keys, an accent Send key and a suggestion strip.
 * Touches go to [onClick] (if any) instead of the keys.
 */
@Composable
fun KeyboardPreview(
    palette: KeyboardPalette,
    rowHeight: Dp,
    description: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val density = LocalDensity.current
    val rowPx = with(density) { rowHeight.roundToPx() }
    val page = remember {
        KeyboardLayouts.letters(LayoutOptions(language = "en", mode = KeyboardMode.TEXT, numberRow = false, showLanguageKey = false, showEmojiKey = true))
    }
    val background = if (palette.backgroundGradient.size > 1) Brush.verticalGradient(palette.backgroundGradient.map(::Color))
    else Brush.verticalGradient(listOf(Color(palette.background), Color(palette.background)))
    Box(modifier.clip(RoundedCornerShape(14.dp)).clearAndSetSemantics { contentDescription = description }) {
        Column(Modifier.fillMaxWidth().background(Color(palette.background))) {
            // Suggestion strip, scaled with the keys.
            Row(
                Modifier.fillMaxWidth().height(rowHeight * 0.75f).padding(horizontal = rowHeight * 0.3f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                val size = with(density) { (rowHeight * 0.3f).toSp() }
                Box(Modifier.size(rowHeight * 0.22f).clip(CircleShape).background(Color(palette.accent)))
                Text("Hello", color = Color(palette.label), fontSize = size, fontWeight = FontWeight.Medium)
                Text("Hi", color = Color(palette.hint), fontSize = size)
                Text("Hey", color = Color(palette.hint), fontSize = size)
            }
            Box(Modifier.fillMaxWidth().background(background)) {
                AndroidView(
                    modifier = Modifier.fillMaxWidth(),
                    factory = { context ->
                        KeyboardView(context).apply {
                            this.page = page
                            enterAction = EditorInfo.IME_ACTION_SEND
                            spaceLabel = "English"
                            importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                        }
                    },
                    update = { view ->
                        view.palette = palette
                        if (view.rowHeightPx != rowPx) {
                            view.rowHeightPx = rowPx
                            view.requestLayout()
                        }
                        view.invalidate()
                    },
                )
            }
        }
        // Keeps the preview from reacting like a keyboard; taps open the theme instead.
        Box(Modifier.matchParentSize().pointerInput(onClick) { detectTapGestures(onTap = { onClick?.invoke() }) })
    }
}
