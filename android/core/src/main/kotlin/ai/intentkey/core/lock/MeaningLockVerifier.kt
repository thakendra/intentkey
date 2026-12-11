package ai.intentkey.core.lock

import kotlin.math.roundToInt

/** A protected value that a proposed revision appears to have changed. */
data class LockIssue(
    val kind: LockKind,
    val reason: Reason,
    /** The protected text from the original, when the issue concerns one value. */
    val originalText: String?,
    /** The output text that triggered the issue, for negation added by the revision. */
    val outputText: String? = null,
) {
    enum class Reason { MISSING, NEGATION_REMOVED, NEGATION_ADDED, UNVERIFIED }
}

enum class CheckStatus { KEPT, CHANGED, UNVERIFIED }

/**
 * How sure the check is. HIGH: found verbatim. MEDIUM: found in an equivalent form (digits with
 * other separators, a translated weekday, the model's declared rendering of an anchor). LOW: could
 * not be checked mechanically.
 */
enum class CheckConfidence { HIGH, MEDIUM, LOW }

/** The result for one protected value (or for negation as a whole when [span] is null). */
data class SpanCheck(
    val span: ProtectedSpan?,
    val kind: LockKind,
    val status: CheckStatus,
    val confidence: CheckConfidence,
    /** Where the value was found in the output. */
    val outputRange: IntRange? = null,
    /** The form found in the output when it differs from the original (e.g. a translation). */
    val renderedAs: String? = null,
)

data class LockReport(
    val protectedSpans: List<ProtectedSpan>,
    val issues: List<LockIssue>,
    /** Ranges in the output that correspond to protected values, for highlighting in the preview. */
    val outputMarks: List<IntRange>,
    val checks: List<SpanCheck> = emptyList(),
) {
    val passed: Boolean get() = issues.isEmpty()

    /** Insertion needs explicit confirmation when anything changed or a pinned anchor could not be verified. */
    val requiresConfirmation: Boolean get() = issues.isNotEmpty()

    /**
     * Anchor Integrity Score, 0–100, or null when nothing was protected. User-pinned anchors weigh
     * double; equivalent-form matches count slightly less than verbatim ones; unverifiable values
     * count half.
     */
    val integrityScore: Int?
        get() {
            if (checks.isEmpty()) return null
            var total = 0.0
            var kept = 0.0
            for (check in checks) {
                val weight = if (check.span?.userPinned == true) 2.0 else 1.0
                total += weight
                kept += weight * when (check.status) {
                    CheckStatus.CHANGED -> 0.0
                    CheckStatus.UNVERIFIED -> 0.5
                    CheckStatus.KEPT -> when (check.confidence) {
                        CheckConfidence.HIGH -> 1.0
                        CheckConfidence.MEDIUM -> 0.9
                        CheckConfidence.LOW -> 0.75
                    }
                }
            }
            return (100 * kept / total).roundToInt()
        }
}

/**
 * Checks a revision against the protected values found in the original.
 *
 * Names, links and emails must appear verbatim. Numbers, amounts and numeric dates must keep their
 * digits ("3.50" may become "3,50"). Weekday, month and relative-day words must keep their meaning
 * across the supported languages. Anchors and locked phrases must appear verbatim in a same-language
 * edit; in a translation they may appear as the rendering the model declared for them. Negation must
 * not flip. Passing is not proof of preserved meaning, so the preview always shows both texts.
 */
object MeaningLockVerifier {

    private val NUMBER_TOKEN = Regex("""\d+(?:[.,   ]\d{3})*(?:[.,]\d+)?""")

    fun verify(
        original: String,
        output: String,
        spans: List<ProtectedSpan>,
        sourceLanguage: String,
        outputLanguage: String,
        settings: LockSettings,
        /** For translations: the model's declared rendering of each anchor or locked phrase. */
        renderings: Map<String, String> = emptyMap(),
    ): LockReport {
        val issues = ArrayList<LockIssue>()
        val marks = ArrayList<IntRange>()
        val checks = ArrayList<SpanCheck>()
        val isTranslation = sourceLanguage != outputLanguage

        val outputNumbers = NUMBER_TOKEN.findAll(output).map { it.value.digitsOnly() to it.range }.toMutableList()
        val sourceDateWords = Lexicons.dateWords(sourceLanguage)
        val outputDateWords = Lexicons.dateWords(outputLanguage) + sourceDateWords
        val outputDateIds = dateWordOccurrences(output, outputDateWords)

        fun kept(span: ProtectedSpan, range: IntRange, confidence: CheckConfidence, renderedAs: String? = null) {
            marks += range
            checks += SpanCheck(span, span.kind, CheckStatus.KEPT, confidence, range, renderedAs)
        }

        fun changed(span: ProtectedSpan) {
            issues += LockIssue(span.kind, LockIssue.Reason.MISSING, span.text)
            checks += SpanCheck(span, span.kind, CheckStatus.CHANGED, CheckConfidence.HIGH)
        }

        for (span in spans) {
            when (span.kind) {
                LockKind.NEGATION -> Unit // Checked once for the whole text below.
                LockKind.LINK, LockKind.EMAIL, LockKind.MENTION, LockKind.NAME -> {
                    val index = output.indexOf(span.text)
                    if (index < 0) changed(span) else kept(span, index until index + span.text.length, CheckConfidence.HIGH)
                }
                LockKind.PHRASE, LockKind.ANCHOR -> {
                    val index = output.indexOf(span.text)
                    val rendering = renderings[span.text]?.takeIf { it.isNotBlank() }
                    val renderedIndex = rendering?.let { output.indexOf(it, ignoreCase = true) } ?: -1
                    when {
                        index >= 0 -> kept(span, index until index + span.text.length, CheckConfidence.HIGH)
                        !isTranslation -> changed(span)
                        renderedIndex >= 0 -> kept(span, renderedIndex until renderedIndex + rendering!!.length, CheckConfidence.MEDIUM, rendering)
                        rendering != null -> changed(span)
                        else -> {
                            checks += SpanCheck(span, span.kind, CheckStatus.UNVERIFIED, CheckConfidence.LOW)
                            if (span.userPinned) issues += LockIssue(span.kind, LockIssue.Reason.UNVERIFIED, span.text)
                        }
                    }
                }
                LockKind.AMOUNT, LockKind.NUMBER, LockKind.DATE_TIME -> {
                    val digits = span.text.digitsOnly()
                    if (digits.isNotEmpty()) {
                        val match = outputNumbers.indexOfFirst { it.first == digits }
                        if (match < 0) {
                            changed(span)
                        } else {
                            val (_, range) = outputNumbers.removeAt(match) // Each occurrence satisfies one value.
                            val verbatim = output.contains(span.text)
                            kept(span, range, if (verbatim || span.text.digitsOnly() == span.text) CheckConfidence.HIGH else CheckConfidence.MEDIUM)
                        }
                    } else {
                        val id = sourceDateWords[span.text.lowercase()]
                        val hit = id?.let { wanted -> outputDateIds.firstOrNull { it.first == wanted } }
                        when {
                            id == null -> checks += SpanCheck(span, span.kind, CheckStatus.UNVERIFIED, CheckConfidence.LOW)
                            hit == null -> changed(span)
                            else -> {
                                val found = output.substring(hit.second.first, hit.second.last + 1)
                                kept(
                                    span, hit.second,
                                    if (found.equals(span.text, ignoreCase = true)) CheckConfidence.HIGH else CheckConfidence.MEDIUM,
                                    found.takeIf { !it.equals(span.text, ignoreCase = true) },
                                )
                            }
                        }
                    }
                }
            }
        }

        if (settings.negation) {
            val originalNegations = ProtectedSpanExtractor.findNegations(original, sourceLanguage)
            val outputNegations = ProtectedSpanExtractor.findNegations(output, outputLanguage)
            val canCheck = Lexicons.negationWords(sourceLanguage).isNotEmpty() &&
                Lexicons.negationWords(outputLanguage).isNotEmpty()
            if (canCheck) {
                val removed = originalNegations.isNotEmpty() && outputNegations.isEmpty()
                val added = originalNegations.isEmpty() && outputNegations.isNotEmpty()
                when {
                    removed -> {
                        val (s, e) = originalNegations.first()
                        issues += LockIssue(LockKind.NEGATION, LockIssue.Reason.NEGATION_REMOVED, original.substring(s, e))
                        checks += SpanCheck(null, LockKind.NEGATION, CheckStatus.CHANGED, CheckConfidence.MEDIUM)
                    }
                    added -> {
                        val (s, e) = outputNegations.first()
                        issues += LockIssue(LockKind.NEGATION, LockIssue.Reason.NEGATION_ADDED, null, output.substring(s, e))
                        checks += SpanCheck(null, LockKind.NEGATION, CheckStatus.CHANGED, CheckConfidence.MEDIUM)
                    }
                    originalNegations.isNotEmpty() -> checks += SpanCheck(
                        null, LockKind.NEGATION, CheckStatus.KEPT,
                        if (isTranslation) CheckConfidence.MEDIUM else CheckConfidence.HIGH,
                    )
                }
                outputNegations.forEach { (s, e) -> marks += s until e }
            }
        }

        return LockReport(spans, issues, mergeRanges(marks), checks)
    }

    private fun dateWordOccurrences(text: String, words: Map<String, String>): List<Pair<String, IntRange>> {
        val lower = text.lowercase()
        val result = ArrayList<Pair<String, IntRange>>()
        for ((word, id) in words) {
            var index = lower.indexOf(word)
            while (index >= 0) {
                val end = index + word.length
                if (ProtectedSpanExtractor.isWordBoundary(lower, index, end)) result += id to (index until end)
                index = lower.indexOf(word, end)
            }
        }
        return result.sortedBy { it.second.first }
    }

    private fun mergeRanges(ranges: List<IntRange>): List<IntRange> {
        if (ranges.isEmpty()) return emptyList()
        val sorted = ranges.filter { !it.isEmpty() }.sortedBy { it.first }
        val merged = ArrayList<IntRange>()
        for (range in sorted) {
            val last = merged.lastOrNull()
            if (last != null && range.first <= last.last + 1) {
                merged[merged.size - 1] = last.first..maxOf(last.last, range.last)
            } else {
                merged += range
            }
        }
        return merged
    }

    private fun String.digitsOnly(): String = filter { it.isDigit() }
}
