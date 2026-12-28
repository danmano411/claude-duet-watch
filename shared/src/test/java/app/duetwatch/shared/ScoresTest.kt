package app.duetwatch.shared

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ScoresTest {
    private val monday = LocalDate.of(2026, 12, 28)

    @Test fun scoresCrossToTheWatch() {
        for (s in listOf(Scores(Score(74, monday), Score(0, monday.minusDays(1))), Scores(null, Score(100, monday)), Scores(null, null))) {
            assertEquals(s, s.toDataMap().toScores())
        }
        assertEquals(listOf(null, null, null, null), listOf(scoreOf(101, 1), scoreOf(-1, 1), scoreOf(null, 1), scoreOf(5, null)))
    }

    @Test fun aScoreStandsUntilTheNextNoon() {
        val stands = { at: String -> Score(74, monday).stands(Instant.parse(at), ZoneId.of("America/New_York")) }
        assertEquals(listOf(true, true, false), listOf("2026-12-28T12:00:00Z", "2026-12-29T16:59:59Z", "2026-12-29T17:00:00Z").map(stands))
    }
}
