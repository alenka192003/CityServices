package ru.course.cityservices.storage

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.first
import ru.course.cityservices.application.AppError
import ru.course.cityservices.application.OperationResult
import ru.course.cityservices.application.SessionStore
import ru.course.cityservices.domain.User

private val Context.sessionDataStore by preferencesDataStore(name = "session")

class DataStoreSessionStore(context: Context) : SessionStore {
    private val context = context.applicationContext
    private val userId = longPreferencesKey("user_id")
    private val username = stringPreferencesKey("username")
    private val displayName = stringPreferencesKey("display_name")

    override suspend fun load(): OperationResult<User?> = access {
        val values = context.sessionDataStore.data.first()
        val id = values[userId] ?: return@access null
        val name = values[username] ?: throw IllegalArgumentException("Incomplete session")
        require(id > 0 && name.isNotBlank())
        User(id, name, values[displayName] ?: name)
    }

    override suspend fun save(user: User): OperationResult<Unit> = access<Unit> {
        context.sessionDataStore.edit { values ->
            values[userId] = user.id
            values[username] = user.username
            values[displayName] = user.displayName
        }
    }

    override suspend fun clear(): OperationResult<Unit> = access<Unit> {
        context.sessionDataStore.edit { it.clear() }
    }

    private suspend fun <T> access(block: suspend () -> T): OperationResult<T> = try {
        OperationResult.Success(block())
    } catch (_: IOException) {
        OperationResult.Failure(AppError.Storage)
    } catch (_: IllegalArgumentException) {
        OperationResult.Failure(AppError.InvalidData)
    }
}
