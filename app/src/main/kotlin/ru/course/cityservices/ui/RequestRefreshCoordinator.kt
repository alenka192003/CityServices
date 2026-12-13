package ru.course.cityservices.ui

import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ru.course.cityservices.application.AppError
import ru.course.cityservices.application.RequestService
import ru.course.cityservices.application.SessionContext
import ru.course.cityservices.support.RefreshSettings

data class RefreshUiState(
    val context: SessionContext? = null, val isPolling: Boolean = false,
    val isRefreshing: Boolean = false, val lastError: AppError? = null,
)
interface RequestRefreshStatus { val state: StateFlow<RefreshUiState> }

class RequestRefreshCoordinator(
    private val service: RequestService, private val scope: CoroutineScope,
    private val settings: RefreshSettings = RefreshSettings(),
) : RequestRefreshStatus {
    private val gate = Mutex()
    private val revision = AtomicLong()
    private val pollingContext = MutableStateFlow<SessionContext?>(null)
    private var job: Job? = null
    override val state = combine(pollingContext, service.refreshState) { polling, refresh ->
        val context = polling ?: refresh.context
        val relevant = context == refresh.context
        RefreshUiState(context, polling != null, relevant && refresh.isRefreshing,
            refresh.lastError.takeIf { relevant })
    }.stateIn(scope, SharingStarted.Eagerly, RefreshUiState())

    fun updateConditions(context: SessionContext?, foreground: Boolean) {
        val ticket = revision.incrementAndGet()
        scope.launch { change(ticket, context.takeIf { foreground }) }
    }

    suspend fun stop() { change(revision.incrementAndGet(), null) }

    private suspend fun change(ticket: Long, context: SessionContext?) = gate.withLock {
        if (ticket != revision.get()) return@withLock
        if (pollingContext.value == context && (context == null || job?.isActive == true)) return@withLock
        job?.cancelAndJoin()
        job = null
        pollingContext.value = context
        if (context != null) job = scope.launch {
            while (isActive) {
                delay(settings.interval)
                service.refresh(context)
            }
        }
    }
}
