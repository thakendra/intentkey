package ai.intentkey.core.theme

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Why a theme was refused; shown to the user in plain words. */
enum class ThemeProblem {
    TOO_LARGE,
    NOT_TEXT,
    MALFORMED,
    UNSUPPORTED_SCHEMA,
    NEEDS_NEWER_APP,
    BAD_ID,
    BAD_TEXT,
    BAD_COLOR,
    BAD_GRADIENT,
    BAD_SHAPE,
    LOW_CONTRAST,
    ID_MISMATCH,
}

sealed interface ThemeCheck {
    data class Valid(val spec: ThemeSpec) : ThemeCheck
    data class Invalid(val problem: ThemeProblem, val detail: String) : ThemeCheck
}

/**
 * Checks theme files before they are previewed or installed. Strict by design: unknown fields,
 * oversized files, non-UTF-8 bytes, out-of-range values and unreadable color pairs are refused.
 */
object ThemeValidator {
    const val SCHEMA = 1
    /** Newest theme format this build can draw. */
    const val RENDERER = 1
    const val MAX_BYTES = 32 * 1024

    private val json = Json { ignoreUnknownKeys = false; isLenient = false }
    private val idPattern = Regex("^[a-z0-9]+(-[a-z0-9]+)*$")
    private val colorPattern = Regex("^#([0-9A-Fa-f]{6}|[0-9A-Fa-f]{8})$")
    private val controlChars = Regex("[\\p{Cc}&&[^\\n]]")

    /** Minimum contrast for key labels (WCAG AA for text) and for hints and borders. */
    const val MIN_LABEL_CONTRAST = 4.5
    const val MIN_HINT_CONTRAST = 3.0

    /** Parses and checks a theme file's bytes. */
    fun check(bytes: ByteArray, expectedId: String? = null): ThemeCheck {
        if (bytes.size > MAX_BYTES) return ThemeCheck.Invalid(ThemeProblem.TOO_LARGE, "${bytes.size} bytes")
        val text = try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: CharacterCodingException) {
            return ThemeCheck.Invalid(ThemeProblem.NOT_TEXT, "not UTF-8")
        }
        val spec = try {
            json.decodeFromString(ThemeSpec.serializer(), text)
        } catch (error: SerializationException) {
            return ThemeCheck.Invalid(ThemeProblem.MALFORMED, error.message.orEmpty().take(200))
        } catch (error: IllegalArgumentException) {
            return ThemeCheck.Invalid(ThemeProblem.MALFORMED, error.message.orEmpty().take(200))
        }
        return check(spec, expectedId)
    }

    /** Checks an already-parsed spec (catalog previews arrive parsed). */
    fun check(spec: ThemeSpec, expectedId: String? = null): ThemeCheck {
        fun bad(problem: ThemeProblem, detail: String) = ThemeCheck.Invalid(problem, detail)
        if (spec.schema != SCHEMA) return bad(ThemeProblem.UNSUPPORTED_SCHEMA, "schema ${spec.schema}")
        if (spec.minRenderer > RENDERER) return bad(ThemeProblem.NEEDS_NEWER_APP, "renderer ${spec.minRenderer}")
        if (spec.id.length !in 3..40 || !idPattern.matches(spec.id)) return bad(ThemeProblem.BAD_ID, spec.id.take(60))
        if (expectedId != null && spec.id != expectedId) return bad(ThemeProblem.ID_MISMATCH, "${spec.id} ≠ $expectedId")
        if (spec.version !in 1..10_000) return bad(ThemeProblem.BAD_ID, "version ${spec.version}")
        if (!text(spec.name, 1, 40) || !text(spec.creator, 1, 60) || !text(spec.description, 0, 400, multiline = true)) {
            return bad(ThemeProblem.BAD_TEXT, "name, creator or description")
        }

        val c = spec.colors
        val all = c.background + listOf(c.key, c.keyPressed, c.specialKey, c.specialKeyPressed, c.label, c.hint, c.accent, c.onAccent, c.keyBorder)
        all.firstOrNull { !colorPattern.matches(it) }?.let { return bad(ThemeProblem.BAD_COLOR, it.take(20)) }
        if (c.background.size !in 1..3) return bad(ThemeProblem.BAD_GRADIENT, "${c.background.size} stops")
        if (c.background.any { alpha(parse(it)) != 0xFF }) return bad(ThemeProblem.BAD_GRADIENT, "background must be opaque")

        val s = spec.shape
        if (s.cornerRadius !in 0..20 || s.borderWidth !in 0..3 || s.shadow !in 0..2) return bad(ThemeProblem.BAD_SHAPE, "$s")

        // Readability against the real composited key colors, over every background stop.
        for (stop in c.background.map(::parse)) {
            val key = over(parse(c.key), stop)
            val special = over(parse(c.specialKey), stop)
            val label = parse(c.label)
            if (contrast(label, key) < MIN_LABEL_CONTRAST) return bad(ThemeProblem.LOW_CONTRAST, "label on key")
            if (contrast(label, special) < MIN_LABEL_CONTRAST) return bad(ThemeProblem.LOW_CONTRAST, "label on special key")
            if (contrast(parse(c.hint), key) < MIN_HINT_CONTRAST) return bad(ThemeProblem.LOW_CONTRAST, "hint on key")
        }
        val accent = over(parse(c.accent), parse(c.background.first()))
        if (contrast(parse(c.onAccent), accent) < MIN_LABEL_CONTRAST) return bad(ThemeProblem.LOW_CONTRAST, "text on accent")
        return ThemeCheck.Valid(spec)
    }

    private fun text(value: String, min: Int, max: Int, multiline: Boolean = false): Boolean {
        val trimmed = value.trim()
        if (trimmed.length !in min..max || trimmed.length != value.length && !multiline) return false
        if (controlChars.containsMatchIn(value)) return false
        return multiline || '\n' !in value
    }

    /** ARGB from #RRGGBB or #AARRGGBB. */
    fun parse(color: String): Int {
        val hex = color.removePrefix("#")
        val value = hex.toLong(16).toInt()
        return if (hex.length == 6) value or (0xFF shl 24) else value
    }

    private fun alpha(color: Int) = color ushr 24 and 0xFF

    /** [top] composited over an opaque [bottom]. */
    fun over(top: Int, bottom: Int): Int {
        val a = alpha(top) / 255.0
        fun ch(shift: Int) = ((top shr shift and 0xFF) * a + (bottom shr shift and 0xFF) * (1 - a)).toInt()
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** WCAG contrast ratio between two opaque colors. */
    fun contrast(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    private fun luminance(color: Int): Double {
        fun channel(shift: Int): Double {
            val v = (color shr shift and 0xFF) / 255.0
            return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }
}
