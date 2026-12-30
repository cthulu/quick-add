package nl.freshlytyped.keepquickadd.calendar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class CombinedQuickAddRouterTest {

    private val zoneId = ZoneId.of("UTC")
    private val now = ZonedDateTime.of(2026, 12, 30, 10, 0, 0, 0, zoneId)

    @Test
    fun `unresolved input is submitted to Shopping without waiting for a draft`() {
        val parser = RecordingParser { ParseResult(state = ParseState.NONE) }
        val router = CombinedQuickAddRouter(parser, zoneId)

        val submission = router.route("  buy milk  ", null)

        assertEquals(
            CombinedQuickAddRouter.Submission.KeepItem("Shopping", "  buy milk  "),
            submission
        )
        assertEquals(listOf("  buy milk  "), parser.inputs)
    }

    @Test
    fun `resolved input opens a calendar draft without waiting for a draft`() {
        val start = now.plusDays(1).withHour(15)
        val parser = RecordingParser {
            ParseResult(
                start = start,
                end = start.plusHours(1),
                titleText = "Lunch",
                state = ParseState.RESOLVED
            )
        }
        val router = CombinedQuickAddRouter(parser, zoneId)

        val submission = router.route("Lunch tomorrow", null)

        assertTrue(submission is CombinedQuickAddRouter.Submission.CalendarEvent)
        val draft = (submission as CombinedQuickAddRouter.Submission.CalendarEvent).draft
        assertEquals("Lunch tomorrow", draft.rawInput)
        assertEquals("Lunch", draft.titleText)
        assertEquals(start, draft.parsedStart)
        assertEquals(listOf("Lunch tomorrow"), parser.inputs)
    }

    @Test
    fun `matching current draft is reused`() {
        val start = now.plusDays(1)
        val draft = CalendarEventDraft(
            rawInput = "Lunch tomorrow",
            titleText = "Lunch",
            parsedStart = start,
            parsedEnd = start.plusHours(1),
            parseState = ParseState.RESOLVED
        )
        val parser = RecordingParser { error("The parser should not be called") }
        val router = CombinedQuickAddRouter(parser, zoneId)

        val submission = router.route(draft.rawInput, draft)

        assertTrue(submission is CombinedQuickAddRouter.Submission.CalendarEvent)
        assertSame(draft, (submission as CombinedQuickAddRouter.Submission.CalendarEvent).draft)
        assertTrue(parser.inputs.isEmpty())
    }

    @Test
    fun `stale current draft cannot misroute new input`() {
        val start = now.plusDays(1)
        val staleDraft = CalendarEventDraft(
            rawInput = "Old event",
            parsedStart = start,
            parsedEnd = start.plusHours(1),
            parseState = ParseState.RESOLVED
        )
        val parser = RecordingParser { ParseResult(state = ParseState.NONE) }
        val router = CombinedQuickAddRouter(parser, zoneId)

        val submission = router.route("buy milk", staleDraft)

        assertEquals(CombinedQuickAddRouter.Submission.KeepItem("Shopping", "buy milk"), submission)
        assertEquals(listOf("buy milk"), parser.inputs)
    }

    @Test
    fun `invalid time range is reported instead of opening a draft`() {
        val start = now.plusDays(1)
        val draft = CalendarEventDraft(
            rawInput = "Invalid range",
            parsedStart = start,
            parsedEnd = start.minusHours(1),
            parseState = ParseState.RESOLVED
        )
        val parser = RecordingParser { error("The parser should not be called") }
        val router = CombinedQuickAddRouter(parser, zoneId)

        val submission = router.route(draft.rawInput, draft)

        assertSame(CombinedQuickAddRouter.Submission.InvalidTimeRange, submission)
    }

    private class RecordingParser(
        private val result: (String) -> ParseResult
    ) : DateParserService {
        val inputs = mutableListOf<String>()

        override fun parse(input: String, now: ZonedDateTime): ParseResult {
            inputs += input
            return result(input)
        }
    }
}
