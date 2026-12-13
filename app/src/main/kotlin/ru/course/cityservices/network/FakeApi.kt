package ru.course.cityservices.network

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ru.course.cityservices.domain.RequestStatus
import ru.course.cityservices.domain.StatusRules
import ru.course.cityservices.support.ApiDelaySettings
import ru.course.cityservices.support.TimeSource
import kotlin.random.Random
import kotlin.time.Duration.Companion.days

enum class ApiOperation { LOGIN, CATALOG, REQUESTS, CREATE }

fun interface FailurePlan {
    fun failure(operation: ApiOperation, invocation: Int): ApiFailureCode?

    companion object {
        val None = FailurePlan { _, _ -> null }
        val Demo = FailurePlan { op, n ->
            when {
                op == ApiOperation.CREATE && n % 5 == 0 -> ApiFailureCode.TIMEOUT
                op == ApiOperation.CATALOG && n % 7 == 0 -> ApiFailureCode.UNAVAILABLE
                op == ApiOperation.LOGIN && n % 11 == 0 -> ApiFailureCode.UNAVAILABLE
                op == ApiOperation.REQUESTS && n % 13 == 0 -> ApiFailureCode.UNAVAILABLE
                else -> null
            }
        }
    }
}

class FakeApi(
    private val store: FakeServerStore,
    private val delays: ApiDelaySettings = ApiDelaySettings(),
    private val failures: FailurePlan = FailurePlan.Demo,
    private val clock: TimeSource = TimeSource.System,
    private val advance: () -> Boolean = { Random.nextFloat() < 0.35f },
) : CityApi {
    private val mutex = Mutex()
    private val calls = mutableMapOf<ApiOperation, Int>()
    private var snapshot: FakeServerSnapshot? = null

    override suspend fun login(username: String, password: String): ApiResult<UserDto> {
        delay(delays.login)
        return mutex.withLock {
            fault(ApiOperation.LOGIN)?.let { return@withLock ApiResult.Failure(it) }
            if (username.trim() == "RUT" && password == "RUT") {
                ApiResult.Success(UserDto(1, "RUT", "RUT MIIT"))
            } else ApiResult.Failure(ApiFailureCode.INVALID_CREDENTIALS)
        }
    }

    override suspend fun getServices(): ApiResult<List<ServiceDto>> {
        delay(delays.catalog)
        return mutex.withLock {
            fault(ApiOperation.CATALOG)?.let { return@withLock ApiResult.Failure(it) }
            ApiResult.Success(services)
        }
    }

    override suspend fun getRequests(userId: Long): ApiResult<List<RequestDto>> {
        delay(delays.requests)
        return mutex.withLock {
            fault(ApiOperation.REQUESTS)?.let { return@withLock ApiResult.Failure(it) }
            when (val loaded = state()) {
                is ApiResult.Failure -> loaded
                is ApiResult.Success -> {
                    val changed = loaded.value.copy(requests = loaded.value.requests.map { row ->
                        val status = statusFromWire(row.status) as? RequestStatus.Known
                        val next = status?.let(StatusRules::next)
                        if (row.userId == userId && next != null && advance()) row.copy(status = statusToWire(next))
                        else row
                    })
                    when (val saved = commit(changed)) {
                        is ApiResult.Failure -> saved
                        is ApiResult.Success -> ApiResult.Success(changed.requests.filter { it.userId == userId })
                    }
                }
            }
        }
    }

    override suspend fun createRequest(
        userId: Long, serviceId: Long, comment: String, address: String,
    ): ApiResult<RequestDto> {
        delay(delays.create)
        return mutex.withLock {
            if (userId <= 0 || services.none { it.id == serviceId }) {
                return@withLock ApiResult.Failure(ApiFailureCode.REJECTED)
            }
            val failure = fault(ApiOperation.CREATE)
            if (failure != null && failure != ApiFailureCode.TIMEOUT && failure != ApiFailureCode.INVALID_RESPONSE) {
                return@withLock ApiResult.Failure(failure)
            }
            when (val loaded = state()) {
                is ApiResult.Failure -> loaded
                is ApiResult.Success -> {
                    val row = RequestDto(loaded.value.nextRequestId, userId, serviceId,
                        "Создана", comment, address, clock.now().toEpochMilliseconds())
                    when (val saved = commit(loaded.value.copy(
                        nextRequestId = row.id + 1, requests = loaded.value.requests + row))) {
                        is ApiResult.Failure -> saved
                        is ApiResult.Success -> if (failure != null) ApiResult.Failure(failure) else ApiResult.Success(row)
                    }
                }
            }
        }
    }

    private fun fault(operation: ApiOperation): ApiFailureCode? {
        val count = calls.getOrDefault(operation, 0) + 1
        calls[operation] = count
        return failures.failure(operation, count)
    }

    private suspend fun state(): ApiResult<FakeServerSnapshot> {
        snapshot?.let { return ApiResult.Success(it) }
        return when (val loaded = store.load()) {
            is ApiResult.Failure -> loaded
            is ApiResult.Success -> {
                val value = loaded.value
                if (value != null) {
                    if (!value.isValid()) ApiResult.Failure(ApiFailureCode.INVALID_RESPONSE)
                    else { snapshot = value; ApiResult.Success(value) }
                } else {
                    val now = clock.now()
                    val seed = FakeServerSnapshot(nextRequestId = 100_005, requests = listOf(
                        RequestDto(100_001, 1, 1, "В работе", "Пункт у дома 12 не расчищен третий день.", "ул. Ленина, 12", (now - 3.days).toEpochMilliseconds()),
                        RequestDto(100_002, 1, 2, "Выполнена", "Фонарь у подъезда не горит с пятницы.", "ул. Ленина, 12", (now - 6.days).toEpochMilliseconds()),
                        RequestDto(100_003, 1, 4, "Принята", "Контейнер во дворе переполнен.", "пр. Мира, 4", (now - 1.days).toEpochMilliseconds()),
                        RequestDto(100_004, 2, 3, "Создана", "Яма на выезде со двора, примерно 40 см.", "ул. Садовая, 3", (now - 5.days).toEpochMilliseconds()),
                    ))
                    when (val saved = commit(seed)) {
                        is ApiResult.Failure -> saved
                        is ApiResult.Success -> ApiResult.Success(seed)
                    }
                }
            }
        }
    }

    private suspend fun commit(value: FakeServerSnapshot): ApiResult<Unit> {
        return when (val result = store.save(value)) {
            is ApiResult.Success -> { snapshot = value; result }
            is ApiResult.Failure -> { snapshot = null; result }
        }
    }

    private val services = listOf(
        ServiceDto(1, "Уборка снега", "Сообщить о необходимости расчистки снега.", "Дороги"),
        ServiceDto(2, "Освещение", "Сообщить о неисправном уличном фонаре.", "Дворы"),
        ServiceDto(3, "Дорожное покрытие", "Сообщить о ямах и повреждениях дороги.", "Дороги"),
        ServiceDto(4, "Вывоз мусора", "Сообщить о переполненном контейнере.", "Дворы"),
        ServiceDto(5, "Водоснабжение", "Сообщить об утечке или отключении воды.", "Коммуникации"),
        ServiceDto(6, "Благоустройство", "Предложить улучшение двора или парка.", "Дворы"),
        ServiceDto(7, "Парковки", "Сообщить о нарушении правил парковки или разметки.", "Транспорт"),
        ServiceDto(8, "Зелёные насаждения", "Сообщить о повреждённом дереве или клумбе.", "Дворы"),
    )
}
