package ru.course.cityservices.storage

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface RequestDao {
    @Query("SELECT * FROM requests WHERE userId = :userId ORDER BY createdAt DESC, localId")
    fun observeForUser(userId: Long): Flow<List<RequestEntity>>

    @Query("SELECT * FROM requests WHERE localId = :localId")
    suspend fun findLocal(localId: String): RequestEntity?

    @Query("SELECT * FROM requests WHERE userId = :userId AND serverId = :serverId")
    suspend fun findServer(userId: Long, serverId: Long): RequestEntity?

    @Insert
    suspend fun insert(request: RequestEntity)

    @Update
    suspend fun update(request: RequestEntity): Int
}
