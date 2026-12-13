package ru.course.cityservices.application

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import ru.course.cityservices.*
import ru.course.cityservices.domain.DeliveryState
import ru.course.cityservices.domain.RequestStatus
import ru.course.cityservices.network.ApiFailureCode
import ru.course.cityservices.network.ApiResult
import ru.course.cityservices.network.RequestDto
import ru.course.cityservices.network.toModel
import ru.course.cityservices.support.EventTracker

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ServicesTest {
    @Test fun `telemetry failure after commit does not create a second request`() = runTest {
        val api = StubApi(); val store = MemoryRequests(); val auth = activeAuth(api)
        val service = RequestService(api,store,auth,InMemoryNotificationStore(),
            EventTracker { _, _ -> error("telemetry outage") },testClock)
        val result = service.create(requireNotNull(auth.current()),command()) as OperationResult.Success
        assertTrue(result.value is SubmissionOutcome.StoredConfirmed)
        assertEquals(1,store.rows.value.size)
        assertEquals(DeliveryState.CONFIRMED,store.rows.value.single().delivery)
        assertEquals(1,api.createCalls)
    }

    @Test fun `cancellation clears refresh progress without reporting network failure`() = runTest {
        val reply = CompletableDeferred<ApiResult<List<RequestDto>>>()
        val api = StubApi().apply { read = { reply.await() } }
        val auth = activeAuth(api)
        val service = RequestService(api,MemoryRequests(),auth,InMemoryNotificationStore(),recorder,testClock)
        val ctx = requireNotNull(auth.current())
        val work = async { service.refresh(ctx) }
        runCurrent()
        assertTrue(service.refreshState.value.isRefreshing)
        work.cancelAndJoin()
        assertFalse(service.refreshState.value.isRefreshing)
        assertNull(service.refreshState.value.lastError)
        api.read = { ApiResult.Success(emptyList()) }
        assertTrue(service.refresh(ctx) is OperationResult.Success)
    }
    @Test fun `failed restore is not an anonymous session`() = runTest {
        val store = MemorySessions().apply { failRead = true }
        val auth = AuthService(StubApi(), store, recorder)
        auth.restore()
        assertEquals(SessionState.Unavailable(AppError.Storage), auth.state.value)
    }

    @Test fun `failed session write does not authenticate`() = runTest {
        val store = MemorySessions().apply { failSave = true }
        val auth = AuthService(StubApi(), store, recorder)
        auth.restore()
        assertEquals(OperationResult.Failure(AppError.Storage), auth.login("RUT", "RUT"))
        assertEquals(SessionState.Anonymous, auth.state.value)
    }

    @Test fun `failed logout preserves session and repeated restore preserves generation`() = runTest {
        val store = MemorySessions()
        val auth = activeAuth(StubApi(), store)
        val old = auth.current()
        auth.restore()
        assertEquals(old, auth.current())
        store.failClear = true
        assertEquals(OperationResult.Failure(AppError.Storage), auth.logout())
        assertEquals(old, auth.current())
        store.failClear = false
        auth.logout(); auth.login("RUT", "RUT")
        assertNotEquals(old, auth.current())
        assertEquals(OperationResult.Failure(AppError.SessionChanged), auth.withCurrent(requireNotNull(old)) {
            fail("stale local commit must not run"); OperationResult.Success(Unit)
        })
    }

    @Test fun `validation prevents api and local writes`() = runTest {
        val api = StubApi(); val store = MemoryRequests(); val auth = activeAuth(api)
        val service = RequestService(api, store, auth, InMemoryNotificationStore(), recorder, testClock)
        val result = service.create(requireNotNull(auth.current()), command().copy(address = " "))
        assertTrue(result is OperationResult.Failure && result.error is AppError.Validation)
        assertEquals(0, api.createCalls); assertEquals(0, store.writes)
    }

    @Test fun `same local command is sent only once and changed payload conflicts`() = runTest {
        val api = StubApi(); val store = MemoryRequests(); val auth = activeAuth(api)
        val service = RequestService(api, store, auth, InMemoryNotificationStore(), recorder, testClock)
        val ctx = requireNotNull(auth.current())
        val first = async { service.create(ctx, command()) }
        val second = async { service.create(ctx, command()) }
        assertTrue((first.await() as OperationResult.Success).value is SubmissionOutcome.StoredConfirmed)
        assertTrue((second.await() as OperationResult.Success).value is SubmissionOutcome.StoredConfirmed)
        assertEquals(1, api.createCalls)
        assertEquals(OperationResult.Failure(AppError.Conflict), service.create(ctx, command().copy(address = "другой дом")))
        assertEquals(1, api.createCalls)
    }

    @Test fun `timeout keeps local record without fabricated status and does not retry`() = runTest {
        val api = StubApi().apply { create = { ApiResult.Failure(ApiFailureCode.TIMEOUT) } }
        val store = MemoryRequests(); val auth = activeAuth(api)
        val service = RequestService(api, store, auth, InMemoryNotificationStore(), recorder, testClock)
        val ctx = requireNotNull(auth.current())
        val value = (service.create(ctx, command()) as OperationResult.Success).value
        assertTrue(value is SubmissionOutcome.StoredUnconfirmed)
        assertNull(value.request.serverId); assertNull(value.request.status)
        service.create(ctx, command())
        assertEquals(1, api.createCalls); assertEquals(1, store.rows.value.size)
    }

    @Test fun `failed first write skips network but failed confirm reports server acceptance`() = runTest {
        val api = StubApi(); val store = MemoryRequests().apply { failInsert = true }; val auth = activeAuth(api)
        val service = RequestService(api, store, auth, InMemoryNotificationStore(), recorder, testClock)
        val ctx = requireNotNull(auth.current())
        assertEquals(OperationResult.Failure(AppError.Storage), service.create(ctx, command()))
        assertEquals(0, api.createCalls)
        store.failInsert = false; store.failConfirm = true
        val outcome = (service.create(ctx, command()) as OperationResult.Success).value
        assertTrue(outcome is SubmissionOutcome.ConfirmedNotCached)
        assertEquals(50L, outcome.request.serverId)
        assertEquals(DeliveryState.UNCONFIRMED, store.rows.value.single().delivery)
        assertEquals(1, api.createCalls)
    }

    @Test fun `late create result cannot commit after logout and login of same user`() = runTest {
        val reply = CompletableDeferred<ApiResult<RequestDto>>()
        val api = StubApi().apply { create = { reply.await() } }
        val store = MemoryRequests(); val auth = activeAuth(api)
        val service = RequestService(api, store, auth, InMemoryNotificationStore(), recorder, testClock)
        val old = requireNotNull(auth.current())
        val pending = async { service.create(old, command()) }
        runCurrent()
        assertEquals(1, api.createCalls)
        auth.logout(); auth.login("RUT", "RUT")
        reply.complete(ApiResult.Success(RequestDto(50, 1, 1, "Создана", command().comment, command().address, testTime.toEpochMilliseconds())))
        assertEquals(OperationResult.Failure(AppError.SessionChanged), pending.await())
        assertEquals(DeliveryState.UNCONFIRMED, store.rows.value.single().delivery)
    }

    @Test fun `refresh publishes one change and manual success clears earlier failure`() = runTest {
        val old = RequestDto(20, 1, 1, "Создана", "Комментарий", "дом 2", 100)
        val api = StubApi().apply { read = { ApiResult.Success(listOf(old.copy(status = "В работе"))) } }
        val store = MemoryRequests().apply { rows.value = listOf(old.toModel("stable-local")) }
        val auth = activeAuth(api); val ctx = requireNotNull(auth.current())
        val notes = InMemoryNotificationStore().apply { activate(ctx) }
        val service = RequestService(api, store, auth, notes, recorder, testClock)
        service.refresh(ctx); service.refresh(ctx)
        assertEquals(1, notes.state.value.items.size)
        assertEquals("stable-local", store.rows.value.single().localId)
        api.read = { ApiResult.Failure(ApiFailureCode.UNAVAILABLE) }
        service.refresh(ctx)
        assertEquals(AppError.NetworkUnavailable, service.refreshState.value.lastError)
        api.read = { ApiResult.Success(listOf(old.copy(status = "В работе"))) }
        service.refresh(ctx)
        assertNull(service.refreshState.value.lastError)
        assertFalse(service.refreshState.value.isRefreshing)
    }

    @Test fun `failed merge does not publish an unwritten notification`() = runTest {
        val api = StubApi().apply { read = { ApiResult.Success(listOf(RequestDto(1,1,1,"В работе","текст","дом",1))) } }
        val store = MemoryRequests().apply { failMerge = true }
        val auth = activeAuth(api); val ctx = requireNotNull(auth.current())
        val notes = InMemoryNotificationStore().apply { activate(ctx) }
        val service = RequestService(api, store, auth, notes, recorder, testClock)
        assertEquals(OperationResult.Failure(AppError.Storage), service.refresh(ctx))
        assertTrue(notes.state.value.items.isEmpty())
    }

    @Test fun `foreign server records are rejected before merge`() = runTest {
        val api = StubApi().apply { read = { ApiResult.Success(listOf(RequestDto(1,2,1,"Создана","текст","дом",1))) } }
        val store = MemoryRequests(); val auth = activeAuth(api)
        val service = RequestService(api, store, auth, InMemoryNotificationStore(), recorder, testClock)
        assertEquals(OperationResult.Failure(AppError.InvalidData), service.refresh(requireNotNull(auth.current())))
        assertEquals(0, store.writes)
    }

    @Test fun `history remains restricted to current user`() = runTest {
        val store = MemoryRequests().apply { rows.value = listOf(
            RequestDto(1,1,1,"Создана","текст","дом",1).toModel(),
            RequestDto(2,2,1,"Создана","другой","дом",1).toModel()) }
        val api = StubApi(); val auth = activeAuth(api)
        val service = RequestService(api, store, auth, InMemoryNotificationStore(), recorder, testClock)
        val values = (service.observeRequests(requireNotNull(auth.current())).first() as OperationResult.Success).value
        assertEquals(listOf(1L), values.map { it.userId })
    }

    @Test fun `catalog detail can load by id without a globally selected object`() = runTest {
        val api = StubApi(); val auth = activeAuth(api)
        val service = CatalogService(api, auth, recorder)
        assertEquals(1L, (service.getById(requireNotNull(auth.current()), 1) as OperationResult.Success).value.id)
        assertEquals(OperationResult.Failure(AppError.NotFound), service.getById(requireNotNull(auth.current()), 99))
    }
}
