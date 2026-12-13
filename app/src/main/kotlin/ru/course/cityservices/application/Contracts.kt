package ru.course.cityservices.application

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import ru.course.cityservices.domain.FieldIssue
import ru.course.cityservices.domain.ServiceRequest
import ru.course.cityservices.domain.User

sealed interface OperationResult<out T> {
    data class Success<T>(val value: T) : OperationResult<T>
    data class Failure(val error: AppError) : OperationResult<Nothing>
}

sealed interface AppError {
    data class Validation(val issues: List<FieldIssue>) : AppError
    data object InvalidCredentials : AppError
    data object NetworkUnavailable : AppError
    data object Timeout : AppError
    data object Storage : AppError
    data object InvalidData : AppError
    data object NotFound : AppError
    data object NoSession : AppError
    data object SessionChanged : AppError
    data object Conflict : AppError
    data object Rejected : AppError
}

data class SessionContext(val user: User, val generation: Long)

sealed interface SessionState {
    data object Restoring : SessionState
    data object Anonymous : SessionState
    data class Active(val context: SessionContext) : SessionState
    data class Unavailable(val error: AppError) : SessionState
}

interface SessionStore {
    suspend fun load(): OperationResult<User?>
    suspend fun save(user: User): OperationResult<Unit>
    suspend fun clear(): OperationResult<Unit>
}

interface SessionAccess {
    val state: StateFlow<SessionState>
    fun current(): SessionContext?
    fun isCurrent(context: SessionContext): Boolean = current() == context
    suspend fun <T> withCurrent(
        context: SessionContext, operation: suspend () -> OperationResult<T>,
    ): OperationResult<T>
}

data class RequestMergeEntry(val previous: ServiceRequest?, val current: ServiceRequest)

interface RequestStore {
    fun observeForUser(userId: Long): Flow<OperationResult<List<ServiceRequest>>>
    suspend fun find(userId: Long, localId: String): OperationResult<ServiceRequest?>
    suspend fun insertUnconfirmed(request: ServiceRequest): OperationResult<ServiceRequest>
    suspend fun confirm(request: ServiceRequest): OperationResult<ServiceRequest>
    suspend fun mergeServerRequests(
        userId: Long, requests: List<ServiceRequest>,
    ): OperationResult<List<RequestMergeEntry>>
}

data class CreateRequestCommand(
    val localId: String, val serviceId: Long, val comment: String, val address: String,
)

sealed interface SubmissionOutcome {
    val request: ServiceRequest
    data class StoredConfirmed(override val request: ServiceRequest) : SubmissionOutcome
    data class StoredUnconfirmed(
        override val request: ServiceRequest, val cause: AppError? = null,
    ) : SubmissionOutcome
    data class ConfirmedNotCached(
        override val request: ServiceRequest, val cause: AppError,
    ) : SubmissionOutcome
}

data class RefreshSummary(val knownStatusChanges: Int)
data class RequestRefreshState(
    val context: SessionContext? = null, val attempt: Long = 0,
    val isRefreshing: Boolean = false, val lastError: AppError? = null,
)
