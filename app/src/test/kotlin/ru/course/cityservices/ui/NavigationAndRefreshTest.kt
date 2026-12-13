package ru.course.cityservices.ui

import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import ru.course.cityservices.*
import ru.course.cityservices.application.InMemoryNotificationStore
import ru.course.cityservices.application.RequestService
import ru.course.cityservices.application.SessionContext
import ru.course.cityservices.domain.User
import ru.course.cityservices.support.RefreshSettings
import kotlin.time.Duration.Companion.milliseconds

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class NavigationAndRefreshTest {
    @Test fun `late completion cannot navigate from another entry or session`() {
        val context = SessionContext(User(1,"RUT","Demo"),1)
        val nav = NavigationController()
        nav.setSession(context)
        val catalog = ScreenOrigin(context,nav.state.value.entryId)
        assertTrue(nav.open(catalog,Route.ServiceDetail(1)))
        val first = ScreenOrigin(context,nav.state.value.entryId)
        assertTrue(nav.back())
        assertTrue(nav.open(ScreenOrigin(context,nav.state.value.entryId),Route.ServiceDetail(1)))
        assertFalse(nav.apply(NavigationCommand("old",first,Route.Requests)))
        val fresh = ScreenOrigin(context,nav.state.value.entryId)
        assertTrue(nav.apply(NavigationCommand("new",fresh,Route.Requests)))
        assertFalse(nav.apply(NavigationCommand("new",fresh,Route.Requests)))
        nav.setSession(context.copy(generation=2))
        assertFalse(nav.open(fresh,Route.Notifications))
    }

    @Test fun `same lifecycle signal does not start duplicate polling and background stops it`() = runTest {
        val api = StubApi(); val auth = activeAuth(api); val context = requireNotNull(auth.current())
        val service = RequestService(api,MemoryRequests(),auth,InMemoryNotificationStore(),recorder,testClock)
        val coordinator = RequestRefreshCoordinator(service,backgroundScope,RefreshSettings(10.milliseconds))
        coordinator.updateConditions(context,true); coordinator.updateConditions(context,true)
        runCurrent(); advanceTimeBy(11); runCurrent()
        assertEquals(1,api.readCalls)
        coordinator.updateConditions(context,true)
        runCurrent(); advanceTimeBy(10); runCurrent()
        assertEquals(2,api.readCalls)
        coordinator.updateConditions(context,false)
        runCurrent(); advanceTimeBy(100); runCurrent()
        assertEquals(2,api.readCalls)
        assertFalse(coordinator.state.value.isPolling)
    }
}
