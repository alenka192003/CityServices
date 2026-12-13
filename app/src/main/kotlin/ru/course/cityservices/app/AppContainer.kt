package ru.course.cityservices.app

import android.content.Context
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.room.Room
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import ru.course.cityservices.analytic.AnalyticsTracker
import ru.course.cityservices.application.AuthService
import ru.course.cityservices.application.CatalogService
import ru.course.cityservices.application.InMemoryNotificationStore
import ru.course.cityservices.application.RequestService
import ru.course.cityservices.network.FakeApi
import ru.course.cityservices.network.FailurePlan
import ru.course.cityservices.network.FileFakeServerStore
import ru.course.cityservices.storage.AppDatabase
import ru.course.cityservices.storage.DataStoreSessionStore
import ru.course.cityservices.storage.RoomRequestStore
import ru.course.cityservices.ui.AppViewModel
import ru.course.cityservices.ui.LoginViewModel
import ru.course.cityservices.ui.NotificationsViewModel
import ru.course.cityservices.ui.RequestRefreshCoordinator
import ru.course.cityservices.ui.RequestsViewModel
import ru.course.cityservices.ui.Route
import ru.course.cityservices.ui.ScreenFactoryProvider
import ru.course.cityservices.ui.ScreenOrigin
import ru.course.cityservices.ui.ServiceDetailViewModel
import ru.course.cityservices.ui.ServicesViewModel
import ru.course.cityservices.support.ApiDelaySettings
import kotlin.random.Random

class AppContainer(
    context: Context,
    delays: ApiDelaySettings = ApiDelaySettings(),
    failures: FailurePlan = FailurePlan.Demo,
    advance: () -> Boolean = { Random.nextFloat() < 0.35f },
) {
    private val application = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val tracker = AnalyticsTracker()
    private val api = FakeApi(FileFakeServerStore(File(application.filesDir, "fake-server.bin")),
        delays = delays, failures = failures, advance = advance)
    private val db = Room.databaseBuilder(application, AppDatabase::class.java, "city-services.db")
        .addMigrations(AppDatabase.MIGRATION_1_2).build()
    private val auth = AuthService(api, DataStoreSessionStore(application), tracker)
    private val catalog = CatalogService(api, auth, tracker)
    private val notifications = InMemoryNotificationStore()
    private val requests = RequestService(api, RoomRequestStore(db), auth, notifications, tracker)
    private val refresh = RequestRefreshCoordinator(requests, scope)

    val rootFactory = viewModelFactory {
        initializer { AppViewModel(auth, catalog, notifications, refresh, createSavedStateHandle()) }
    }

    val screenFactories = ScreenFactoryProvider { context, navigation ->
        viewModelFactory {
            when (val route = navigation.current) {
                Route.Login -> initializer { LoginViewModel(auth, createSavedStateHandle()) }
                Route.Services -> initializer { ServicesViewModel(requireNotNull(context), catalog, notifications, tracker) }
                is Route.ServiceDetail -> initializer {
                    ServiceDetailViewModel(ScreenOrigin(requireNotNull(context), navigation.entryId), route.serviceId,
                        catalog, requests, createSavedStateHandle())
                }
                Route.Requests -> initializer { RequestsViewModel(requireNotNull(context), requests, refresh, createSavedStateHandle()) }
                Route.Notifications -> initializer { NotificationsViewModel(requireNotNull(context), notifications) }
            }
        }
    }
}
