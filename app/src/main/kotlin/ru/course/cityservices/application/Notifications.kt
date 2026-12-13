package ru.course.cityservices.application

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import ru.course.cityservices.domain.NotificationItem
import ru.course.cityservices.domain.RequestStatusChange

data class NotificationSnapshot(val context: SessionContext?, val items: List<NotificationItem>)

interface NotificationStore {
    val state: StateFlow<NotificationSnapshot>
    fun markRead(context: SessionContext, notificationId: Long): Boolean
}
interface NotificationPublisher {
    fun addChanges(context: SessionContext, changes: List<RequestStatusChange>): Boolean
}
interface NotificationSessionControl { fun activate(context: SessionContext?) }

class InMemoryNotificationStore : NotificationStore, NotificationPublisher, NotificationSessionControl {
    private val mutable = MutableStateFlow(NotificationSnapshot(null, emptyList()))
    override val state = mutable.asStateFlow()
    private var nextId = 1L

    @Synchronized override fun activate(context: SessionContext?) {
        if (mutable.value.context != context) mutable.value = NotificationSnapshot(context, emptyList())
    }

    @Synchronized override fun markRead(context: SessionContext, notificationId: Long): Boolean {
        val old = mutable.value
        if (old.context != context || old.items.none { it.id == notificationId }) return false
        mutable.value = old.copy(items = old.items.map { if (it.id == notificationId) it.copy(isRead = true) else it })
        return true
    }

    @Synchronized override fun addChanges(context: SessionContext, changes: List<RequestStatusChange>): Boolean {
        val old = mutable.value
        if (old.context != context || changes.any { it.userId != context.user.id }) return false
        val added = changes.map { change ->
            NotificationItem(nextId++, change.localId, change.serverId, change.userId,
                change.from, change.to, change.observedAt)
        }
        mutable.value = old.copy(items = added.reversed() + old.items)
        return true
    }
}
