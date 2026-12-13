package ru.course.cityservices.application

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test
import ru.course.cityservices.domain.RequestStatus
import ru.course.cityservices.domain.RequestStatusChange
import ru.course.cityservices.domain.User
import ru.course.cityservices.testTime

class NotificationsTest {
    private val context = SessionContext(User(1,"RUT","Demo"),1)
    private fun change(id: String) = RequestStatusChange(id,1,1,
        RequestStatus.Known.CREATED, RequestStatus.Known.ACCEPTED, testTime)

    @Test fun `read replaces immutable item and stale session cannot change new list`() {
        val store = InMemoryNotificationStore()
        store.activate(context); store.addChanges(context,listOf(change("a")))
        val before = store.state.value
        val id = before.items.single().id
        store.markRead(context,id); store.markRead(context,id)
        assertFalse(before.items.single().isRead)
        assertEquals(0,store.state.value.items.count { !it.isRead })
        val next = context.copy(generation=2)
        store.activate(next)
        assertFalse(store.markRead(context,id))
        assertFalse(store.addChanges(context,listOf(change("late"))))
        assertTrue(store.state.value.items.isEmpty())
    }

    @Test fun `concurrent read and insertion preserve both changes`() {
        val store = InMemoryNotificationStore()
        store.activate(context); store.addChanges(context,listOf(change("a")))
        val id = store.state.value.items.single().id
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val read = pool.submit { start.await(); store.markRead(context,id) }
            val add = pool.submit { start.await(); store.addChanges(context,listOf(change("b"))) }
            start.countDown()
            read.get(5,TimeUnit.SECONDS); add.get(5,TimeUnit.SECONDS)
            assertEquals(2,store.state.value.items.size)
            assertTrue(store.state.value.items.single { it.id==id }.isRead)
            assertEquals(1,store.state.value.items.count { !it.isRead })
        } finally { pool.shutdownNow() }
    }
}
