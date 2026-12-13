package ru.course.cityservices.app

import android.app.Application

open class CityServicesApplication : Application() {
    val container: AppContainer by lazy { createContainer() }
    protected open fun createContainer(): AppContainer = AppContainer(this)
}
