package ru.course.cityservices.network

import ru.course.cityservices.domain.DeliveryState
import ru.course.cityservices.domain.RequestStatus
import ru.course.cityservices.domain.Service
import ru.course.cityservices.domain.ServiceRequest
import ru.course.cityservices.domain.User
import kotlin.time.Instant

enum class ApiFailureCode { INVALID_CREDENTIALS, UNAVAILABLE, TIMEOUT, REJECTED, INVALID_RESPONSE }

sealed interface ApiResult<out T> {
    data class Success<T>(val value: T) : ApiResult<T>
    data class Failure(val code: ApiFailureCode) : ApiResult<Nothing>
}

data class UserDto(val id: Long, val username: String, val displayName: String)
data class ServiceDto(val id: Long, val title: String, val description: String, val category: String)
data class RequestDto(
    val id: Long, val userId: Long, val serviceId: Long, val status: String,
    val comment: String, val address: String, val createdAtEpochMillis: Long,
)

interface CityApi {
    suspend fun login(username: String, password: String): ApiResult<UserDto>
    suspend fun getServices(): ApiResult<List<ServiceDto>>
    suspend fun getRequests(userId: Long): ApiResult<List<RequestDto>>
    suspend fun createRequest(
        userId: Long, serviceId: Long, comment: String, address: String,
    ): ApiResult<RequestDto>
}

fun UserDto.toModel(): User {
    require(id > 0 && username.isNotBlank() && displayName.isNotBlank())
    return User(id, username, displayName)
}

fun ServiceDto.toModel(): Service {
    require(id > 0 && title.isNotBlank())
    return Service(id, title, description, category)
}

fun statusFromWire(value: String): RequestStatus = when (value) {
    "Создана" -> RequestStatus.Known.CREATED
    "Принята" -> RequestStatus.Known.ACCEPTED
    "В работе" -> RequestStatus.Known.IN_PROGRESS
    "Выполнена" -> RequestStatus.Known.DONE
    else -> RequestStatus.Unknown(value)
}

fun statusToWire(status: RequestStatus): String = when (status) {
    RequestStatus.Known.CREATED -> "Создана"
    RequestStatus.Known.ACCEPTED -> "Принята"
    RequestStatus.Known.IN_PROGRESS -> "В работе"
    RequestStatus.Known.DONE -> "Выполнена"
    is RequestStatus.Unknown -> status.wireValue
}

fun RequestDto.toModel(localId: String = "server:$userId:$id"): ServiceRequest {
    require(id > 0 && userId > 0 && serviceId > 0 && status.isNotBlank())
    return ServiceRequest(localId, id, userId, serviceId, comment, address,
        Instant.fromEpochMilliseconds(createdAtEpochMillis), statusFromWire(status), DeliveryState.CONFIRMED)
}
