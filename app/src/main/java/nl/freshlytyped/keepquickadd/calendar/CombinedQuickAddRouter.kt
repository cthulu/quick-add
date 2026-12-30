package nl.freshlytyped.keepquickadd.calendar

import java.time.ZoneId
import java.time.ZonedDateTime

internal class CombinedQuickAddRouter(
    private val parserService: DateParserService,
    private val zoneId: ZoneId
) {

    sealed interface Submission {
        data class CalendarEvent(val draft: CalendarEventDraft) : Submission
        data class KeepItem(val listName: String, val text: String) : Submission
        object InvalidTimeRange : Submission
    }

    fun route(rawInput: String, currentDraft: CalendarEventDraft?): Submission {
        val draft = currentDraft?.takeIf { it.rawInput == rawInput } ?: parse(rawInput)
        return when {
            draft.parseState != ParseState.RESOLVED ->
                Submission.KeepItem(KEEP_LIST_NAME, rawInput)
            !draft.hasValidTimeRange() -> Submission.InvalidTimeRange
            else -> Submission.CalendarEvent(draft)
        }
    }

    private fun parse(rawInput: String): CalendarEventDraft {
        val result = parserService.parse(rawInput, ZonedDateTime.now(zoneId))
        return CalendarEventDraft(
            rawInput = rawInput,
            titleText = result.titleText ?: rawInput.takeIf { it.isNotEmpty() },
            parsedStart = result.start,
            parsedEnd = result.end,
            parseState = result.state,
            matchedRanges = result.matchedRanges,
            timezoneId = zoneId.id
        )
    }

    companion object {
        const val KEEP_LIST_NAME = "Shopping"
    }
}
