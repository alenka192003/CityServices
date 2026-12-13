package ru.course.cityservices.ui

import android.os.Bundle
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.util.UUID
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import ru.course.cityservices.application.AppError
import ru.course.cityservices.application.AuthService
import ru.course.cityservices.application.CatalogService
import ru.course.cityservices.application.CreateRequestCommand
import ru.course.cityservices.application.NotificationSessionControl
import ru.course.cityservices.application.NotificationStore
import ru.course.cityservices.application.OperationResult
import ru.course.cityservices.application.RequestService
import ru.course.cityservices.application.SessionContext
import ru.course.cityservices.application.SessionState
import ru.course.cityservices.application.SubmissionOutcome
import ru.course.cityservices.domain.DeliveryState
import ru.course.cityservices.domain.FieldIssue
import ru.course.cityservices.domain.NotificationItem
import ru.course.cityservices.domain.RequestStatus
import ru.course.cityservices.domain.Service
import ru.course.cityservices.domain.ServiceRequest
import ru.course.cityservices.support.EventTracker
import ru.course.cityservices.support.record

sealed interface LoadState<out T> {
    data object Loading : LoadState<Nothing>
    data class Ready<T>(val data: T, val isRefreshing: Boolean = false, val error: AppError? = null) : LoadState<T>
    data class Failed(val error: AppError) : LoadState<Nothing>
}

data class AppUiState(
    val session: SessionState = SessionState.Restoring,
    val navigation: NavigationState = NavigationState(Route.Login),
    val isLoggingOut: Boolean = false, val logoutError: AppError? = null,
)

class AppViewModel(
    private val auth: AuthService, private val catalog: CatalogService,
    private val notifications: NotificationSessionControl,
    private val refresh: RequestRefreshCoordinator, private val saved: SavedStateHandle,
) : ViewModel() {
    private val navigation = NavigationController()
    private val mutable = MutableStateFlow(AppUiState())
    val state = mutable.asStateFlow()
    private var foreground = false
    private var previous: SessionContext? = null
    private var allowRestore = true
    private val restoredNavigation: Bundle? = saved["navigation"]
    private val restoredScreen: Bundle? = saved["screen"]
    private var owner = DestinationOwner(null)
    val destinationOwner get() = owner

    init {
        saved.setSavedStateProvider("screen") { owner.save() }
        viewModelScope.launch {
            auth.state.collect { value ->
                if (value == SessionState.Restoring || value is SessionState.Unavailable) {
                    mutable.value = mutable.value.copy(session = value)
                    return@collect
                }
                val context = (value as? SessionState.Active)?.context
                if (context != previous) {
                    refresh.stop()
                    previous?.let(catalog::clearCache)
                    notifications.activate(context)
                    navigation.setSession(context)
                    val nav = restoredNavigation
                    val restored = context != null && allowRestore && nav != null && navigation.restore(nav, context)
                    replaceOwner(if (restored) restoredScreen else null)
                    allowRestore = false
                    previous = context
                }
                if (value == SessionState.Anonymous) {
                    if (allowRestore && restoredNavigation?.getString("route") == "login" &&
                        restoredNavigation.getLong("user", -1) == -1L) replaceOwner(restoredScreen)
                    allowRestore = false
                    saved.remove<Bundle>("screen")
                }
                mutable.value = mutable.value.copy(session = value, navigation = navigation.state.value)
                saveNavigation()
                refresh.updateConditions(context, foreground && !mutable.value.isLoggingOut)
            }
        }
        viewModelScope.launch { auth.restore() }
    }

    fun retryRestore() { viewModelScope.launch { auth.restore() } }
    fun setForeground(value: Boolean) {
        foreground = value
        refresh.updateConditions(auth.current(), value && !state.value.isLoggingOut)
    }

    fun open(origin: ScreenOrigin, target: Route) {
        if (!auth.isCurrent(origin.context) || state.value.isLoggingOut) return
        if (navigation.open(origin, target)) changedDestination()
    }

    fun apply(command: NavigationCommand) {
        if (auth.isCurrent(command.origin.context) && navigation.apply(command)) changedDestination()
    }

    fun back(): Boolean {
        if (state.value.isLoggingOut) return true
        if (!navigation.back()) return false
        changedDestination()
        return true
    }

    fun logout() {
        if (state.value.isLoggingOut) return
        mutable.value = state.value.copy(isLoggingOut = true, logoutError = null)
        viewModelScope.launch {
            refresh.stop()
            val result = auth.logout()
            mutable.value = state.value.copy(isLoggingOut = false,
                logoutError = (result as? OperationResult.Failure)?.error)
            refresh.updateConditions(auth.current(), foreground)
        }
    }

    private fun changedDestination() {
        replaceOwner(null)
        mutable.value = state.value.copy(navigation = navigation.state.value)
        saveNavigation()
    }

    private fun replaceOwner(bundle: Bundle?) {
        owner.destroy()
        owner = DestinationOwner(bundle)
    }

    private fun saveNavigation() { saved["navigation"] = navigation.snapshot() }
    override fun onCleared() { refresh.updateConditions(null, false); owner.destroy() }
}

data class LoginUiState(
    val username: String = "", val password: String = "", val isSubmitting: Boolean = false,
    val issues: List<FieldIssue> = emptyList(), val error: AppError? = null,
)
class LoginViewModel(private val auth: AuthService, private val saved: SavedStateHandle) : ViewModel() {
    private val mutable = MutableStateFlow(LoginUiState(username = saved["username"] ?: ""))
    val state = mutable.asStateFlow()
    fun username(value: String) { saved["username"] = value; mutable.value = state.value.copy(username = value) }
    fun password(value: String) { mutable.value = state.value.copy(password = value) }
    fun demo() { username("RUT"); password("RUT") }
    fun submit() {
        if (state.value.isSubmitting) return
        val input = state.value
        mutable.value = input.copy(isSubmitting = true, issues = emptyList(), error = null)
        viewModelScope.launch {
            val result = auth.login(input.username, input.password)
            val error = (result as? OperationResult.Failure)?.error
            mutable.value = state.value.copy(isSubmitting = false,
                issues = (error as? AppError.Validation)?.issues ?: emptyList(), error = error)
        }
    }
}

data class ServicesUiState(
    val catalog: LoadState<List<Service>> = LoadState.Loading,
    val displayName: String = "", val unreadCount: Int = 0,
)
class ServicesViewModel(
    private val context: SessionContext, private val catalog: CatalogService,
    notifications: NotificationStore, private val tracker: EventTracker,
) : ViewModel() {
    private val content = MutableStateFlow<LoadState<List<Service>>>(LoadState.Loading)
    val state = combine(content, notifications.state) { data, notes ->
        ServicesUiState(data, context.user.displayName,
            if (notes.context == context) notes.items.count { !it.isRead } else 0)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ServicesUiState(displayName = context.user.displayName))
    private var loading = false
    init { load() }
    fun opened(serviceId: Long) { tracker.record("service_opened", mapOf("id" to serviceId.toString())) }
    fun load() {
        if (loading) return
        loading = true
        val old = (content.value as? LoadState.Ready)?.data
        content.value = old?.let { LoadState.Ready(it, true) } ?: LoadState.Loading
        viewModelScope.launch {
            content.value = when (val result = catalog.load(context)) {
                is OperationResult.Success -> LoadState.Ready(result.value)
                is OperationResult.Failure -> old?.let { LoadState.Ready(it, false, result.error) }
                    ?: LoadState.Failed(result.error)
            }
            loading = false
        }
    }
}

sealed interface SubmissionUiState {
    data object Idle : SubmissionUiState
    data object Restoring : SubmissionUiState
    data class RestoreFailed(val error: AppError) : SubmissionUiState
    data object Sending : SubmissionUiState
    data class Completed(val outcome: SubmissionOutcome) : SubmissionUiState
    data class Failed(val error: AppError) : SubmissionUiState
}
data class ServiceDetailUiState(
    val service: LoadState<Service> = LoadState.Loading, val comment: String = "", val address: String = "",
    val submission: SubmissionUiState = SubmissionUiState.Idle,
    val pendingNavigation: NavigationCommand? = null,
)
class ServiceDetailViewModel(
    private val origin: ScreenOrigin, private val serviceId: Long,
    private val catalog: CatalogService, private val requests: RequestService,
    private val saved: SavedStateHandle,
) : ViewModel() {
    private val restored = saved.contains("localId")
    private val localId: String = saved.get<String>("localId") ?: UUID.randomUUID().toString().also { saved["localId"] = it }
    private val mutable = MutableStateFlow(ServiceDetailUiState(
        comment = saved["comment"] ?: "", address = saved["address"] ?: "",
        submission = if (restored) SubmissionUiState.Restoring else SubmissionUiState.Idle))
    val state = mutable.asStateFlow()
    init { load(); if (restored) restoreSubmission() }
    fun comment(value: String) { saved["comment"] = value; mutable.value = state.value.copy(comment = value) }
    fun address(value: String) { saved["address"] = value; mutable.value = state.value.copy(address = value) }
    fun load() { viewModelScope.launch {
        val result = catalog.getById(origin.context, serviceId)
        mutable.value = state.value.copy(service = when (result) {
            is OperationResult.Success -> LoadState.Ready(result.value)
            is OperationResult.Failure -> LoadState.Failed(result.error)
        })
    } }
    fun restoreSubmission() { viewModelScope.launch {
        mutable.value = state.value.copy(submission = SubmissionUiState.Restoring)
        val restoredState = when (val result = requests.getRequest(origin.context, localId)) {
            is OperationResult.Success -> SubmissionUiState.Completed(
                if (result.value.delivery == DeliveryState.CONFIRMED) SubmissionOutcome.StoredConfirmed(result.value)
                else SubmissionOutcome.StoredUnconfirmed(result.value))
            is OperationResult.Failure -> if (result.error == AppError.NotFound) SubmissionUiState.Idle
                else SubmissionUiState.RestoreFailed(result.error)
        }
        mutable.value = state.value.copy(submission = restoredState)
    } }
    fun submit() {
        val value = state.value
        if (value.service !is LoadState.Ready || value.submission !is SubmissionUiState.Idle &&
            value.submission !is SubmissionUiState.Failed) return
        mutable.value = value.copy(submission = SubmissionUiState.Sending)
        viewModelScope.launch {
            when (val result = requests.create(origin.context,
                CreateRequestCommand(localId, serviceId, value.comment, value.address))) {
                is OperationResult.Failure -> mutable.value = state.value.copy(submission = SubmissionUiState.Failed(result.error))
                is OperationResult.Success -> mutable.value = state.value.copy(
                    submission = SubmissionUiState.Completed(result.value),
                    pendingNavigation = if (result.value is SubmissionOutcome.StoredConfirmed)
                        NavigationCommand("created:$localId", origin, Route.Requests) else null)
            }
        }
    }
    fun acknowledge(actionId: String) {
        if (state.value.pendingNavigation?.actionId == actionId) mutable.value = state.value.copy(pendingNavigation = null)
    }
}

data class RequestsUiState(
    val requests: LoadState<List<ServiceRequest>> = LoadState.Loading,
    val filter: RequestStatus.Known? = null,
)
class RequestsViewModel(
    private val context: SessionContext, private val requests: RequestService,
    refresh: RequestRefreshStatus, private val saved: SavedStateHandle,
) : ViewModel() {
    private val records = MutableStateFlow<OperationResult<List<ServiceRequest>>?>(null)
    private val filter = MutableStateFlow(saved.get<String>("filter")?.let {
        RequestStatus.Known.entries.firstOrNull { value -> value.name == it }
    })
    val state = combine(records, filter, refresh.state) { data, selected, status ->
        val content = when (data) {
            null -> LoadState.Loading
            is OperationResult.Failure -> LoadState.Failed(data.error)
            is OperationResult.Success -> LoadState.Ready(data.value.filter {
                selected == null || it.delivery == DeliveryState.CONFIRMED && it.status == selected
            }.sortedWith(compareByDescending<ServiceRequest> { it.createdAt }.thenBy { it.localId }),
                status.context == context && status.isRefreshing, status.lastError.takeIf { status.context == context })
        }
        RequestsUiState(content, selected)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, RequestsUiState())
    init {
        viewModelScope.launch { requests.observeRequests(context).collect { records.value = it } }
        refresh()
    }
    fun select(value: RequestStatus.Known?) { filter.value = value; saved["filter"] = value?.name }
    fun refresh() { viewModelScope.launch { requests.refresh(context) } }
}

class NotificationsViewModel(
    private val context: SessionContext, private val notes: NotificationStore,
) : ViewModel() {
    val state = notes.state.combine(MutableStateFlow(context)) { value, ctx ->
        if (value.context == ctx) value.items else emptyList<NotificationItem>()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    fun markRead(id: Long) { notes.markRead(context, id) }
}
