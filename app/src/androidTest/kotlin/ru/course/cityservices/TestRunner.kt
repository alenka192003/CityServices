package ru.course.cityservices

import android.app.Application
import android.content.Context
import androidx.test.runner.AndroidJUnitRunner
import ru.course.cityservices.app.AppContainer
import ru.course.cityservices.app.CityServicesApplication
import ru.course.cityservices.network.FailurePlan
import ru.course.cityservices.support.ApiDelaySettings
import kotlin.time.Duration

class TestRunner : AndroidJUnitRunner() {
    override fun newApplication(cl: ClassLoader, className: String, context: Context): Application =
        super.newApplication(cl, TestApplication::class.java.name, context)
}

class TestApplication : CityServicesApplication() {
    override fun createContainer(): AppContainer = AppContainer(this,
        ApiDelaySettings(Duration.ZERO, Duration.ZERO, Duration.ZERO, Duration.ZERO),
        FailurePlan.None, advance = { false })
}
