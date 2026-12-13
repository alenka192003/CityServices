package ru.course.cityservices.analytic

import android.util.Log
import ru.course.cityservices.support.EventTracker

class AnalyticsTracker : EventTracker {
    override fun track(eventName: String, parameters: Map<String, String>) {
        Log.d("CityAnalytics", "$eventName $parameters")
    }
}
