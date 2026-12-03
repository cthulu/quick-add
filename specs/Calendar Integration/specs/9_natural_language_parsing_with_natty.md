# Step 9: Natural Language Parsing with Natty

## Goal
Integrate Natty as the natural-language parser backend and produce structured parse results from freeform input. Include a normalization layer for common shorthand/typos (e.g., "tomm").

## Scope
- Add Natty dependency and parser adapter implementation.
- Convert Natty output into app-level `ParseResult`.
- Implement pre-parse normalization and fuzzy aliases for user shorthand.
- Keep execution local and fast.

## Non-Goals
- UI highlighting polish is handled in next step.
- Calendar integration is handled in step 11.

## Technical Details

### Dependency
Add Natty dependency (community-maintained artifact):
- Group: `io.github.natty-parser`
- Artifact: `natty`
- Version: latest stable approved by project constraints

Ensure compatibility with:
- Kotlin + JVM 21
- Android SDK 36 target

### Parser Adapter
Implement:

```kotlin
class NattyDateParserService : DateParserService
```

Flow:
1. Normalize input (see below).
2. Parse via Natty `Parser`.
3. Read first best `DateGroup` (or multiple if needed).
4. Convert `Date` to `ZonedDateTime` using device/default timezone.
5. Extract matched text region from Natty metadata where available.
6. Infer title by removing matched date segment from raw input.

### Normalization Layer
Implement deterministic preprocessing before Natty:
- lowercase
- trim/reduce repeated spaces
- alias replacements:
  - `tomm` -> `tomorrow`
  - `tmrw` -> `tomorrow`
  - `sat` -> `saturday` (if standalone token)
- convert "in 1 day" variants to parser-friendly spacing/form

Keep mapping table configurable for future expansion.

### ParseResult Contract
Return:
- `start: ZonedDateTime?`
- `end: ZonedDateTime?`
- `titleText: String?`
- `matchedRanges: List<IntRange>`
- `state: ParseState` (`NONE/PARTIAL/RESOLVED/ERROR`)
- `confidence: Float?` (optional heuristic)

State guidelines:
- `NONE`: no date tokens detected
- `PARTIAL`: time/date phrase detected but not fully resolvable
- `RESOLVED`: concrete datetime parsed
- `ERROR`: parser failure/exception

### Performance Constraints
- Parse on background thread (coroutines dispatcher/worker thread).
- Avoid blocking UI thread.
- Target median parse under 200ms for typical quick-add input.

## Deliverables
- Natty integrated and wrapped in `DateParserService`.
- Normalization module + shorthand alias support.
- Unit tests for key phrases and timezone conversion.

## Acceptance Criteria
- Inputs parse successfully:
  - "tomorrow"
  - "tomm"
  - "in 1 day"
  - "next Saturday"
  - "at 3pm"
  - "Meeting tomorrow at 3pm"
- Parsed start time resolves correctly in local timezone.
- App remains responsive while parsing.

### Future-Only Event Policy

Events must land in the future. Resolved datetimes that the parser anchored itself —
year-less dates ("jan 1", "dec 31"), bare times ("3pm"), and relative words ("tonight",
"today") — resolve against the current year/day, so when they land in the past the
parser rolls them forward: a past time-of-day moves to the next day, a past
day-of-year moves to the next calendar year, even if that is a year away.

References the user deliberately pointed at the past ("yesterday", "last Friday",
"3 weeks ago", or a different calendar year such as "jan 1 2025") are kept exactly
where the user pointed, so past events can still be logged on purpose.

### Range Endpoint Policy

Range endpoints are rolled independently under the future-only policy above, which
preserves overnight ranges such as `11pm to 1am`. If an endpoint is then left at or
before the start (e.g. `10am to 3pm` whose start rolled to the next day), the parser
advances the end day by day until it is after the start. The parser must not shift or
normalize an entire interval as a whole.
