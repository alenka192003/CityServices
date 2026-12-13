package ru.course.cityservices.support

import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

data class RefreshSettings(val interval: Duration = 30.seconds) {
    init { require(interval.isFinite() && interval.isPositive()) }
}

data class ApiDelaySettings(
    val login: Duration = 700.milliseconds, val catalog: Duration = 800.milliseconds,
    val requests: Duration = 600.milliseconds, val create: Duration = 900.milliseconds,
) {
    init { require(listOf(login, catalog, requests, create).all { it.isFinite() && !it.isNegative() }) }
}

fun interface TimeSource {
    fun now(): Instant
    companion object { val System = TimeSource { Clock.System.now() } }
}

fun interface EventTracker {
    fun track(eventName: String, parameters: Map<String, String>)
}

fun EventTracker.record(eventName: String, parameters: Map<String, String> = emptyMap()) {
    // Telemetry must not turn a committed operation into a network failure.
    try { track(eventName, parameters) } catch (e: Exception) {
        if (e is kotlinx.coroutines.CancellationException) throw e
    }
}
