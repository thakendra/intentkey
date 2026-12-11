package ai.intentkey.ime

import android.graphics.Color

/**
 * Keyboard colors shared by the key view and the Compose panels. Text and icon colors meet
 * WCAG AA contrast against their key surfaces in both themes; the high-contrast variant raises
 * key borders and labels further.
 */
data class KeyboardPalette(
    val background: Int,
    val key: Int,
    val keyPressed: Int,
    val functionKey: Int,
    val functionKeyPressed: Int,
    val label: Int,
    val hint: Int,
    val accent: Int,
    val onAccent: Int,
    val keyBorder: Int,
    val popup: Int,
    val popupSelected: Int,
    val surface: Int,
    val onSurface: Int,
    val onSurfaceMuted: Int,
    val inserted: Int,
    val removed: Int,
    val warning: Int,
    val isDark: Boolean,
    /** 2–3 colors of a top-to-bottom gradient behind the keys; empty for a solid [background]. */
    val backgroundGradient: List<Int> = emptyList(),
    val cornerRadiusDp: Float = 7f,
    val borderWidthDp: Float = 1f,
    /** 0 none, 1 soft, 2 raised. */
    val keyShadow: Int = 0,
    /** 400 regular, 500 medium, 700 bold. */
    val labelWeight: Int = 400,
) {
    companion object {
        /**
         * The palette for an installed theme. [ThemeSpec]s are validated before installation, so
         * colors parse and labels meet contrast minimums against their keys.
         */
        fun fromTheme(spec: ai.intentkey.core.theme.ThemeSpec): KeyboardPalette {
            val c = spec.colors
            fun color(value: String) = ai.intentkey.core.theme.ThemeValidator.parse(value)
            val stops = c.background.map(::color)
            val top = stops.first()
            fun opaque(value: String) = ai.intentkey.core.theme.ThemeValidator.over(color(value), top)
            val base = if (spec.dark) dark(false) else light(false)
            return base.copy(
                background = top,
                key = color(c.key),
                keyPressed = color(c.keyPressed),
                functionKey = color(c.specialKey),
                functionKeyPressed = color(c.specialKeyPressed),
                label = color(c.label),
                hint = color(c.hint),
                accent = color(c.accent),
                onAccent = color(c.onAccent),
                keyBorder = if (spec.shape.borderWidth > 0) color(c.keyBorder) else Color.TRANSPARENT,
                // Popups and panels need solid colors even when keys are see-through.
                popup = opaque(c.key),
                popupSelected = color(c.accent),
                surface = opaque(c.specialKey),
                onSurface = color(c.label),
                onSurfaceMuted = color(c.hint),
                backgroundGradient = if (stops.size > 1) stops else emptyList(),
                cornerRadiusDp = spec.shape.cornerRadius.toFloat(),
                borderWidthDp = spec.shape.borderWidth.toFloat(),
                keyShadow = spec.shape.shadow,
                labelWeight = when (spec.typography.weight) {
                    ai.intentkey.core.theme.LabelWeight.REGULAR -> 400
                    ai.intentkey.core.theme.LabelWeight.MEDIUM -> 500
                    ai.intentkey.core.theme.LabelWeight.BOLD -> 700
                },
            )
        }

        fun light(highContrast: Boolean) = KeyboardPalette(
            background = Color.parseColor("#E8EAEF"),
            key = Color.WHITE,
            keyPressed = Color.parseColor("#D5D8E0"),
            functionKey = Color.parseColor("#C9CDD6"),
            functionKeyPressed = Color.parseColor("#B3B8C3"),
            label = Color.parseColor("#14161B"),
            hint = Color.parseColor(if (highContrast) "#30343C" else "#5B6070"),
            accent = Color.parseColor("#8B6B00"),
            onAccent = Color.WHITE,
            keyBorder = if (highContrast) Color.parseColor("#14161B") else Color.parseColor("#B9BDC7"),
            popup = Color.WHITE,
            popupSelected = Color.parseColor("#8B6B00"),
            surface = Color.parseColor("#F4F5F8"),
            onSurface = Color.parseColor("#14161B"),
            onSurfaceMuted = Color.parseColor("#4A4F5C"),
            inserted = Color.parseColor("#0B6B3A"),
            removed = Color.parseColor("#A11D2B"),
            warning = Color.parseColor("#8A4B00"),
            isDark = false,
        )

        fun dark(highContrast: Boolean) = KeyboardPalette(
            background = Color.parseColor("#0A0A0A"),
            key = Color.parseColor("#2C2C2E"),
            keyPressed = Color.parseColor("#4A4A4D"),
            functionKey = Color.parseColor("#1C1C1E"),
            functionKeyPressed = Color.parseColor("#3A3A3D"),
            label = Color.parseColor("#F1F2F5"),
            hint = Color.parseColor(if (highContrast) "#E2E4EA" else "#AEB2BC"),
            accent = Color.parseColor("#D4AF37"),
            onAccent = Color.parseColor("#0A0A0A"),
            keyBorder = if (highContrast) Color.parseColor("#F1F2F5") else Color.TRANSPARENT,
            popup = Color.parseColor("#4A4D55"),
            popupSelected = Color.parseColor("#D4AF37"),
            surface = Color.parseColor("#161616"),
            onSurface = Color.parseColor("#F1F2F5"),
            onSurfaceMuted = Color.parseColor("#C3C6CF"),
            inserted = Color.parseColor("#7EE2A8"),
            removed = Color.parseColor("#FF9AA5"),
            warning = Color.parseColor("#FFC27A"),
            isDark = true,
        )
    }
}
