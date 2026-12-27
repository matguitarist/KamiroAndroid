package io.github.matguitarist.kamiro.model

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** What a list by date is cut into: each day of the last week, then months. */
sealed interface Period {
    data class Day(val date: LocalDate) : Period
    data class Month(val month: YearMonth) : Period

    companion object {
        fun of(millis: Long, today: LocalDate, zone: ZoneId): Period {
            // A date still to come (a camera set wrong) reads as today.
            val date = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate().coerceAtMost(today)
            return if (date > today.minusDays(7)) Day(date) else Month(YearMonth.from(date))
        }

        /** Where each period starts in [items], which are in order of date. */
        fun starts(items: List<FileItem>, today: LocalDate, zone: ZoneId): Map<Int, Period> {
            val starts = HashMap<Int, Period>()
            var last: Period? = null
            items.forEachIndexed { at, item ->
                val period = of(item.latest, today, zone)
                if (period != last) starts[at] = period
                last = period
            }
            return starts
        }
    }
}
