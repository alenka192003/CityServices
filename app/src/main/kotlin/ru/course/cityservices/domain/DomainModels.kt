package ru.course.cityservices.domain

import kotlin.time.Instant

data class User(val id: Long, val username: String, val displayName: String)

data class Service(val id: Long, val title: String, val description: String, val category: String)

sealed interface RequestStatus {
    enum class Known : RequestStatus { CREATED, ACCEPTED, IN_PROGRESS, DONE }
    data class Unknown(val wireValue: String) : RequestStatus
}

object StatusRules {
    fun next(status: RequestStatus.Known): RequestStatus.Known? = when (status) {
        RequestStatus.Known.CREATED -> RequestStatus.Known.ACCEPTED
        RequestStatus.Known.ACCEPTED -> RequestStatus.Known.IN_PROGRESS
        RequestStatus.Known.IN_PROGRESS -> RequestStatus.Known.DONE
        RequestStatus.Known.DONE -> null
    }
}

enum class DeliveryState { UNCONFIRMED, CONFIRMED, LEGACY_UNVERIFIED }

data class ServiceRequest(
    val localId: String,
    val serverId: Long?,
    val userId: Long,
    val serviceId: Long,
    val comment: String,
    val address: String,
    val createdAt: Instant,
    val status: RequestStatus?,
    val delivery: DeliveryState,
) {
    init {
        require(localId.isNotBlank() && userId > 0 && serviceId > 0)
        when (delivery) {
            DeliveryState.CONFIRMED -> require(serverId != null && serverId > 0 && status != null)
            DeliveryState.UNCONFIRMED -> require(serverId == null && status == null)
            DeliveryState.LEGACY_UNVERIFIED -> require(serverId == null)
        }
    }

    fun matches(serviceId: Long, comment: String, address: String): Boolean =
        this.serviceId == serviceId && this.comment == comment && this.address == address
}

data class RequestStatusChange(
    val localId: String, val serverId: Long, val userId: Long,
    val from: RequestStatus.Known, val to: RequestStatus.Known, val observedAt: Instant,
)

data class NotificationItem(
    val id: Long, val requestLocalId: String, val requestServerId: Long, val userId: Long,
    val from: RequestStatus.Known, val to: RequestStatus.Known,
    val createdAt: Instant, val isRead: Boolean = false,
)
