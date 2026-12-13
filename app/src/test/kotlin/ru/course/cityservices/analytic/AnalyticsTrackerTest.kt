package ru.course.cityservices.analytic

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.course.cityservices.support.EventTracker
import ru.course.cityservices.support.record

class AnalyticsTrackerTest {
    @Test fun `recording telemetry is platform independent`() {
        val events = mutableListOf<String>()
        val recorder = EventTracker { name, _ -> events += name }
        recorder.record("request_created")
        assertEquals(listOf("request_created"), events)
    }
    @Test fun `telemetry outage does not fail caller`() {
        EventTracker { _, _ -> error("logging unavailable") }.record("login_success")
    }
}
