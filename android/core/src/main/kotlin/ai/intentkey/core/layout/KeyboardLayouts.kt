package ai.intentkey.core.layout

import ai.intentkey.core.policy.KeyboardMode

sealed interface KeyCode {
    data class Text(val value: String) : KeyCode
    data object Shift : KeyCode
    data object Delete : KeyCode
    data object Enter : KeyCode
    data object Space : KeyCode
    data object Symbols : KeyCode
    data object MoreSymbols : KeyCode
    data object Letters : KeyCode
    data object Language : KeyCode
    data object Emoji : KeyCode
}

enum class KeyKind { CHARACTER, FUNCTION, SPACE, ENTER }

data class KeyDef(
    val code: KeyCode,
    val label: String,
    val width: Float = 1f,
    /** Long-press alternates, first one is the default selection. */
    val alternates: List<String> = emptyList(),
    /** Small corner hint for the first alternate (e.g. a digit on the top letter row). */
    val hint: String? = null,
) {
    val kind: KeyKind = when (code) {
        is KeyCode.Text -> KeyKind.CHARACTER
        KeyCode.Space -> KeyKind.SPACE
        KeyCode.Enter -> KeyKind.ENTER
        else -> KeyKind.FUNCTION
    }
}

enum class PageKind { LETTERS, SYMBOLS, MORE_SYMBOLS, NUMERIC }

data class KeyboardPage(
    val kind: PageKind,
    val rows: List<List<KeyDef>>,
    val hasShift: Boolean,
    /** Letter rows used to build the proximity model for autocorrect. Empty on non-letter pages. */
    val letterRows: List<String> = emptyList(),
) {
    /** Width of the widest row in key units; narrower rows are centered. */
    val units: Float = rows.maxOf { row -> row.sumOf { it.width.toDouble() }.toFloat() }
}

data class LayoutOptions(
    val language: String,
    val mode: KeyboardMode = KeyboardMode.TEXT,
    val numberRow: Boolean = false,
    val showLanguageKey: Boolean = false,
    val showEmojiKey: Boolean = true,
)

/**
 * Key layouts for the launch languages. Layouts follow each language's common mobile convention
 * (QWERTY, AZERTY, QWERTZ, Arabic) and must be reviewed by native speakers before release.
 */
object KeyboardLayouts {

    private val digits = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")

    private val accents: Map<String, Map<Char, List<String>>> = mapOf(
        "en" to mapOf(
            'a' to listOf("à", "á", "â", "ä", "æ", "ã", "å", "ā"),
            'c' to listOf("ç"),
            'e' to listOf("è", "é", "ê", "ë", "ē"),
            'i' to listOf("ì", "í", "î", "ï"),
            'n' to listOf("ñ"),
            'o' to listOf("ò", "ó", "ô", "ö", "õ", "ø", "œ"),
            's' to listOf("ß"),
            'u' to listOf("ù", "ú", "û", "ü"),
            'y' to listOf("ÿ"),
        ),
        "es" to mapOf(
            'a' to listOf("á", "à", "â", "ä"),
            'c' to listOf("ç"),
            'e' to listOf("é", "è", "ê", "ë"),
            'i' to listOf("í", "ì", "ï"),
            'n' to listOf("ñ"),
            'o' to listOf("ó", "ò", "ö"),
            'u' to listOf("ú", "ü", "ù"),
        ),
        "fr" to mapOf(
            'a' to listOf("à", "â", "æ", "á", "ä"),
            'c' to listOf("ç"),
            'e' to listOf("é", "è", "ê", "ë"),
            'i' to listOf("î", "ï"),
            'o' to listOf("ô", "œ", "ö"),
            'u' to listOf("ù", "û", "ü"),
            'y' to listOf("ÿ"),
        ),
        "de" to mapOf(
            'a' to listOf("ä", "à", "á", "â"),
            'e' to listOf("é", "è", "ê"),
            'o' to listOf("ö", "ó", "ò", "ô"),
            's' to listOf("ß"),
            'u' to listOf("ü", "ú", "ù", "û"),
        ),
    )

    private val arabicAlternates: Map<String, List<String>> = mapOf(
        "ا" to listOf("أ", "إ", "آ", "ٱ"),
        "ي" to listOf("ئ", "ى"),
        "و" to listOf("ؤ"),
        "ه" to listOf("ة"),
        "ل" to listOf("لا", "لأ", "لإ", "لآ"),
        "ء" to listOf("ئ", "أ", "ؤ", "إ"),
    )

    fun letterRows(language: String): List<String> = when (language) {
        "es" -> listOf("qwertyuiop", "asdfghjklñ", "zxcvbnm")
        "fr" -> listOf("azertyuiop", "qsdfghjklm", "wxcvbn'")
        "de" -> listOf("qwertzuiopü", "asdfghjklöä", "yxcvbnm")
        "ar" -> listOf("ضصثقفغعهخحج", "شسيبلاتنمكط", "ذءؤرىةوزظد")
        else -> listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
    }

    fun letters(options: LayoutOptions): KeyboardPage {
        val language = options.language
        val rows = letterRows(language)
        val isArabic = language == "ar"
        val accentMap = accents[language].orEmpty()

        fun letterKey(ch: String, rowIndex: Int, column: Int): KeyDef {
            val digitHint = if (rowIndex == 0 && !options.numberRow) digits.getOrNull(column) else null
            val alternates = buildList {
                if (digitHint != null) add(digitHint)
                if (isArabic) addAll(arabicAlternates[ch].orEmpty())
                else ch.singleOrNull()?.let { addAll(accentMap[it].orEmpty()) }
            }
            return KeyDef(KeyCode.Text(ch), ch, alternates = alternates, hint = digitHint)
        }

        val keyRows = ArrayList<List<KeyDef>>()
        if (options.numberRow) keyRows += digits.map { KeyDef(KeyCode.Text(it), it) }
        rows.forEachIndexed { rowIndex, row ->
            val keys = graphemesOf(row).mapIndexed { column, ch -> letterKey(ch, rowIndex, column) }
            keyRows += if (rowIndex == rows.lastIndex) {
                val sideWidth = if (isArabic) 1f else ((maxRowUnits(rows) - keys.size) / 2f).coerceAtLeast(1f)
                if (isArabic) {
                    keys + KeyDef(KeyCode.Delete, "Delete", width = sideWidth)
                } else {
                    listOf(KeyDef(KeyCode.Shift, "Shift", width = sideWidth)) + keys +
                        KeyDef(KeyCode.Delete, "Delete", width = sideWidth)
                }
            } else {
                keys
            }
        }
        keyRows += bottomRow(options, PageKind.LETTERS, maxRowUnits(rows).toFloat())
        return KeyboardPage(PageKind.LETTERS, keyRows, hasShift = !isArabic, letterRows = rows)
    }

    fun symbols(options: LayoutOptions, more: Boolean): KeyboardPage {
        val arabic = options.language == "ar"
        val currency = when (options.language) {
            "es", "fr", "de" -> "€"
            "ne" -> "रु"
            "hi" -> "₹"
            "bn" -> "৳"
            "ur" -> "₨"
            else -> "$"
        }
        val rows = if (!more) {
            listOf(
                digits.map { KeyDef(KeyCode.Text(it), it, alternates = digitAlternates(it)) },
                listOf("@", "#", currency, "_", "&", "-", "+", "(", ")", "/").map {
                    KeyDef(KeyCode.Text(it), it, alternates = symbolAlternates(it))
                },
                listOf(KeyDef(KeyCode.MoreSymbols, "=\\<", width = 1.5f)) +
                    listOf("*", "\"", "'", ":", if (arabic) "؛" else ";", "!", if (arabic) "؟" else "?").map {
                        KeyDef(KeyCode.Text(it), it, alternates = symbolAlternates(it))
                    } +
                    KeyDef(KeyCode.Delete, "Delete", width = 1.5f),
            )
        } else {
            listOf(
                listOf("~", "`", "|", "•", "√", "π", "÷", "×", "¶", "∆").map { KeyDef(KeyCode.Text(it), it) },
                listOf("£", "¢", "€", "¥", "^", "°", "=", "{", "}", "\\").map { KeyDef(KeyCode.Text(it), it) },
                listOf(KeyDef(KeyCode.Symbols, "?123", width = 1.5f)) +
                    listOf("%", "©", "®", "™", "✓", "[", "]").map { KeyDef(KeyCode.Text(it), it) } +
                    KeyDef(KeyCode.Delete, "Delete", width = 1.5f),
            )
        }
        val kind = if (more) PageKind.MORE_SYMBOLS else PageKind.SYMBOLS
        return KeyboardPage(kind, rows + listOf(bottomRow(options, kind, 10f)), hasShift = false)
    }

    fun numeric(mode: KeyboardMode): KeyboardPage {
        fun t(value: String, alternates: List<String> = emptyList()) = KeyDef(KeyCode.Text(value), value, alternates = alternates)
        val rows = when (mode) {
            KeyboardMode.PHONE -> listOf(
                listOf(t("1"), t("2"), t("3"), t("+")),
                listOf(t("4"), t("5"), t("6"), KeyDef(KeyCode.Space, "Space")),
                listOf(t("7"), t("8"), t("9"), KeyDef(KeyCode.Delete, "Delete")),
                listOf(t("*", listOf("(", ")", "/", "N", ",", ";")), t("0", listOf("+")), t("#"), KeyDef(KeyCode.Enter, "Enter")),
            )
            KeyboardMode.DATETIME -> listOf(
                listOf(t("1"), t("2"), t("3"), t("/")),
                listOf(t("4"), t("5"), t("6"), t(":")),
                listOf(t("7"), t("8"), t("9"), KeyDef(KeyCode.Delete, "Delete")),
                listOf(t("-"), t("0"), KeyDef(KeyCode.Space, "Space"), KeyDef(KeyCode.Enter, "Enter")),
            )
            else -> listOf(
                listOf(t("1"), t("2"), t("3"), t("-")),
                listOf(t("4"), t("5"), t("6"), KeyDef(KeyCode.Space, "Space")),
                listOf(t("7"), t("8"), t("9"), KeyDef(KeyCode.Delete, "Delete")),
                listOf(t(","), t("0"), t("."), KeyDef(KeyCode.Enter, "Enter")),
            )
        }
        return KeyboardPage(PageKind.NUMERIC, rows, hasShift = false)
    }

    private fun bottomRow(options: LayoutOptions, page: PageKind, units: Float): List<KeyDef> {
        val arabic = options.language == "ar"
        val switchKey = if (page == PageKind.LETTERS) {
            KeyDef(KeyCode.Symbols, if (arabic) "?١٢٣" else "?123", width = 1.5f)
        } else {
            KeyDef(KeyCode.Letters, if (arabic) "أ ب ت" else "ABC", width = 1.5f)
        }
        val comma = when (options.mode) {
            KeyboardMode.EMAIL -> KeyDef(KeyCode.Text("@"), "@")
            KeyboardMode.URL -> KeyDef(KeyCode.Text("/"), "/")
            else -> {
                val value = if (arabic) "،" else ","
                KeyDef(KeyCode.Text(value), value, alternates = listOf(",", ";", ":"))
            }
        }
        val period = when (options.mode) {
            KeyboardMode.EMAIL, KeyboardMode.URL ->
                KeyDef(KeyCode.Text("."), ".", alternates = listOf(".com", ".org", ".net", "-", "_"))
            else -> KeyDef(KeyCode.Text("."), ".", alternates = listOf("?", "!", "'", "\"", "-", ":", "…"))
        }
        val middle = buildList {
            add(comma)
            if (options.showEmojiKey && options.mode == KeyboardMode.TEXT) add(KeyDef(KeyCode.Emoji, "Emoji"))
            if (options.showLanguageKey) add(KeyDef(KeyCode.Language, "Language"))
        }
        val fixed = switchKey.width + middle.sumOf { it.width.toDouble() }.toFloat() + period.width + 1.5f
        val space = KeyDef(KeyCode.Space, "Space", width = (units - fixed).coerceAtLeast(2f))
        return listOf(switchKey) + middle + space + period + KeyDef(KeyCode.Enter, "Enter", width = 1.5f)
    }

    private fun maxRowUnits(rows: List<String>): Int = rows.maxOf { graphemesOf(it).size }

    /** Splits a row string into key labels; Arabic letters are single code points here. */
    private fun graphemesOf(row: String): List<String> = row.map { it.toString() }

    private fun digitAlternates(digit: String): List<String> = when (digit) {
        "1" -> listOf("¹", "½", "⅓", "¼")
        "2" -> listOf("²", "⅔")
        "3" -> listOf("³", "¾")
        "0" -> listOf("°", "ⁿ")
        else -> emptyList()
    }

    private fun symbolAlternates(symbol: String): List<String> = when (symbol) {
        "$", "€" -> listOf("$", "€", "£", "¥", "¢", "₹").filter { it != symbol }
        "-" -> listOf("–", "—", "·")
        "(" -> listOf("<", "{", "[")
        ")" -> listOf(">", "}", "]")
        "\"" -> listOf("“", "”", "„", "«", "»")
        "'" -> listOf("‘", "’", "‚", "‹", "›")
        "!" -> listOf("¡")
        "?" -> listOf("¿")
        "&" -> listOf("§")
        "#" -> listOf("№")
        "+" -> listOf("±")
        else -> emptyList()
    }
}
