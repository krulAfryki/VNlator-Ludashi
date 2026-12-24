package com.winlator.cmod.reading

import android.content.Context
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * Reading-time statistics across all games.
 *
 * Totals per game come from the existing "playtime_stats" preferences (`<name>_playtime`, `<name>_play_count`),
 * which the game screen keeps up to date. Per-day time, needed for the daily goal, streaks and the charts, is
 * recorded from now on in "reading_stats" (`d|<yyyy-MM-dd>|<name>` -> milliseconds), so the daily figures start
 * when this version is installed while the all-time totals include everything played before.
 */
object ReadingStats {
    internal const val PREFS = "reading_stats"
    private const val PLAYTIME_PREFS = "playtime_stats"
    private const val KEY_GOAL = "goal_minutes"
    private const val DAY_PREFIX = "d|"
    const val DEFAULT_GOAL_MINUTES = 60

    /** Called by the game screen whenever it adds [millis] of foreground time to [name]. Cheap; safe on any thread. */
    @JvmStatic
    fun addTime(context: Context, name: String?, millis: Long) {
        if (millis <= 0L || name.isNullOrBlank() || name == "null") return
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = "$DAY_PREFIX${LocalDate.now()}|$name"
        synchronized(this) { prefs.edit().putLong(key, prefs.getLong(key, 0L) + millis).apply() }
    }

    fun goalMinutes(context: Context): Int =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_GOAL, DEFAULT_GOAL_MINUTES)

    fun setGoalMinutes(context: Context, minutes: Int) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_GOAL, minutes.coerceIn(1, 24 * 60)).apply()
    }

    data class RankEntry(val name: String, val millis: Long, val launches: Int)

    data class Snapshot(
        val goalMillis: Long,
        val todayMillis: Long,
        val totalMillis: Long,
        val weekMillis: Long,
        val monthMillis: Long,
        val averageMillisPerDay: Long,
        val totalLaunches: Int,
        val gamesRead: Int,
        val currentStreak: Int,
        val bestStreak: Int,
        val daysReadLast30: Int,
        val longestDay: Pair<LocalDate, Long>?,
        /** The last 7 days, oldest first, ending today. */
        val last7: List<Pair<LocalDate, Long>>,
        val rankAllTime: List<RankEntry>,
        val rank30: List<RankEntry>,
        val rank7: List<RankEntry>
    )

    /** Reads everything from preferences. Blocking but fast; call off the main thread. */
    fun snapshot(context: Context): Snapshot {
        val app = context.applicationContext
        val goalMillis = goalMinutes(app) * 60_000L
        val today = LocalDate.now()

        val playtime = app.getSharedPreferences(PLAYTIME_PREFS, Context.MODE_PRIVATE).all
        val totals = HashMap<String, Long>()
        val launches = HashMap<String, Int>()
        for ((key, value) in playtime) {
            when {
                key.endsWith("_playtime") && value is Long -> totals[key.removeSuffix("_playtime")] = value
                key.endsWith("_play_count") && value is Int -> launches[key.removeSuffix("_play_count")] = value
            }
        }

        // date -> total, and date -> (game -> ms)
        val perDay = HashMap<LocalDate, Long>()
        val perDayGame = HashMap<LocalDate, HashMap<String, Long>>()
        for ((key, value) in app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all) {
            if (!key.startsWith(DAY_PREFIX) || value !is Long) continue
            val parts = key.split('|', limit = 3)
            if (parts.size < 3) continue
            val date = runCatching { LocalDate.parse(parts[1]) }.getOrNull() ?: continue
            perDay[date] = (perDay[date] ?: 0L) + value
            perDayGame.getOrPut(date) { HashMap() }.merge(parts[2], value, { a, b -> a + b })
        }

        fun sumFrom(from: LocalDate): Long = perDay.filterKeys { !it.isBefore(from) && !it.isAfter(today) }.values.sum()
        fun rank(from: LocalDate?): List<RankEntry> {
            val map: Map<String, Long> = if (from == null) totals else HashMap<String, Long>().also { acc ->
                perDayGame.forEach { (date, games) -> if (!date.isBefore(from) && !date.isAfter(today)) games.forEach { (n, ms) -> acc.merge(n, ms, { a, b -> a + b }) } }
            }
            return map.filterValues { it > 0L }.entries.sortedByDescending { it.value }.map { RankEntry(it.key, it.value, launches[it.key] ?: 0) }
        }

        val weekStart = today.with(DayOfWeek.MONDAY)
        val monthStart = today.withDayOfMonth(1)
        val last30Start = today.minusDays(29)
        val last30 = sumFrom(last30Start)

        // Streaks count days on which the goal was reached. Today doesn't break the streak until it is over.
        fun met(date: LocalDate) = (perDay[date] ?: 0L) >= goalMillis
        var current = 0
        var cursor = if (met(today)) today else today.minusDays(1)
        while (met(cursor)) { current++; cursor = cursor.minusDays(1) }
        var best = 0
        var run = 0
        perDay.keys.minOrNull()?.let { first ->
            var day = first
            while (!day.isAfter(today)) {
                if (met(day)) { run++; if (run > best) best = run } else run = 0
                day = day.plusDays(1)
            }
        }

        return Snapshot(
            goalMillis = goalMillis,
            todayMillis = perDay[today] ?: 0L,
            totalMillis = totals.values.sum(),
            weekMillis = sumFrom(weekStart),
            monthMillis = sumFrom(monthStart),
            averageMillisPerDay = last30 / 30,
            totalLaunches = launches.values.sum(),
            gamesRead = totals.count { it.value > 0L },
            currentStreak = current,
            bestStreak = best,
            daysReadLast30 = perDay.count { (d, ms) -> !d.isBefore(last30Start) && !d.isAfter(today) && ms > 0L },
            longestDay = perDay.maxByOrNull { it.value }?.let { it.key to it.value },
            last7 = (6 downTo 0).map { today.minusDays(it.toLong()).let { d -> d to (perDay[d] ?: 0L) } },
            rankAllTime = rank(null),
            rank30 = rank(last30Start),
            rank7 = rank(today.minusDays(6))
        )
    }

    fun format(millis: Long): String {
        val minutes = millis / 60_000L
        val h = minutes / 60
        val m = minutes % 60
        return when {
            millis <= 0L -> "0m"
            h > 0 && m > 0 -> "${h}h ${m}m"
            h > 0 -> "${h}h"
            minutes > 0 -> "${m}m"
            else -> "< 1m"
        }
    }
}
