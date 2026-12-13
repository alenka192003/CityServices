package ru.course.cityservices.storage

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import ru.course.cityservices.application.AppError
import ru.course.cityservices.application.OperationResult
import ru.course.cityservices.domain.DeliveryState
import ru.course.cityservices.domain.RequestStatus
import ru.course.cityservices.domain.ServiceRequest
import ru.course.cityservices.domain.User
import kotlin.time.Instant

@RunWith(AndroidJUnit4::class)
class StorageIntegrationTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @Test fun migration_preserves_legacy_data_without_inventing_server_confirmation() = runBlocking {
        val name = "migration-integration.db"
        context.deleteDatabase(name)
        context.openOrCreateDatabase(name,Context.MODE_PRIVATE,null).use { old ->
            old.execSQL("""CREATE TABLE requests (id INTEGER NOT NULL PRIMARY KEY,
                userId INTEGER NOT NULL, serviceId INTEGER NOT NULL, status TEXT NOT NULL,
                comment TEXT NOT NULL, address TEXT NOT NULL, createdAt INTEGER NOT NULL)""")
            old.execSQL("INSERT INTO requests VALUES (100001,1,2,'В работе','Старый комментарий','дом 2',1234)")
            old.execSQL("INSERT INTO requests VALUES (9999999999,2,1,'Создана','Другой пользователь','дом 3',5678)")
            old.version = 1
        }
        val db = Room.databaseBuilder(context,AppDatabase::class.java,name)
            .addMigrations(AppDatabase.MIGRATION_1_2).build()
        try {
            val store = RoomRequestStore(db)
            val rows = (store.observeForUser(1).first() as OperationResult.Success).value
            assertEquals(1,rows.size)
            val row = rows.single()
            assertEquals("legacy:1:100001",row.localId)
            assertNull(row.serverId)
            assertEquals(DeliveryState.LEGACY_UNVERIFIED,row.delivery)
            assertEquals("Старый комментарий",row.comment)
            assertEquals("дом 2",row.address)
            assertEquals(1234L,row.createdAt.toEpochMilliseconds())
            assertEquals(RequestStatus.Known.IN_PROGRESS,row.status)
        } finally { db.close(); context.deleteDatabase(name) }
    }

    @Test fun merge_is_atomic_and_user_scoped() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context,AppDatabase::class.java).build()
        try {
            val store = RoomRequestStore(db)
            val instant = Instant.fromEpochMilliseconds(1000)
            val first = ServiceRequest("server:1:10",10,1,1,"Комментарий","дом",instant,
                RequestStatus.Known.CREATED,DeliveryState.CONFIRMED)
            assertTrue(store.mergeServerRequests(1,listOf(first)) is OperationResult.Success)
            val changed = first.copy(status=RequestStatus.Known.IN_PROGRESS)
            // A later invalid item must roll back an earlier write in the same transaction.
            val conflict = ServiceRequest("server:1:10",11,1,1,"Другой текст","дом",instant,
                RequestStatus.Known.CREATED,DeliveryState.CONFIRMED)
            assertEquals(OperationResult.Failure(AppError.Conflict),store.mergeServerRequests(1,listOf(changed,conflict)))
            val persisted = (store.observeForUser(1).first() as OperationResult.Success).value.single()
            assertEquals(RequestStatus.Known.CREATED,persisted.status)
            assertTrue((store.observeForUser(2).first() as OperationResult.Success).value.isEmpty())
        } finally { db.close() }
    }

    @Test fun datastore_round_trip_uses_existing_session_keys() = runBlocking {
        val store = DataStoreSessionStore(context)
        store.clear()
        val user = User(1,"RUT","RUT MIIT")
        assertEquals(OperationResult.Success(Unit),store.save(user))
        assertEquals(OperationResult.Success(user),DataStoreSessionStore(context).load())
        assertEquals(OperationResult.Success(Unit),store.clear())
        assertEquals(OperationResult.Success<User?>(null),store.load())
    }
}
