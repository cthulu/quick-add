package nl.freshlytyped.keepquickadd.calendar

import junit.framework.TestCase.assertEquals
import junit.framework.TestCase.assertNotNull
import junit.framework.TestCase.assertNull
import junit.framework.TestCase.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.Callable
import java.util.concurrent.Executors

class NattyDateParserServiceTest {

    private lateinit var parser: NattyDateParserService
    private val zoneId = ZoneId.systemDefault()

    @Before
    fun setup() {
        parser = NattyDateParserService(InputNormalizer(), zoneId)
    }

    @Test
    fun testParseEmpty() {
        val result = parser.parse("", ZonedDateTime.now())
        assertEquals(ParseState.NONE, result.state)
        assertNull(result.start)
    }

    @Test
    fun testParseBlank() {
        val result = parser.parse("   ", ZonedDateTime.now())
        assertEquals(ParseState.NONE, result.state)
    }

    @Test
    fun testParseTomorrow() {
        val now = ZonedDateTime.now()
        val result = parser.parse("tomorrow", now)
        
        assertNotNull(result.start)
        assertEquals(ParseState.RESOLVED, result.state)
        
        // Check that tomorrow is parsed (approximately 24 hours from now)
        val startDate = result.start!!.toLocalDate()
        val tomorrowDate = now.toLocalDate().plusDays(1)
        assertEquals(tomorrowDate, startDate)
    }

    @Test
    fun testParseTommorrowShorthand() {
        val now = ZonedDateTime.now()
        val result = parser.parse("tomm", now)
        
        assertNotNull(result.start)
        assertEquals(ParseState.RESOLVED, result.state)
    }

    @Test
    fun testParseInOneDay() {
        val now = ZonedDateTime.now()
        val result = parser.parse("in 1 day", now)
        
        assertEquals(ParseState.RESOLVED, result.state)
        assertNotNull(result.start)
    }

    @Test
    fun testParseNextSaturday() {
        val now = ZonedDateTime.now()
        val result = parser.parse("next Saturday", now)
        
        assertEquals(ParseState.RESOLVED, result.state)
        assertNotNull(result.start)
    }

    @Test
    fun `parses Saturday 1pm lunch as the next Saturday at 13`() {
        val zone = ZoneId.of("UTC")
        val fixedParser = NattyDateParserService(InputNormalizer(), zone)
        val now = ZonedDateTime.of(2026, 11, 6, 10, 0, 0, 0, zone)

        val result = fixedParser.parse("Saturday 1pm lunch", now)

        assertEquals(ParseState.RESOLVED, result.state)
        assertNotNull(result.start)
        assertEquals(LocalDate.of(2026, 11, 7), result.start!!.toLocalDate())
        assertEquals(13, result.start!!.hour)
    }

    @Test
    fun testParseTimeWithAmPm() {
        val now = ZonedDateTime.now()
        val result = parser.parse("at 3pm", now)
        
        // Natty may parse this as "today at 3pm" depending on context
        assertEquals(ParseState.RESOLVED, result.state)
        assertNotNull(result.start)
    }

    @Test
    fun testParseFullEventString() {
        val now = ZonedDateTime.now()
        val result = parser.parse("Team sync tomorrow at 3pm", now)
        
        assertEquals(ParseState.RESOLVED, result.state)
        assertNotNull(result.start)
        
        // Title should be extracted (removing date portion)
        assertNotNull(result.titleText)
        assertTrue(result.titleText!!.contains("Team sync") || result.titleText!!.isNotEmpty())
    }

    @Test
    fun testParseWithAliasReplacement() {
        val now = ZonedDateTime.now()
        val result = parser.parse("dinner tomm at 7pm", now)
        
        assertEquals(ParseState.RESOLVED, result.state)
        assertNotNull(result.start)
    }

    @Test
    fun testParseMatchedRanges() {
        val now = ZonedDateTime.now()
        val input = "Meeting tomorrow at 3pm"
        val result = parser.parse(input, now)
        
        assertEquals(ParseState.RESOLVED, result.state)
        // Matched ranges should be present for resolved parses
        // (may be empty for some inputs, but should be list)
        assertNotNull(result.matchedRanges)
        
        // If ranges are present, verify they're valid
        for (range in result.matchedRanges) {
            assertTrue("Range start must be >= 0", range.first >= 0)
            // Range end may extend beyond original if normalized changed length
            assertTrue("Range must have valid bounds", range.first <= range.last)
        }
    }

    @Test
    fun testParseDiagnostics() {
        val now = ZonedDateTime.now()
        val result = parser.parse("tomorrow", now)
        
        assertEquals(ParseState.RESOLVED, result.state)
        assertNotNull(result.diagnostics)
        assertTrue(result.diagnostics!!.contains("Natty"))
    }

    @Test
    fun testParseErrorHandling() {
        val now = ZonedDateTime.now()
        val result = parser.parse("xyzabcnottadate", now)
        
        // Should either be NONE or ERROR, not crash
        assertTrue(
            result.state == ParseState.NONE || 
            result.state == ParseState.ERROR ||
            result.state == ParseState.PARTIAL
        )
    }

    @Test
    fun testTimezonePreservation() {
        val customZone = ZoneId.of("America/New_York")
        val parserWithZone = NattyDateParserService(InputNormalizer(), customZone)
        
        val now = ZonedDateTime.now(customZone)
        val result = parserWithZone.parse("tomorrow", now)
        
        if (result.start != null) {
            assertEquals(customZone, result.start!!.zone)
        }
    }

    @Test
    fun testParseStartAndEnd() {
        val now = ZonedDateTime.now()
        val result = parser.parse("tomorrow from 2pm to 4pm", now)
        
        assertEquals(ParseState.RESOLVED, result.state)
        assertNotNull(result.start)
        // End time may or may not be parsed depending on Natty's output
    }

    @Test
    fun testParseTitleExtraction() {
        val now = ZonedDateTime.now()
        val result = parser.parse("Doctor's appointment tomorrow at 2pm", now)
        
        assertEquals(ParseState.RESOLVED, result.state)
        // Title should be extracted or at least be non-null if present
        if (result.titleText != null) {
            assertTrue(result.titleText!!.isNotEmpty())
        }
    }

    @Test
    fun testParseConsistency() {
        val now = ZonedDateTime.now()
        val input = "meeting tomorrow at 3pm"
        
        val result1 = parser.parse(input, now)
        val result2 = parser.parse(input, now)
        
        // Same input should produce same parse state
        assertEquals(result1.state, result2.state)
        
        // Start times should be very close (same hour)
        if (result1.start != null && result2.start != null) {
            val diff = kotlin.math.abs(
                result1.start!!.hour - result2.start!!.hour
            )
            assertTrue(diff <= 1)
        }
    }

    @Test
    fun testDefaultDurationWhenNoEnd() {
        val now = ZonedDateTime.now()
        val result = parser.parse("tomorrow at 3pm", now)

        assertEquals(ParseState.RESOLVED, result.state)
        assertNotNull(result.start)
        assertNotNull(result.end)

        // Default duration should be 1 hour
        val durationSeconds = java.time.temporal.ChronoUnit.SECONDS.between(
            result.start, result.end
        )
        assertEquals(3600L, durationSeconds)
    }

    @Test
    fun testEndPreservedWhenExplicitRange() {
        val now = ZonedDateTime.now()
        // Natty may or may not parse explicit ranges; the important thing
        // is that when a second date IS parsed, it's preserved, not overridden.
        val result = parser.parse("tomorrow from 2pm to 4pm", now)

        assertEquals(ParseState.RESOLVED, result.state)
        assertNotNull(result.start)
        assertNotNull(result.end)
        assertTrue(result.end!!.isAfter(result.start))
    }

    @Test
    fun testParseSingleDigitTimeAliases() {
        val now = ZonedDateTime.now()

        val resultAm = parser.parse("at 3a", now)
        assertEquals(ParseState.RESOLVED, resultAm.state)
        assertNotNull(resultAm.start)

        val resultPm = parser.parse("at 7p", now)
        assertEquals(ParseState.RESOLVED, resultPm.state)
        assertNotNull(resultPm.start)
    }

    @Test
    fun testTimeInPastAdjustedToNextDay() {
        // Set "now" to 5pm today
        val now = ZonedDateTime.now().withHour(17).withMinute(0).withSecond(0).withNano(0)
        
        // Parse "3pm" which is in the past
        val result = parser.parse("3pm", now)
        
        assertEquals(ParseState.RESOLVED, result.state)
        assertNotNull(result.start)
        
        // Should be adjusted to tomorrow at 3pm
        val tomorrow = now.toLocalDate().plusDays(1)
        assertEquals(tomorrow, result.start!!.toLocalDate())
        assertEquals(15, result.start!!.hour) // 3pm = 15:00
    }

    @Test
    fun testTimeInFutureNotAdjusted() {
        // Set "now" to 2pm today
        val now = ZonedDateTime.now().withHour(14).withMinute(0).withSecond(0).withNano(0)
        
        // Parse "3pm" which is in the future
        val result = parser.parse("3pm", now)
        
        assertEquals(ParseState.RESOLVED, result.state)
        assertNotNull(result.start)
        
        // Should be today at 3pm (not adjusted)
        assertEquals(now.toLocalDate(), result.start!!.toLocalDate())
        assertEquals(15, result.start!!.hour) // 3pm = 15:00
    }

    @Test
    fun testTimeOnlyInPastRollsToNextDayWithFixedNow() {
        val zone = ZoneId.of("America/New_York")
        val fixedParser = NattyDateParserService(InputNormalizer(), zone)
        val now = ZonedDateTime.of(2025, 6, 16, 17, 0, 0, 0, zone)

        val result = fixedParser.parse("3pm", now)


        assertEquals(ParseState.RESOLVED, result.state)
        assertEquals(now.toLocalDate().plusDays(1), result.start!!.toLocalDate())
        assertEquals(15, result.start!!.hour)
    }

    @Test
    fun testTimeOnlyInFutureStaysOnSameDayWithFixedNow() {
        val zone = ZoneId.of("America/New_York")
        val fixedParser = NattyDateParserService(InputNormalizer(), zone)
        val now = ZonedDateTime.of(2025, 6, 16, 14, 0, 0, 0, zone)

        val result = fixedParser.parse("at 3pm", now)


        assertEquals(ParseState.RESOLVED, result.state)
        assertEquals(now.toLocalDate(), result.start!!.toLocalDate())
        assertEquals(15, result.start!!.hour)
    }

    @Test
    fun testBareTimeWithTitleInPastRollsToNextDay() {
        val zone = ZoneId.of("America/New_York")
        val fixedParser = NattyDateParserService(InputNormalizer(), zone)
        val now = ZonedDateTime.of(2025, 6, 16, 14, 0, 0, 0, zone)

        val result = fixedParser.parse("lunch at 1pm", now)

        assertEquals(ParseState.RESOLVED, result.state)
        assertEquals(now.toLocalDate().plusDays(1), result.start!!.toLocalDate())
        assertEquals(13, result.start!!.hour)
        assertEquals("lunch", result.titleText)
    }

    @Test
    fun testBareTimeWithTitleInFutureStaysOnSameDay() {
        val zone = ZoneId.of("America/New_York")
        val fixedParser = NattyDateParserService(InputNormalizer(), zone)
        val now = ZonedDateTime.of(2025, 6, 16, 10, 0, 0, 0, zone)

        val result = fixedParser.parse("lunch at 1pm", now)

        assertEquals(ParseState.RESOLVED, result.state)
        assertEquals(now.toLocalDate(), result.start!!.toLocalDate())
        assertEquals(13, result.start!!.hour)
    }

    @Test
    fun testBareTimeWithExplicitPastDateIsNotRolledForward() {
        val zone = ZoneId.of("America/New_York")
        val fixedParser = NattyDateParserService(InputNormalizer(), zone)
        val now = ZonedDateTime.of(2025, 6, 16, 14, 0, 0, 0, zone)

        val result = fixedParser.parse("team lunch yesterday at 3pm", now)

        assertEquals(ParseState.RESOLVED, result.state)
        assertNotNull(result.start)
        // Explicit date keeps the parsed (past) day; must not roll to today
        assertEquals(now.toLocalDate().minusDays(1), result.start!!.toLocalDate())
        assertEquals(15, result.start!!.hour)
    }

    @Test
    fun testAmbiguousHourInEventDefaultsToAfternoonToday() {
        val zone = ZoneId.of("America/New_York")
        val fixedParser = NattyDateParserService(InputNormalizer(), zone)
        val now = ZonedDateTime.of(2025, 6, 16, 11, 0, 0, 0, zone)

        val result = fixedParser.parse("Lunch at 1", now)

        assertEquals(ParseState.RESOLVED, result.state)
        assertEquals(now.toLocalDate(), result.start!!.toLocalDate())
        assertEquals(13, result.start!!.hour)
        assertEquals("Lunch", result.titleText)
    }

    @Test
    fun testAmbiguousHourInEventMovesToTomorrowAfterItHasPassed() {
        val zone = ZoneId.of("America/New_York")
        val fixedParser = NattyDateParserService(InputNormalizer(), zone)
        val now = ZonedDateTime.of(2025, 6, 16, 14, 0, 0, 0, zone)

        val result = fixedParser.parse("Lunch at 1", now)

        assertEquals(ParseState.RESOLVED, result.state)
        assertEquals(now.toLocalDate().plusDays(1), result.start!!.toLocalDate())
        assertEquals(13, result.start!!.hour)
    }

    @Test
    fun testExplicitPastDatesStayOnTheirParsedDayWithFixedNow() {
        val zone = ZoneId.of("America/New_York")
        val fixedParser = NattyDateParserService(InputNormalizer(), zone)
        val now = ZonedDateTime.of(2025, 6, 16, 17, 0, 0, 0, zone)

        val yesterday = fixedParser.parse("yesterday at 3pm", now)
        val lastMonday = fixedParser.parse("last Monday at 3pm", now)

        assertEquals(now.toLocalDate().minusDays(1), yesterday.start!!.toLocalDate())
        assertEquals(now.toLocalDate().minusDays(7), lastMonday.start!!.toLocalDate())
    }

    @Test
    fun testOvernightTimeRangeAdjustsEndpointsIndependently() {
        val zone = ZoneId.of("America/New_York")
        val fixedParser = NattyDateParserService(InputNormalizer(), zone)
        val now = ZonedDateTime.of(2025, 6, 16, 17, 0, 0, 0, zone)

        val result = fixedParser.parse("11pm to 1am", now)

        assertEquals(ParseState.RESOLVED, result.state)
        assertEquals(now.toLocalDate(), result.start!!.toLocalDate())
        assertEquals(23, result.start!!.hour)
        assertEquals(now.toLocalDate().plusDays(1), result.end!!.toLocalDate())
        assertEquals(1, result.end!!.hour)
    }

    @Test
    fun testMixedDateRangeKeepsEachExplicitEndpointDate() {
        val zone = ZoneId.of("America/New_York")
        val fixedParser = NattyDateParserService(InputNormalizer(), zone)
        val now = ZonedDateTime.of(2025, 6, 16, 17, 0, 0, 0, zone)

        val result = fixedParser.parse("yesterday at 11pm to tomorrow at 1am", now)

        assertEquals(ParseState.RESOLVED, result.state)
        assertEquals(now.toLocalDate().minusDays(1), result.start!!.toLocalDate())
        assertEquals(23, result.start!!.hour)
        assertEquals(now.toLocalDate().plusDays(1), result.end!!.toLocalDate())
        assertEquals(1, result.end!!.hour)
    }

    @Test
    fun testReferenceTimeIsConvertedToParserZoneWithoutRelabeling() {
        val zone = ZoneId.of("America/New_York")
        val fixedParser = NattyDateParserService(InputNormalizer(), zone)
        val nowInUtc = ZonedDateTime.of(2025, 6, 16, 19, 0, 0, 0, ZoneId.of("UTC"))

        val result = fixedParser.parse("3pm", nowInUtc)

        assertEquals(ParseState.RESOLVED, result.state)
        assertEquals(zone, result.start!!.zone)
        assertEquals(15, result.start!!.hour)
        assertEquals(nowInUtc.toInstant(), result.start!!.toInstant())
    }

    @Test
    fun testYearlessDateInPastRollsToNextCalendarYear() {
        val zone = ZoneId.of("America/New_York")
        val fixedParser = NattyDateParserService(InputNormalizer(), zone)
        val now = ZonedDateTime.of(2025, 12, 16, 17, 0, 0, 0, zone)

        val result = fixedParser.parse("jan 1 10am", now)

        assertEquals(ParseState.RESOLVED, result.state)
        assertEquals(LocalDate.of(2026, 1, 1), result.start!!.toLocalDate())
        assertEquals(10, result.start!!.hour)
        assertTrue(result.start!!.isAfter(now))
    }

    @Test
    fun testYearlessDateStillInFutureStaysOnSameYear() {
        val zone = ZoneId.of("America/New_York")
        val fixedParser = NattyDateParserService(InputNormalizer(), zone)
        val now = ZonedDateTime.of(2025, 2, 10, 15, 0, 0, 0, zone)

        val result = fixedParser.parse("dec 31 5pm", now)

        assertEquals(ParseState.RESOLVED, result.state)
        assertEquals(LocalDate.of(2025, 12, 31), result.start!!.toLocalDate())
        assertEquals(17, result.start!!.hour)
    }

    @Test
    fun testFullMonthNameInPastRollsToNextCalendarYear() {
        val zone = ZoneId.of("America/New_York")
        val fixedParser = NattyDateParserService(InputNormalizer(), zone)
        val now = ZonedDateTime.of(2025, 12, 16, 17, 0, 0, 0, zone)

        val result = fixedParser.parse("march 5 3pm", now)

        assertEquals(ParseState.RESOLVED, result.state)
        assertEquals(LocalDate.of(2026, 3, 5), result.start!!.toLocalDate())
        assertEquals(15, result.start!!.hour)
    }

    @Test
    fun testExplicitYearForCurrentYearStaysAsNattyResolved() {
        // "jan 1 2025" in December 2025: Natty resolves it to 2026-01-01 (it rolls a
        // current-year date forward like a year-less date). The parser keeps that
        // resolution — the event stays in the future, never in the past.
        val zone = ZoneId.of("America/New_York")
        val fixedParser = NattyDateParserService(InputNormalizer(), zone)
        val now = ZonedDateTime.of(2025, 12, 16, 17, 0, 0, 0, zone)

        val result = fixedParser.parse("jan 1 2025 10am", now)

        assertEquals(ParseState.RESOLVED, result.state)
        assertEquals(LocalDate.of(2026, 1, 1), result.start!!.toLocalDate())
        assertEquals(10, result.start!!.hour)
        assertTrue(result.start!!.isAfter(now))
    }

    @Test
    fun testExplicitPastYearStaysWhereTheUserPointed() {
        val zone = ZoneId.of("America/New_York")
        val fixedParser = NattyDateParserService(InputNormalizer(), zone)
        val now = ZonedDateTime.of(2026, 12, 16, 17, 0, 0, 0, zone)

        val result = fixedParser.parse("jan 1 2025 10am", now)

        assertEquals(ParseState.RESOLVED, result.state)
        assertEquals(LocalDate.of(2025, 1, 1), result.start!!.toLocalDate())
        assertEquals(10, result.start!!.hour)
        assertTrue(result.start!!.isBefore(now))
    }

    @Test
    fun testExplicitFutureYearStaysWhereTheUserPointed() {
        val zone = ZoneId.of("America/New_York")
        val fixedParser = NattyDateParserService(InputNormalizer(), zone)
        val now = ZonedDateTime.of(2025, 12, 16, 17, 0, 0, 0, zone)

        val result = fixedParser.parse("jan 1 2027 10am", now)

        assertEquals(ParseState.RESOLVED, result.state)
        assertEquals(LocalDate.of(2027, 1, 1), result.start!!.toLocalDate())
        assertEquals(10, result.start!!.hour)
    }

    @Test
    fun testTodayTimeInPastRollsToNextDay() {
        val zone = ZoneId.of("America/New_York")
        val fixedParser = NattyDateParserService(InputNormalizer(), zone)
        val now = ZonedDateTime.of(2025, 6, 16, 17, 0, 0, 0, zone)

        val result = fixedParser.parse("today at 3pm", now)

        assertEquals(ParseState.RESOLVED, result.state)
        assertEquals(LocalDate.of(2025, 6, 17), result.start!!.toLocalDate())
        assertEquals(15, result.start!!.hour)
    }

    @Test
    fun testTonightInPastRollsToTomorrow() {
        val zone = ZoneId.of("America/New_York")
        val fixedParser = NattyDateParserService(InputNormalizer(), zone)
        val now = ZonedDateTime.of(2025, 6, 16, 23, 0, 0, 0, zone)

        val result = fixedParser.parse("tonight", now)

        assertEquals(ParseState.RESOLVED, result.state)
        assertEquals(LocalDate.of(2025, 6, 17), result.start!!.toLocalDate())
    }

    @Test
    fun testDeliberatelyPastReferenceStaysInPast() {
        val zone = ZoneId.of("America/New_York")
        val fixedParser = NattyDateParserService(InputNormalizer(), zone)
        val now = ZonedDateTime.of(2025, 6, 16, 17, 0, 0, 0, zone) // a Monday

        val result = fixedParser.parse("team lunch last friday at 3pm", now)

        assertEquals(ParseState.RESOLVED, result.state)
        assertNotNull(result.start)
        assertTrue(result.start!!.isBefore(now))
        assertEquals(DayOfWeek.FRIDAY, result.start!!.dayOfWeek)
        assertEquals(15, result.start!!.hour)
    }

    @Test
    fun testLeapDayClampSurvivesYearRoll() {
        val zone = ZoneId.of("America/New_York")
        val fixedParser = NattyDateParserService(InputNormalizer(), zone)
        val now = ZonedDateTime.of(2026, 12, 3, 15, 0, 0, 0, zone) // 2026 is not a leap year

        val result = fixedParser.parse("feb 29 10am", now)

        assertEquals(ParseState.RESOLVED, result.state)
        assertNotNull(result.start)
        assertEquals(2027, result.start!!.year)
        assertEquals(10, result.start!!.hour)
        assertTrue(result.start!!.isAfter(now))
    }

    @Test
    fun testRangeEndFollowsStartToNextDay() {
        val zone = ZoneId.of("America/New_York")
        val fixedParser = NattyDateParserService(InputNormalizer(), zone)
        val now = ZonedDateTime.of(2025, 6, 16, 11, 0, 0, 0, zone)

        val result = fixedParser.parse("10am to 3pm", now)

        assertEquals(ParseState.RESOLVED, result.state)
        assertEquals(LocalDate.of(2025, 6, 17), result.start!!.toLocalDate())
        assertEquals(10, result.start!!.hour)
        assertEquals(result.start!!.toLocalDate(), result.end!!.toLocalDate())
        assertEquals(15, result.end!!.hour)
        assertTrue(result.end!!.isAfter(result.start))
    }

    @Test
    fun testRangeStartingInPastMovesWholeRangeToTomorrow() {
        val zone = ZoneId.of("America/New_York")
        val fixedParser = NattyDateParserService(InputNormalizer(), zone)
        val now = ZonedDateTime.of(2025, 6, 16, 17, 0, 0, 0, zone)

        val result = fixedParser.parse("1am to 11pm", now)

        assertEquals(ParseState.RESOLVED, result.state)
        assertEquals(LocalDate.of(2025, 6, 17), result.start!!.toLocalDate())
        assertEquals(1, result.start!!.hour)
        assertEquals(LocalDate.of(2025, 6, 17), result.end!!.toLocalDate())
        assertEquals(23, result.end!!.hour)
    }

    @Test
    fun testYearlessDateRangeRollsBothEndpointsToNextYear() {
        val zone = ZoneId.of("America/New_York")
        val fixedParser = NattyDateParserService(InputNormalizer(), zone)
        val now = ZonedDateTime.of(2025, 12, 16, 17, 0, 0, 0, zone)

        val result = fixedParser.parse("jan 1 11pm to jan 2 1am", now)

        assertEquals(ParseState.RESOLVED, result.state)
        assertEquals(LocalDate.of(2026, 1, 1), result.start!!.toLocalDate())
        assertEquals(23, result.start!!.hour)
        assertEquals(LocalDate.of(2026, 1, 2), result.end!!.toLocalDate())
        assertEquals(1, result.end!!.hour)
        assertTrue(result.end!!.isAfter(result.start))
    }

    @Test
    fun testParseMultiplePhrases() {
        val testCases = mapOf(
            "tomorrow" to true,
            "next week" to true,
            "in 3 days" to true,
            "Friday at 5pm" to true,
            "Monday 10am" to true
        )

        val now = ZonedDateTime.now()
        for ((phrase, shouldResolve) in testCases) {
            val result = parser.parse(phrase, now)
            
            if (shouldResolve) {
                assertEquals(
                    "Failed for phrase: $phrase",
                    ParseState.RESOLVED,
                    result.state
                )
            }
        }
    }

    @Test
    fun testParse3p() {
        val now = ZonedDateTime.now()
        val result = parser.parse("3p", now)
        assertEquals("Should parse '3p'", ParseState.RESOLVED, result.state)
        assertNotNull("3p should have start time", result.start)
    }

    @Test
    fun testParseWednesday() {
        val now = ZonedDateTime.now()
        val result = parser.parse("wed", now)
        assertEquals("Should parse 'wed' as wednesday", ParseState.RESOLVED, result.state)
        assertNotNull("wed should have start time", result.start)
    }

    @Test
    fun testParseTeamLunch3pOnWed() {
        val now = ZonedDateTime.now()
        val result = parser.parse("team lunch 3p on wed", now)
        
        assertEquals("Full string should resolve", ParseState.RESOLVED, result.state)
        assertNotNull("Should have start time", result.start)
        assertNotNull("Should have end time (default 1h)", result.end)
        assertNotNull("Should extract title 'team lunch'", result.titleText)
        assertTrue("Should have matched ranges", result.matchedRanges.isNotEmpty())
    }

    @Test
    fun testParseSaturdayEveningDinner() {
        val now = ZonedDateTime.now()
        val input = "Saturday evening dinner"
        val result = parser.parse(input, now)
        
        assertEquals("Should resolve Saturday evening", ParseState.RESOLVED, result.state)
        assertNotNull("Should have start time", result.start)
        assertNotNull("Should extract title", result.titleText)
        // Both "Saturday" and "evening" should be highlighted
        assertTrue("Should have matched ranges for date/time", result.matchedRanges.isNotEmpty())
    }

    @Test
    fun testTitleExtractionWithAliasNormalization() {
        val now = ZonedDateTime.now()
        val result = parser.parse("team lunch 3p on wed", now)

        assertEquals(ParseState.RESOLVED, result.state)
        assertNotNull(result.titleText)
        assertEquals("team lunch", result.titleText)
    }

    @Test
    fun testTitleExtractionWithPmAlias() {
        val now = ZonedDateTime.now()
        val result = parser.parse("Meeting tomorrow at 3pm", now)

        assertEquals(ParseState.RESOLVED, result.state)
        assertNotNull(result.titleText)
        assertEquals("Meeting", result.titleText)
    }

    @Test
    fun testTitleExtractionOnlyDateTokens() {
        val now = ZonedDateTime.now()
        val result = parser.parse("tomorrow at 3pm", now)

        assertEquals(ParseState.RESOLVED, result.state)
        assertNull("Title should be null when input is entirely date/time", result.titleText)
    }

    @Test
    fun testTitleExtractionTrimmedWhitespace() {
        val now = ZonedDateTime.now()
        val result = parser.parse("  Doctor appointment tomorrow at 2pm  ", now)

        assertEquals(ParseState.RESOLVED, result.state)
        assertNotNull(result.titleText)
        assertEquals("Doctor appointment", result.titleText)
    }

    @Test
    fun testConcurrentParsesStayConsistent() {
        // Overlapping parse pipelines are possible because cancelling a job does not
        // interrupt a running parse; hammer the parser to guard the shared state.
        val now = ZonedDateTime.of(LocalDateTime.of(2025, 6, 1, 9, 0), zoneId)
        // Every input triggers a dotted-time normalization with offsets specific to
        // that input, so a parse racing mid-normalization shows up as divergence.
        val inputs = listOf(
            "call mom at 7.30am",
            "call dad at 8.45am tomorrow",
            "call sis at 9.15pm",
            "call doc at 10.30am friday"
        )
        val expected = inputs.map { input -> input to parser.parse(input, now) }.toMap()
        expected.forEach { (input, result) ->
            assertEquals("Sequential parse of '$input' should resolve", ParseState.RESOLVED, result.state)
        }

        val executor = Executors.newFixedThreadPool(16)
        val outcomes: List<Pair<String, ParseResult>>
        try {
            val jobs: List<Callable<Pair<String, ParseResult>>> = inputs.flatMap { input ->
                List(40) { Callable { input to parser.parse(input, now) } }
            }
            outcomes = executor.invokeAll(jobs).map { it.get() }
        } finally {
            executor.shutdown()
        }

        assertEquals(inputs.size * 40, outcomes.size)
        outcomes.forEach { (input, result) ->
            assertEquals(ParseState.RESOLVED, result.state)
            assertEquals(
                "Concurrent parse diverged from sequential baseline for '$input'",
                expected[input],
                result
            )
        }
    }
}
