package ru.course.cityservices

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import ru.course.cityservices.application.*
import ru.course.cityservices.domain.*
import ru.course.cityservices.network.*
import ru.course.cityservices.support.ApiDelaySettings
import ru.course.cityservices.support.EventTracker
import ru.course.cityservices.support.TimeSource
import kotlin.time.Duration
import kotlin.time.Instant

val testTime = Instant.fromEpochMilliseconds(1_000_000)
val testClock = TimeSource { testTime }
val noDelays = ApiDelaySettings(Duration.ZERO, Duration.ZERO, Duration.ZERO, Duration.ZERO)
val recorder = EventTracker { _, _ -> }

class MemoryServer : FakeServerStore {
    var value: FakeServerSnapshot? = null
    var fail = false
    override suspend fun load(): ApiResult<FakeServerSnapshot?> =
        if (fail) ApiResult.Failure(ApiFailureCode.UNAVAILABLE) else ApiResult.Success(value)
    override suspend fun save(snapshot: FakeServerSnapshot): ApiResult<Unit> {
        if (fail) return ApiResult.Failure(ApiFailureCode.UNAVAILABLE)
        value = snapshot
        return ApiResult.Success(Unit)
    }
}

class MemorySessions : SessionStore {
    var user: User? = null
    var failRead = false
    var failSave = false
    var failClear = false
    override suspend fun load(): OperationResult<User?> =
        if (failRead) OperationResult.Failure(AppError.Storage) else OperationResult.Success(user)
    override suspend fun save(user: User): OperationResult<Unit> {
        if (failSave) return OperationResult.Failure(AppError.Storage)
        this.user = user
        return OperationResult.Success(Unit)
    }
    override suspend fun clear(): OperationResult<Unit> {
        if (failClear) return OperationResult.Failure(AppError.Storage)
        user = null
        return OperationResult.Success(Unit)
    }
}

class MemoryRequests : RequestStore {
    val rows = MutableStateFlow<List<ServiceRequest>>(emptyList())
    var failInsert = false
    var failConfirm = false
    var failMerge = false
    var writes = 0
    override fun observeForUser(userId: Long) = rows.map {
        OperationResult.Success(it.filter { value -> value.userId == userId })
    }
    override suspend fun find(userId: Long, localId: String): OperationResult<ServiceRequest?> =
        OperationResult.Success(rows.value.firstOrNull { it.userId == userId && it.localId == localId })
    override suspend fun insertUnconfirmed(request: ServiceRequest): OperationResult<ServiceRequest> {
        if (failInsert) return OperationResult.Failure(AppError.Storage)
        writes++
        rows.value = rows.value + request
        return OperationResult.Success(request)
    }
    override suspend fun confirm(request: ServiceRequest): OperationResult<ServiceRequest> {
        if (failConfirm) return OperationResult.Failure(AppError.Storage)
        writes++
        rows.value = rows.value.map { if (it.localId == request.localId) request else it }
        return OperationResult.Success(request)
    }
    override suspend fun mergeServerRequests(userId: Long, requests: List<ServiceRequest>): OperationResult<List<RequestMergeEntry>> {
        if (failMerge) return OperationResult.Failure(AppError.Storage)
        val updated = rows.value.toMutableList()
        val entries = requests.map { row ->
            val old = updated.firstOrNull { it.userId == userId && it.serverId == row.serverId }
            val current = row.copy(localId = old?.localId ?: row.localId)
            updated.removeAll { it.localId == current.localId }
            updated.add(current)
            RequestMergeEntry(old, current)
        }
        writes++
        rows.value = updated
        return OperationResult.Success(entries)
    }
}

class StubApi : CityApi {
    var createCalls = 0
    var readCalls = 0
    var create: suspend () -> ApiResult<RequestDto> = {
        ApiResult.Success(RequestDto(50, 1, 1, "Создана", "Комментарий достаточной длины", "дом 1", testTime.toEpochMilliseconds()))
    }
    var read: suspend () -> ApiResult<List<RequestDto>> = { ApiResult.Success(emptyList()) }
    override suspend fun login(username: String, password: String): ApiResult<UserDto> = ApiResult.Success(UserDto(1, username, "Demo"))
    override suspend fun getServices(): ApiResult<List<ServiceDto>> = ApiResult.Success(listOf(ServiceDto(1, "Услуга", "Описание", "Категория")))
    override suspend fun createRequest(userId: Long, serviceId: Long, comment: String, address: String): ApiResult<RequestDto> {
        createCalls++
        return create()
    }
    override suspend fun getRequests(userId: Long): ApiResult<List<RequestDto>> { readCalls++; return read() }
}

suspend fun activeAuth(api: CityApi, store: MemorySessions = MemorySessions()): AuthService =
    AuthService(api, store, recorder).also { it.restore(); it.login("RUT", "RUT") }

fun command(id: String = "local-1") = CreateRequestCommand(id, 1, "Комментарий достаточной длины", "дом 1")
