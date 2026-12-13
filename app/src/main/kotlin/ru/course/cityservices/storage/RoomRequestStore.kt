package ru.course.cityservices.storage

import android.database.sqlite.SQLiteException
import androidx.room.withTransaction
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import ru.course.cityservices.application.AppError
import ru.course.cityservices.application.OperationResult
import ru.course.cityservices.application.RequestMergeEntry
import ru.course.cityservices.application.RequestStore
import ru.course.cityservices.domain.DeliveryState
import ru.course.cityservices.domain.ServiceRequest

class RoomRequestStore(private val db: AppDatabase) : RequestStore {
    private val dao get() = db.requestDao()
    private class Abort(val error: AppError) : RuntimeException()

    override fun observeForUser(userId: Long): Flow<OperationResult<List<ServiceRequest>>> =
        dao.observeForUser(userId).map<List<RequestEntity>, OperationResult<List<ServiceRequest>>> { rows ->
            OperationResult.Success(rows.map { it.toModel() })
        }.catch { error ->
            when (error) {
                is CancellationException -> throw error
                is SQLiteException, is IOException, is IllegalStateException -> emit(OperationResult.Failure(AppError.Storage))
                is IllegalArgumentException -> emit(OperationResult.Failure(AppError.InvalidData))
                else -> throw error
            }
        }

    override suspend fun find(userId: Long, localId: String): OperationResult<ServiceRequest?> = transaction {
        dao.findLocal(localId)?.takeIf { it.userId == userId }?.toModel()
    }

    override suspend fun insertUnconfirmed(request: ServiceRequest): OperationResult<ServiceRequest> = transaction {
        if (request.delivery != DeliveryState.UNCONFIRMED) throw Abort(AppError.InvalidData)
        val old = dao.findLocal(request.localId)
        if (old != null) {
            val value = old.toModel()
            if (value.userId != request.userId || !value.matches(request.serviceId, request.comment, request.address)) {
                throw Abort(AppError.Conflict)
            }
            value
        } else {
            dao.insert(request.toEntity())
            request
        }
    }

    override suspend fun confirm(request: ServiceRequest): OperationResult<ServiceRequest> = transaction {
        if (request.delivery != DeliveryState.CONFIRMED) throw Abort(AppError.InvalidData)
        val old = dao.findLocal(request.localId) ?: throw Abort(AppError.NotFound)
        if (old.userId != request.userId || !old.toModel().matches(request.serviceId, request.comment, request.address)) {
            throw Abort(AppError.Conflict)
        }
        val other = dao.findServer(request.userId, requireNotNull(request.serverId))
        if (other != null && other.localId != request.localId) throw Abort(AppError.Conflict)
        dao.update(request.toEntity(old.legacyId))
        request
    }

    override suspend fun mergeServerRequests(
        userId: Long, requests: List<ServiceRequest>,
    ): OperationResult<List<RequestMergeEntry>> = transaction {
        if (requests.any { it.userId != userId || it.delivery != DeliveryState.CONFIRMED } ||
            requests.map { it.serverId }.distinct().size != requests.size) throw Abort(AppError.InvalidData)
        requests.map { incoming ->
            val old = dao.findServer(userId, requireNotNull(incoming.serverId))
            val current = incoming.copy(localId = old?.localId ?: incoming.localId)
            if (old == null) {
                if (dao.findLocal(current.localId) != null) throw Abort(AppError.Conflict)
                dao.insert(current.toEntity())
            } else {
                val previous = old.toModel()
                if (!previous.matches(incoming.serviceId, incoming.comment, incoming.address) ||
                    previous.createdAt != incoming.createdAt) throw Abort(AppError.Conflict)
                dao.update(current.toEntity(old.legacyId))
            }
            RequestMergeEntry(old?.toModel(), current)
        }
    }

    private suspend fun <T> transaction(block: suspend () -> T): OperationResult<T> = try {
        OperationResult.Success(db.withTransaction { block() })
    } catch (e: Abort) {
        OperationResult.Failure(e.error)
    } catch (_: SQLiteException) {
        OperationResult.Failure(AppError.Storage)
    } catch (_: IOException) {
        OperationResult.Failure(AppError.Storage)
    } catch (_: IllegalArgumentException) {
        OperationResult.Failure(AppError.InvalidData)
    } catch (_: IllegalStateException) {
        OperationResult.Failure(AppError.Storage)
    }
}
