package ru.course.cityservices.network

import java.io.File
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import ru.course.cityservices.MemoryServer
import ru.course.cityservices.noDelays
import ru.course.cityservices.testClock

class FakeApiTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun `catalog and login have independent deterministic fixtures`() = runTest {
        val api = FakeApi(MemoryServer(), noDelays, FailurePlan.None, testClock, { false })
        assertEquals(8, (api.getServices() as ApiResult.Success).value.size)
        assertTrue(api.login("RUT", "RUT") is ApiResult.Success)
        assertEquals(ApiResult.Failure(ApiFailureCode.INVALID_CREDENTIALS), api.login("RUT", "bad"))
    }

    @Test fun `lost reply occurs after acceptance and survives api recreation`() = runTest {
        val store = MemoryServer()
        val api = FakeApi(store, noDelays, FailurePlan { operation, _ ->
            if (operation == ApiOperation.CREATE) ApiFailureCode.TIMEOUT else null
        }, testClock, { false })
        assertEquals(ApiResult.Failure(ApiFailureCode.TIMEOUT), api.createRequest(1, 1, "Первая заявка", "дом 1"))
        val recreated = FakeApi(store, noDelays, FailurePlan.None, testClock, { false })
        val history = (recreated.getRequests(1) as ApiResult.Success).value
        assertTrue(history.any { it.comment == "Первая заявка" })
        val second = (recreated.createRequest(1, 1, "Вторая заявка", "дом 2") as ApiResult.Success).value
        assertEquals(100_006L, second.id)
    }

    @Test fun `file snapshot round trip preserves text time and next id`() = runTest {
        val file = File(folder.root, "server.bin")
        val store = FileFakeServerStore(file, StandardTestDispatcher(testScheduler))
        val data = FakeServerSnapshot(nextRequestId = 12, requests = listOf(
            RequestDto(11, 1, 2, "В работе", "Юникод и длинный текст".repeat(4000), "дом 2", 1234)))
        assertEquals(ApiResult.Success(Unit), store.save(data))
        assertEquals(ApiResult.Success(data), store.load())
    }

    @Test fun `corrupt state is not silently replaced with seeds`() = runTest {
        val file = folder.newFile("invalid.bin").apply { writeText("invalid snapshot") }
        val api = FakeApi(FileFakeServerStore(file, StandardTestDispatcher(testScheduler)),
            noDelays, FailurePlan.None, testClock, { false })
        assertTrue(api.getRequests(1) is ApiResult.Failure)
        assertEquals("invalid snapshot", file.readText())
    }

    @Test fun `failed save does not claim successful creation`() = runTest {
        val store = MemoryServer().apply { fail = true }
        val api = FakeApi(store, noDelays, FailurePlan.None, testClock, { false })
        assertTrue(api.createRequest(1, 1, "Комментарий", "дом 1") is ApiResult.Failure)
        assertNull(store.value)
    }
}
