package app.duetwatch.shared

import com.google.android.gms.wearable.DataMap
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** A health score from 0 to 100, and the day it is for. */
data class Score(val value: Int, val day: LocalDate) {
    /** The next one can come late in the morning, so this one stands until the next day's noon. */
    fun stands(now: Instant, zone: ZoneId): Boolean = now < day.plusDays(1).atTime(12, 0).atZone(zone).toInstant()
}

/** What Samsung Health made of the last night and of today. Null: it has none. */
data class Scores(val sleep: Score?, val energy: Score?)

fun scoreOf(value: Int?, epochDay: Long?): Score? =
    if (value == null || epochDay == null || value !in 0..100) null else Score(value, LocalDate.ofEpochDay(epochDay))

private fun DataMap.put(name: String, score: Score?) {
    if (score == null) return
    putInt(name, score.value)
    putLong(name + "Day", score.day.toEpochDay())
}

private fun DataMap.score(name: String) = if (containsKey(name)) scoreOf(getInt(name), getLong(name + "Day")) else null

fun Scores.toDataMap(): DataMap = DataMap().apply { put("sleep", sleep); put("energy", energy) }

fun DataMap.toScores() = Scores(score("sleep"), score("energy"))
