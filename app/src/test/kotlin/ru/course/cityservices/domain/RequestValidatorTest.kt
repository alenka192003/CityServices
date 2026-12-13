package ru.course.cityservices.domain

import org.junit.Assert.*
import org.junit.Test
import ru.course.cityservices.network.RequestDto
import ru.course.cityservices.network.statusFromWire
import ru.course.cityservices.network.toModel

class RequestValidatorTest {
    @Test fun `both missing fields are reported`() {
        assertEquals(listOf(FieldIssue.Missing(InputField.COMMENT), FieldIssue.Missing(InputField.ADDRESS)),
            RequestValidator.validate("   ", " "))
    }
    @Test fun `short comment is rejected even with an address`() {
        assertEquals(listOf(FieldIssue.TooShort(InputField.COMMENT, 10)), RequestValidator.validate("яма", "дом 1"))
    }
    @Test fun `valid request preserves input`() {
        assertTrue(RequestValidator.validate("Яма перед подъездом", "дом 1").isEmpty())
    }
    @Test fun `status chain ends at done`() {
        val statuses = generateSequence(RequestStatus.Known.CREATED, StatusRules::next).toList()
        assertEquals(RequestStatus.Known.entries, statuses)
    }
    @Test fun `unknown wire status is not coerced to created`() {
        assertEquals(RequestStatus.Unknown("Приостановлена"), statusFromWire("Приостановлена"))
    }
    @Test fun `network mapping preserves identities fields and time`() {
        val dto = RequestDto(42, 3, 5, "В работе", "Проверяем преобразование", "дом 2", 1000)
        val row = dto.toModel("local-7")
        assertEquals("local-7", row.localId)
        assertEquals(42L, row.serverId)
        assertEquals(3L, row.userId)
        assertEquals(5L, row.serviceId)
        assertEquals(dto.comment, row.comment)
        assertEquals(dto.address, row.address)
        assertEquals(1000L, row.createdAt.toEpochMilliseconds())
        assertEquals(DeliveryState.CONFIRMED, row.delivery)
    }
}
