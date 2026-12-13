package ru.course.cityservices.util

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Instant

class TimeFormatTest {
    private fun time(delta: Long) = TimeFormat.relative(Instant.fromEpochMilliseconds(0),Instant.fromEpochMilliseconds(delta))
    @Test fun `subminute and future times are just now`() {
        assertEquals(RelativeTime(RelativeTimeUnit.JUST_NOW),time(59_999))
        assertEquals(RelativeTime(RelativeTimeUnit.JUST_NOW),time(-1000))
    }
    @Test fun `minutes contain numeric value not localized text`() {
        assertEquals(RelativeTime(RelativeTimeUnit.MINUTES,5),time(5*60_000))
    }
    @Test fun `hours contain numeric value`() {
        assertEquals(RelativeTime(RelativeTimeUnit.HOURS,3),time(3*3_600_000))
    }
    @Test fun `day boundary is yesterday`() {
        assertEquals(RelativeTime(RelativeTimeUnit.YESTERDAY),time(86_400_000))
    }
    @Test fun `two day boundary switches to days`() {
        assertEquals(RelativeTime(RelativeTimeUnit.DAYS,2),time(172_800_000))
    }
}
