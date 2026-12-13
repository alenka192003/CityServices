package ru.course.cityservices.util

import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

enum class RelativeTimeUnit { JUST_NOW, MINUTES, HOURS, YESTERDAY, DAYS }
data class RelativeTime(val unit: RelativeTimeUnit, val count: Long = 0)

object TimeFormat {
    fun relative(instant: Instant, now: Instant = Clock.System.now()): RelativeTime {
        val duration = now - instant
        return when {
            duration.isNegative() || duration < 1.minutes -> RelativeTime(RelativeTimeUnit.JUST_NOW)
            duration < 1.hours -> RelativeTime(RelativeTimeUnit.MINUTES, duration.inWholeMinutes)
            duration < 1.days -> RelativeTime(RelativeTimeUnit.HOURS, duration.inWholeHours)
            duration < 2.days -> RelativeTime(RelativeTimeUnit.YESTERDAY)
            else -> RelativeTime(RelativeTimeUnit.DAYS, duration.inWholeDays)
        }
    }
}
