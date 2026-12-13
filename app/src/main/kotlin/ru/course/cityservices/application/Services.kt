package ru.course.cityservices.application

import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import ru.course.cityservices.domain.DeliveryState
import ru.course.cityservices.domain.FieldIssue
import ru.course.cityservices.domain.InputField
import ru.course.cityservices.domain.RequestStatus
import ru.course.cityservices.domain.RequestStatusChange
import ru.course.cityservices.domain.RequestValidator
import ru.course.cityservices.domain.Service
import ru.course.cityservices.domain.ServiceRequest
import ru.course.cityservices.domain.User
import ru.course.cityservices.network.ApiFailureCode
import ru.course.cityservices.network.ApiResult
import ru.course.cityservices.network.CityApi
import ru.course.cityservices.network.toModel
import ru.course.cityservices.support.EventTracker
import ru.course.cityservices.support.TimeSource
import ru.course.cityservices.support.record

fun ApiFailureCode.toAppError(): AppError = when (this) {
    ApiFailureCode.INVALID_CREDENTIALS -> AppError.InvalidCredentials
    ApiFailureCode.UNAVAILABLE -> AppError.NetworkUnavailable
    ApiFailureCode.TIMEOUT -> AppError.Timeout
    ApiFailureCode.REJECTED -> AppError.Rejected
    ApiFailureCode.INVALID_RESPONSE -> AppError.InvalidData
}

class AuthService(
    private val api: CityApi, private val store: SessionStore, private val tracker: EventTracker,
) : SessionAccess {
    private val mutex = Mutex()
    private var generation = 0L
    private val mutable = MutableStateFlow<SessionState>(SessionState.Restoring)
    override val state = mutable.asStateFlow()
    override fun current(): SessionContext? = (state.value as? SessionState.Active)?.context

    suspend fun restore(): OperationResult<User?> = mutex.withLock {
        when (val value = state.value) {
            is SessionState.Active -> return@withLock OperationResult.Success(value.context.user)
            SessionState.Anonymous -> return@withLock OperationResult.Success(null)
            else -> Unit
        }
        when (val loaded = store.load()) {
            is OperationResult.Failure -> {
                mutable.value = SessionState.Unavailable(loaded.error)
                loaded
            }
            is OperationResult.Success -> {
                mutable.value = loaded.value?.let { SessionState.Active(SessionContext(it, ++generation)) }
                    ?: SessionState.Anonymous
                loaded
            }
        }
    }

    suspend fun login(username: String, password: String): OperationResult<User> {
        val issues = buildList {
            if (username.isBlank()) add(FieldIssue.Missing(InputField.USERNAME))
            if (password.isBlank()) add(FieldIssue.Missing(InputField.PASSWORD))
        }
        if (issues.isNotEmpty()) return OperationResult.Failure(AppError.Validation(issues))
        val epoch = mutex.withLock {
            if (state.value != SessionState.Anonymous) return OperationResult.Failure(AppError.Conflict)
            generation
        }
        val response = api.login(username, password)
        if (response is ApiResult.Failure) {
            tracker.record("login_failed")
            return OperationResult.Failure(response.code.toAppError())
        }
        val user = try { (response as ApiResult.Success).value.toModel() }
        catch (_: IllegalArgumentException) { return OperationResult.Failure(AppError.InvalidData) }
        return mutex.withLock {
            if (generation != epoch || state.value != SessionState.Anonymous) {
                return@withLock OperationResult.Failure(AppError.SessionChanged)
            }
            withContext(NonCancellable) {
                when (val saved = store.save(user)) {
                    is OperationResult.Failure -> saved
                    is OperationResult.Success -> {
                        mutable.value = SessionState.Active(SessionContext(user, ++generation))
                        tracker.record("login_success")
                        OperationResult.Success(user)
                    }
                }
            }
        }
    }

    suspend fun logout(): OperationResult<Unit> = mutex.withLock {
        withContext(NonCancellable) {
            when (val result = store.clear()) {
                is OperationResult.Failure -> result
                is OperationResult.Success -> {
                    generation++
                    mutable.value = SessionState.Anonymous
                    tracker.record("logout")
                    result
                }
            }
        }
    }

    override suspend fun <T> withCurrent(
        context: SessionContext, operation: suspend () -> OperationResult<T>,
    ): OperationResult<T> = mutex.withLock {
        if (!isCurrent(context)) OperationResult.Failure(AppError.SessionChanged)
        else operation()
    }
}

class CatalogService(
    private val api: CityApi, private val session: SessionAccess, private val tracker: EventTracker,
) {
    private data class Cache(val context: SessionContext, val services: List<Service>)
    private val cache = AtomicReference<Cache?>(null)

    suspend fun load(context: SessionContext): OperationResult<List<Service>> {
        if (!session.isCurrent(context)) return OperationResult.Failure(AppError.SessionChanged)
        return when (val loaded = api.getServices()) {
            is ApiResult.Failure -> OperationResult.Failure(loaded.code.toAppError())
            is ApiResult.Success -> {
                val values = try { loaded.value.map { it.toModel() } }
                catch (_: IllegalArgumentException) { return OperationResult.Failure(AppError.InvalidData) }
                if (values.map { it.id }.distinct().size != values.size) {
                    return OperationResult.Failure(AppError.InvalidData)
                }
                session.withCurrent(context) {
                    cache.set(Cache(context, values))
                    tracker.record("catalog_loaded", mapOf("count" to values.size.toString()))
                    OperationResult.Success(values)
                }
            }
        }
    }

    suspend fun getById(context: SessionContext, serviceId: Long): OperationResult<Service> {
        if (!session.isCurrent(context)) return OperationResult.Failure(AppError.SessionChanged)
        if (serviceId <= 0) return OperationResult.Failure(AppError.InvalidData)
        val existing = cache.get()?.takeIf { it.context == context }?.services
        val values = if (existing != null) existing else when (val result = load(context)) {
            is OperationResult.Failure -> return result
            is OperationResult.Success -> result.value
        }
        return values.firstOrNull { it.id == serviceId }?.let { OperationResult.Success(it) }
            ?: OperationResult.Failure(AppError.NotFound)
    }

    fun clearCache(context: SessionContext) {
        val old = cache.get()
        if (old?.context == context) cache.compareAndSet(old, null)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class RequestService(
    private val api: CityApi, private val store: RequestStore, private val session: SessionAccess,
    private val notifications: NotificationPublisher, private val tracker: EventTracker,
    private val clock: TimeSource = TimeSource.System,
) {
    private val operations = Mutex()
    private var attempt = 0L
    private val refreshMutable = MutableStateFlow(RequestRefreshState())
    val refreshState = refreshMutable.asStateFlow()

    fun observeRequests(context: SessionContext): Flow<OperationResult<List<ServiceRequest>>> =
        session.state.transformLatest { state ->
            if ((state as? SessionState.Active)?.context != context) {
                emit(OperationResult.Failure(AppError.SessionChanged))
            } else emitAll(store.observeForUser(context.user.id))
        }.transformWhile { value ->
            emit(value)
            !(value is OperationResult.Failure && value.error == AppError.SessionChanged)
        }

    suspend fun getRequest(context: SessionContext, localId: String): OperationResult<ServiceRequest> =
        session.withCurrent(context) {
            when (val found = store.find(context.user.id, localId)) {
                is OperationResult.Failure -> found
                is OperationResult.Success -> found.value?.let { OperationResult.Success(it) }
                    ?: OperationResult.Failure(AppError.NotFound)
            }
        }

    suspend fun create(
        context: SessionContext, command: CreateRequestCommand,
    ): OperationResult<SubmissionOutcome> = operations.withLock {
        if (!session.isCurrent(context)) return@withLock OperationResult.Failure(AppError.SessionChanged)
        val issues = RequestValidator.validate(command.comment, command.address)
        if (issues.isNotEmpty()) return@withLock OperationResult.Failure(AppError.Validation(issues))
        if (command.localId.isBlank() || command.serviceId <= 0) {
            return@withLock OperationResult.Failure(AppError.InvalidData)
        }
        val prepared = session.withCurrent(context) {
            when (val found = store.find(context.user.id, command.localId)) {
                is OperationResult.Failure -> found
                is OperationResult.Success -> {
                    val old = found.value
                    if (old != null) OperationResult.Success(old to false)
                    else when (val inserted = store.insertUnconfirmed(ServiceRequest(command.localId,
                        null, context.user.id, command.serviceId, command.comment, command.address,
                        clock.now(), null, DeliveryState.UNCONFIRMED))) {
                        is OperationResult.Failure -> inserted
                        is OperationResult.Success -> OperationResult.Success(inserted.value to true)
                    }
                }
            }
        }
        if (prepared is OperationResult.Failure) return@withLock prepared
        val (local, fresh) = (prepared as OperationResult.Success).value
        if (!local.matches(command.serviceId, command.comment, command.address)) {
            return@withLock OperationResult.Failure(AppError.Conflict)
        }
        if (!fresh) return@withLock OperationResult.Success(
            if (local.delivery == DeliveryState.CONFIRMED) SubmissionOutcome.StoredConfirmed(local)
            else SubmissionOutcome.StoredUnconfirmed(local))
        val response = api.createRequest(context.user.id, command.serviceId, command.comment, command.address)
        if (response is ApiResult.Failure) {
            return@withLock session.withCurrent(context) {
                OperationResult.Success(SubmissionOutcome.StoredUnconfirmed(local, response.code.toAppError()))
            }
        }
        val remote = try { (response as ApiResult.Success).value.toModel(local.localId) }
        catch (_: IllegalArgumentException) {
            return@withLock session.withCurrent(context) {
                OperationResult.Success(SubmissionOutcome.StoredUnconfirmed(local, AppError.InvalidData))
            }
        }
        if (remote.userId != context.user.id || !remote.matches(command.serviceId, command.comment, command.address)) {
            return@withLock session.withCurrent(context) {
                OperationResult.Success(SubmissionOutcome.StoredUnconfirmed(local, AppError.InvalidData))
            }
        }
        session.withCurrent(context) {
            // Finish the local commit without losing the known server response on UI cancellation.
            withContext(NonCancellable) {
                val saved = store.confirm(remote)
                val outcome = when (saved) {
                    is OperationResult.Failure -> SubmissionOutcome.ConfirmedNotCached(remote, saved.error)
                    is OperationResult.Success -> SubmissionOutcome.StoredConfirmed(saved.value)
                }
                tracker.record("request_created", mapOf("serviceId" to command.serviceId.toString()))
                OperationResult.Success(outcome)
            }
        }
    }

    suspend fun refresh(context: SessionContext): OperationResult<RefreshSummary> = operations.withLock {
        if (!session.isCurrent(context)) return@withLock OperationResult.Failure(AppError.SessionChanged)
        val id = ++attempt
        refreshMutable.value = RequestRefreshState(context, id, true)
        var error: AppError? = null
        try {
            val result = refreshOnce(context)
            error = (result as? OperationResult.Failure)?.error
            result
        } finally {
            if (refreshMutable.value.attempt == id) {
                refreshMutable.value = RequestRefreshState(context, id, false, error)
            }
        }
    }

    private suspend fun refreshOnce(context: SessionContext): OperationResult<RefreshSummary> {
        val response = api.getRequests(context.user.id)
        if (response is ApiResult.Failure) return OperationResult.Failure(response.code.toAppError())
        val values = try { (response as ApiResult.Success).value.map { it.toModel() } }
        catch (_: IllegalArgumentException) { return OperationResult.Failure(AppError.InvalidData) }
        if (values.any { it.userId != context.user.id } || values.map { it.serverId }.distinct().size != values.size) {
            return OperationResult.Failure(AppError.InvalidData)
        }
        return session.withCurrent(context) {
            withContext(NonCancellable) {
                when (val merged = store.mergeServerRequests(context.user.id, values)) {
                    is OperationResult.Failure -> merged
                    is OperationResult.Success -> {
                        val changes = merged.value.mapNotNull { entry ->
                            val old = entry.previous
                            val from = old?.status as? RequestStatus.Known
                            val to = entry.current.status as? RequestStatus.Known
                            if (old?.delivery == DeliveryState.CONFIRMED && from != null && to != null && from != to) {
                                RequestStatusChange(entry.current.localId, requireNotNull(entry.current.serverId),
                                    context.user.id, from, to, clock.now())
                            } else null
                        }
                        notifications.addChanges(context, changes)
                        if (changes.isNotEmpty()) tracker.record("request_status_changed")
                        OperationResult.Success(RefreshSummary(changes.size))
                    }
                }
            }
        }
    }
}
