package ru.course.cityservices.ui

import android.os.Bundle
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.SAVED_STATE_REGISTRY_OWNER_KEY
import androidx.lifecycle.VIEW_MODEL_STORE_OWNER_KEY
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.enableSavedStateHandles
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.MutableCreationExtras
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import ru.course.cityservices.application.SessionContext

sealed interface Route {
    data object Login : Route
    data object Services : Route
    data class ServiceDetail(val serviceId: Long) : Route
    data object Requests : Route
    data object Notifications : Route
}

data class NavigationState(val current: Route, val entryId: String = UUID.randomUUID().toString())
data class ScreenOrigin(val context: SessionContext, val entryId: String)
data class NavigationCommand(val actionId: String, val origin: ScreenOrigin, val target: Route)

class NavigationController {
    private val mutable = MutableStateFlow(NavigationState(Route.Login))
    val state = mutable.asStateFlow()
    private var context: SessionContext? = null

    fun setSession(value: SessionContext?) {
        if (value != context) {
            context = value
            mutable.value = NavigationState(if (value == null) Route.Login else Route.Services)
        }
    }

    fun open(origin: ScreenOrigin, target: Route): Boolean {
        if (context != origin.context || state.value.entryId != origin.entryId || target == Route.Login) return false
        if (target is Route.ServiceDetail && target.serviceId <= 0) return false
        mutable.value = NavigationState(target)
        return true
    }

    fun apply(command: NavigationCommand): Boolean = open(command.origin, command.target)

    fun back(): Boolean {
        if (state.value.current == Route.Login || state.value.current == Route.Services) return false
        mutable.value = NavigationState(Route.Services)
        return true
    }

    fun snapshot(): Bundle = Bundle().apply {
        putLong("user", context?.user?.id ?: -1)
        putString("entry", state.value.entryId)
        putString("route", when (state.value.current) {
            Route.Login -> "login"
            Route.Services -> "services"
            is Route.ServiceDetail -> "detail"
            Route.Requests -> "requests"
            Route.Notifications -> "notifications"
        })
        (state.value.current as? Route.ServiceDetail)?.let { putLong("service", it.serviceId) }
    }

    fun restore(saved: Bundle, value: SessionContext): Boolean {
        if (context != value || saved.getLong("user", -1) != value.user.id) return false
        val route = when (saved.getString("route")) {
            "services" -> Route.Services
            "detail" -> saved.getLong("service", -1).takeIf { it > 0 }?.let { Route.ServiceDetail(it) }
                ?: return false
            "requests" -> Route.Requests
            "notifications" -> Route.Notifications
            else -> return false
        }
        mutable.value = NavigationState(route, saved.getString("entry") ?: UUID.randomUUID().toString())
        return true
    }
}

/** A real saved-state owner for a destination, retained by AppViewModel across rotation. */
class DestinationOwner(restored: Bundle?) : ViewModelStoreOwner, SavedStateRegistryOwner,
    LifecycleOwner, HasDefaultViewModelProviderFactory {
    override val viewModelStore = ViewModelStore()
    private val registry = LifecycleRegistry(this)
    private val controller = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = controller.savedStateRegistry
    override val defaultViewModelProviderFactory = ViewModelProvider.NewInstanceFactory()
    override val defaultViewModelCreationExtras: CreationExtras get() = MutableCreationExtras().apply {
        set(SAVED_STATE_REGISTRY_OWNER_KEY, this@DestinationOwner)
        set(VIEW_MODEL_STORE_OWNER_KEY, this@DestinationOwner)
    }

    init {
        controller.performAttach()
        enableSavedStateHandles()
        controller.performRestore(restored)
        registry.currentState = Lifecycle.State.CREATED
    }

    fun save(): Bundle = Bundle().also(controller::performSave)

    fun destroy() {
        registry.currentState = Lifecycle.State.DESTROYED
        viewModelStore.clear()
    }
}

fun interface ScreenFactoryProvider {
    fun factory(context: SessionContext?, navigation: NavigationState): ViewModelProvider.Factory
}
