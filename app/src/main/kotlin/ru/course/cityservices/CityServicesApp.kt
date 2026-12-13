package ru.course.cityservices

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import ru.course.cityservices.application.SessionState
import ru.course.cityservices.ui.AppViewModel
import ru.course.cityservices.ui.LoginViewModel
import ru.course.cityservices.ui.NotificationsViewModel
import ru.course.cityservices.ui.RequestsViewModel
import ru.course.cityservices.ui.Route
import ru.course.cityservices.ui.ScreenFactoryProvider
import ru.course.cityservices.ui.ScreenOrigin
import ru.course.cityservices.ui.ServiceDetailViewModel
import ru.course.cityservices.ui.ServicesViewModel
import ru.course.cityservices.ui.screen.LoginScreen
import ru.course.cityservices.ui.screen.NotificationsScreen
import ru.course.cityservices.ui.screen.RequestsScreen
import ru.course.cityservices.ui.screen.RestoreFailedScreen
import ru.course.cityservices.ui.screen.ServiceDetailScreen
import ru.course.cityservices.ui.screen.ServicesScreen
import ru.course.cityservices.ui.screen.errorText

@Composable
fun CityServicesApp(root: AppViewModel, factories: ScreenFactoryProvider) {
    val state by root.state.collectAsStateWithLifecycle()
    DisposableEffect(root) {
        val lifecycle = ProcessLifecycleOwner.get().lifecycle
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) root.setForeground(true)
            if (event == Lifecycle.Event.ON_STOP) root.setForeground(false)
        }
        lifecycle.addObserver(observer)
        root.setForeground(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
        onDispose { lifecycle.removeObserver(observer) }
    }
    BackHandler(enabled = state.session is SessionState.Active && state.navigation.current != Route.Services) { root.back() }
    Scaffold { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (val session = state.session) {
                SessionState.Restoring -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                is SessionState.Unavailable -> RestoreFailedScreen(session.error, root::retryRestore)
                else -> {
                    val context = (session as? SessionState.Active)?.context
                    val nav = state.navigation
                    val factory = remember(nav.entryId, context) { factories.factory(context, nav) }
                    val owner = root.destinationOwner
                    val origin = context?.let { ScreenOrigin(it, nav.entryId) }
                    Column {
                        state.logoutError?.let { Text(errorText(it), color = MaterialTheme.colorScheme.error) }
                        when (val route = nav.current) {
                            Route.Login -> LoginScreen(viewModel(viewModelStoreOwner = owner, factory = factory))
                            Route.Services -> {
                                val vm: ServicesViewModel = viewModel(viewModelStoreOwner = owner, factory = factory)
                                ServicesScreen(vm, onOpen = { id ->
                                    vm.opened(id); root.open(requireNotNull(origin), Route.ServiceDetail(id))
                                }, onRequests = { root.open(requireNotNull(origin), Route.Requests) },
                                    onNotifications = { root.open(requireNotNull(origin), Route.Notifications) }, onLogout = root::logout)
                            }
                            is Route.ServiceDetail -> {
                                val vm: ServiceDetailViewModel = viewModel(viewModelStoreOwner = owner, factory = factory)
                                LaunchedEffect(vm) {
                                    vm.state.collect { value -> value.pendingNavigation?.let {
                                        root.apply(it); vm.acknowledge(it.actionId)
                                    } }
                                }
                                ServiceDetailScreen(vm, onBack = { root.back() },
                                    onRequests = { root.open(requireNotNull(origin), Route.Requests) })
                            }
                            Route.Requests -> RequestsScreen(viewModel<RequestsViewModel>(viewModelStoreOwner = owner, factory = factory)) { root.back() }
                            Route.Notifications -> NotificationsScreen(viewModel<NotificationsViewModel>(viewModelStoreOwner = owner, factory = factory)) { root.back() }
                        }
                    }
                    if (state.isLoggingOut) CircularProgressIndicator(Modifier.align(Alignment.Center))
                }
            }
        }
    }
}
