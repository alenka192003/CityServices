package ru.course.cityservices.storage

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import ru.course.cityservices.domain.DeliveryState
import ru.course.cityservices.domain.RequestStatus
import ru.course.cityservices.domain.ServiceRequest
import kotlin.time.Instant

@Entity(tableName = "requests", indices = [Index("userId"), Index(value = ["userId", "serverId"], unique = true)])
data class RequestEntity(
    @PrimaryKey val localId: String,
    val serverId: Long?,
    val userId: Long,
    val serviceId: Long,
    val comment: String,
    val address: String,
    val createdAt: Instant,
    val statusValue: String?,
    val deliveryCode: String,
    val legacyId: Long? = null,
)

fun RequestEntity.toModel(): ServiceRequest {
    val status = statusValue?.let {
        when {
            it.startsWith("K:") -> RequestStatus.Known.valueOf(it.removePrefix("K:"))
            it.startsWith("U:") -> RequestStatus.Unknown(it.removePrefix("U:"))
            else -> throw IllegalArgumentException("Invalid persisted status")
        }
    }
    return ServiceRequest(localId, serverId, userId, serviceId, comment, address, createdAt,
        status, DeliveryState.valueOf(deliveryCode))
}

fun ServiceRequest.toEntity(legacyId: Long? = null): RequestEntity = RequestEntity(
    localId, serverId, userId, serviceId, comment, address, createdAt,
    when (val value = status) {
        is RequestStatus.Known -> "K:${value.name}"
        is RequestStatus.Unknown -> "U:${value.wireValue}"
        null -> null
    }, delivery.name, legacyId,
)
