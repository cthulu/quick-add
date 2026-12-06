package nl.freshlytyped.keepquickadd.calendar

import org.natty.DateGroup
import org.natty.Parser
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Date
import java.util.TimeZone

/**
 * Natural language date/time parser using Natty library.
 * Parses user input into structured datetime objects with associated
 * metadata like matched text ranges and confidence scores.
 */
class NattyDateParserService(
    private val normalizer: InputNormalizer = InputNormalizer(),
    private val zoneId: ZoneId = ZoneId.systemDefault()
) : DateParserService {

    private val nattySingleton = Parser(TimeZone.getTimeZone(zoneId))

    // Cancellation does not interrupt a running parse, so overlapping pipelines can invoke
    // parse concurrently against the shared Parser singleton. Natty carries no locks and
    // makes no thread-safety promise, so calls are serialized.
    private val parseLock = Any()

    // "last" or "previous" only count when attached to a date noun, so titles like
    // "last call of the quarter" do not mark the whole input as a past reference.
    private val deliberatelyPastPattern = Regex(
        """\b(?:yesterday|(?:last|previous)\s+(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday|week|month|year|january|february|march|april|may|june|july|august|september|october|november|december|jan|feb|mar|apr|jun|jul|aug|sep|oct|nov|dec)|\d+\s+(?:day|week|month|year)s?\s+ago)\b""",
        RegexOption.IGNORE_CASE
    )

    override fun parse(input: String, now: ZonedDateTime): ParseResult =
        synchronized(parseLock) { parseInternal(input, now) }

    private fun parseInternal(input: String, now: ZonedDateTime): ParseResult {
        if (input.isBlank()) {
            return ParseResult(state = ParseState.NONE)
        }

        return try {
            val normalizedInput = normalizer.normalize(input)
            val referenceNow = now.withZoneSameInstant(zoneId)
            val dateGroups = nattySingleton.parse(normalizedInput.text, Date.from(referenceNow.toInstant()))

            if (dateGroups.isEmpty()) {
                return ParseResult(state = ParseState.NONE)
            }

            // Collect matched text from all date groups for better highlighting
            val allMatchedTexts = dateGroups.map { it.text.trim() }
            val combinedMatchedText = allMatchedTexts.joinToString(" ")
            val canRollForward = !isDeliberatelyPastReference(normalizedInput.text)

            val matchedRanges = findAllMatchedRanges(input, allMatchedTexts, normalizedInput)

            // Extract start and end dates from the DateGroups
            // If multiple groups exist, use first for date, second for time
            val dates = mutableListOf<Date>()
            for (group in dateGroups) {
                dates.addAll(group.dates)
            }

            val (startTime, endTime, state) = when {
                dates.size >= 2 -> {
                    val start = rollIntoFuture(
                        preferAfternoonForAmbiguousHour(dateToZonedDateTime(dates[0]), normalizedInput.text),
                        referenceNow,
                        canRollForward
                    )
                    val end = rollIntoFuture(
                        preferAfternoonForAmbiguousHour(dateToZonedDateTime(dates[1]), normalizedInput.text),
                        referenceNow,
                        canRollForward
                    )
                    Triple(start, keepEndAfterStart(end, start), ParseState.RESOLVED)
                }
                dates.size == 1 -> {
                    val start = rollIntoFuture(
                        preferAfternoonForAmbiguousHour(dateToZonedDateTime(dates[0]), normalizedInput.text),
                        referenceNow,
                        canRollForward
                    )
                    Triple(start, start.plusHours(1), ParseState.RESOLVED)
                }
                else -> Triple(null, null, ParseState.PARTIAL)
            }

            // Extract title by removing all matched date segments from input
            val titleText = extractTitle(input, matchedRanges)

            ParseResult(
                start = startTime,
                end = endTime,
                titleText = titleText,
                matchedRanges = matchedRanges,
                state = state,
                diagnostics = "Natty matched: '$combinedMatchedText' in input (${dateGroups.size} groups)"
            )
        } catch (e: Exception) {
            ParseResult(
                state = ParseState.ERROR,
                diagnostics = "Parse error: ${e.message}"
            )
        }
    }

    /**
     * Convert a Java Date to ZonedDateTime using the configured timezone.
     */
    private fun dateToZonedDateTime(date: Date): ZonedDateTime {
        return Instant.ofEpochMilli(date.time)
            .atZone(zoneId)
    }

    /**
     * Roll a resolved datetime into the future. Events must never be created in the past:
     * a past time-of-day (bare "3pm", "tonight", "today") moves to the next day, while a
     * past day-of-year (year-less dates like "jan 1" resolve to the current year) moves to
     * the next calendar year, even if that is a year away.
     *
     * References the user deliberately pointed at the past are returned unchanged.
     */
    private fun rollIntoFuture(
        parsed: ZonedDateTime,
        now: ZonedDateTime,
        allowRoll: Boolean
    ): ZonedDateTime {
        if (!allowRoll || !parsed.isBefore(now)) return parsed
        return when {
            parsed.toLocalDate() == now.toLocalDate() -> parsed.plusDays(1)
            parsed.year == now.year -> {
                var rolled = parsed
                while (rolled.isBefore(now)) rolled = rolled.plusYears(1)
                rolled
            }
            // A different calendar year was chosen by the user (e.g. "jan 1 2025"): keep it.
            else -> parsed
        }
    }

    /**
     * Keep a range coherent after the endpoints are rolled independently: if the end lands
     * at or before the start (e.g. "10am to 3pm" whose start rolled to the next day),
     * advance the end day by day until it is after the start. Ranges whose end is already
     * after the start (like overnight "11pm to 1am") are left untouched.
     */
    private fun keepEndAfterStart(end: ZonedDateTime, start: ZonedDateTime): ZonedDateTime {
        var kept = end
        while (!kept.isAfter(start)) kept = kept.plusDays(1)
        return kept
    }

    /**
     * References that deliberately point at the past ("yesterday", "last Friday",
     * "3 weeks ago") keep their parsed time, so users can still log past events.
     */
    private fun isDeliberatelyPastReference(text: String): Boolean {
        return deliberatelyPastPattern.containsMatchIn(text)
    }

    private fun containsAmbiguousHour(text: String): Boolean {
        return Regex(
            "\\b(?:at|from|to|until)\\s+(?:[1-9]|1[0-2])(?!\\d)(?:[:.]\\d{2})?(?!\\s*(?:am|pm|a|p)\\b)",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(text)
    }

    private fun preferAfternoonForAmbiguousHour(
        parsed: ZonedDateTime,
        text: String
    ): ZonedDateTime {
        if (!containsAmbiguousHour(text)) return parsed

        val preferredHour = when (parsed.hour) {
            0 -> 12
            in 1..11 -> parsed.hour + 12
            else -> parsed.hour
        }
        return parsed.withHour(preferredHour)
    }

    /**
     * Find all matched ranges for multiple matched texts and combine them.
     */
    private fun findAllMatchedRanges(
        original: String,
        matchedTexts: List<String>,
        normalizedInput: InputNormalizer.NormalizedInput
    ): List<IntRange> {
        val allRanges = mutableListOf<IntRange>()
        for (matchedText in matchedTexts) {
            allRanges.addAll(mapNormalizedRangesToOriginal(original, matchedText, normalizedInput))
        }
        return allRanges.sortedBy { it.first }
    }

    /**
     * Map matched ranges from normalized text back to original input positions
     * using the replacement tracking from InputNormalizer.
     * Also expands ranges to include adjacent time-related words.
     */
    private fun mapNormalizedRangesToOriginal(
        original: String,
        matchedText: String,
        normalizedInput: InputNormalizer.NormalizedInput
    ): List<IntRange> {
        if (matchedText.isEmpty()) {
            return emptyList()
        }

        // Find the matched text position in the normalized string
        val normIndex = normalizedInput.text.indexOf(matchedText, ignoreCase = true)
        if (normIndex < 0) {
            return emptyList()
        }

        var normStart = normIndex
        var normEnd = (normIndex + matchedText.length).coerceAtMost(normalizedInput.text.length)

        // Expand the range to include adjacent time-related words
        val timeRelatedWords = setOf("evening", "morning", "afternoon", "night", "tonight", "dawn", "dusk")
        val normalizedLower = normalizedInput.text.lowercase()

        // Expand backward
        var checkPos = normStart - 1
        while (checkPos >= 0) {
            val wordStart = normalizedLower.lastIndexOf(' ', checkPos) + 1
            val wordEnd = checkPos + 1
            val word = normalizedLower.substring(wordStart, wordEnd)
            if (timeRelatedWords.contains(word.trim())) {
                normStart = wordStart
                checkPos = wordStart - 2
            } else {
                break
            }
        }

        // Expand forward
        checkPos = normEnd
        while (checkPos < normalizedLower.length) {
            val spacePos = normalizedLower.indexOf(' ', checkPos)
            val wordEnd = if (spacePos < 0) normalizedLower.length else spacePos
            val word = normalizedLower.substring(checkPos, wordEnd)
            if (timeRelatedWords.contains(word.trim())) {
                normEnd = wordEnd
                checkPos = wordEnd + 1
            } else {
                break
            }
        }

        // Use the normalizer's mapping to convert back to original
        return normalizedInput.mapToOriginal(normStart, normEnd)
    }

    /**
     * Extract title by removing the matched date/time portions from input.
     * Uses matched ranges (mapped to original positions) to reliably strip
     * date tokens even when normalization altered the text.
     * Returns null if input is entirely date/time (no title text).
     */
    private fun extractTitle(input: String, matchedRanges: List<IntRange>): String? {
        if (matchedRanges.isEmpty()) {
            return input.trim().replace("\\s+".toRegex(), " ")
                .takeIf { it.isNotEmpty() }
        }

        val sortedRanges = matchedRanges.sortedBy { it.first }
        val result = StringBuilder()
        var lastEnd = 0
        for (range in sortedRanges) {
            val start = range.first.coerceAtLeast(0)
            val end = (range.last + 1).coerceAtMost(input.length)
            if (start > lastEnd) {
                result.append(input.substring(lastEnd, start))
            }
            lastEnd = maxOf(lastEnd, end)
        }
        if (lastEnd < input.length) {
            result.append(input.substring(lastEnd))
        }

        val title = result.toString().trim().replace("\\s+".toRegex(), " ")
        return title.takeIf { it.isNotEmpty() }
    }
}
