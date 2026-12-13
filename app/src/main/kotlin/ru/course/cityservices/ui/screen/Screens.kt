package ru.course.cityservices.ui.screen

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.course.cityservices.R
import ru.course.cityservices.application.AppError
import ru.course.cityservices.application.SubmissionOutcome
import ru.course.cityservices.domain.DeliveryState
import ru.course.cityservices.domain.FieldIssue
import ru.course.cityservices.domain.InputField
import ru.course.cityservices.domain.RequestStatus
import ru.course.cityservices.domain.ServiceRequest
import ru.course.cityservices.ui.LoadState
import ru.course.cityservices.ui.LoginViewModel
import ru.course.cityservices.ui.NotificationsViewModel
import ru.course.cityservices.ui.RequestsViewModel
import ru.course.cityservices.ui.ServiceDetailViewModel
import ru.course.cityservices.ui.ServicesViewModel
import ru.course.cityservices.ui.SubmissionUiState
import ru.course.cityservices.ui.component.ServiceCard
import ru.course.cityservices.ui.component.StatusBadge
import ru.course.cityservices.ui.component.statusLabel
import ru.course.cityservices.util.TimeFormat
import ru.course.cityservices.util.RelativeTimeUnit
import kotlin.time.Instant

@Composable
private fun fieldLabel(field: InputField): String = stringResource(when (field) {
    InputField.USERNAME -> R.string.username
    InputField.PASSWORD -> R.string.password
    InputField.COMMENT -> R.string.comment
    InputField.ADDRESS -> R.string.address
})

@Composable
fun errorText(error: AppError): String = when (error) {
    is AppError.Validation -> error.issues.map { issue -> when (issue) {
        is FieldIssue.Missing -> stringResource(R.string.error_missing, fieldLabel(issue.field))
        is FieldIssue.TooShort -> stringResource(R.string.error_short, fieldLabel(issue.field), issue.minimum)
    } }.joinToString("\n")
    AppError.InvalidCredentials -> stringResource(R.string.error_credentials)
    AppError.NetworkUnavailable -> stringResource(R.string.error_network)
    AppError.Timeout -> stringResource(R.string.error_timeout)
    AppError.Storage -> stringResource(R.string.error_storage)
    AppError.InvalidData -> stringResource(R.string.error_data)
    AppError.NotFound -> stringResource(R.string.error_not_found)
    AppError.NoSession, AppError.SessionChanged -> stringResource(R.string.error_session)
    AppError.Conflict -> stringResource(R.string.error_conflict)
    AppError.Rejected -> stringResource(R.string.error_rejected)
}

@Composable
private fun Error(error: AppError?, retry: (() -> Unit)? = null) {
    if (error != null) {
        Text(errorText(error), color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("error"))
        if (retry != null) TextButton(onClick = retry) { Text(stringResource(R.string.retry)) }
    }
}

@Composable
private fun Screen(title: String, onBack: (() -> Unit)? = null, scrollable: Boolean = false,
                   content: @Composable ColumnScope.() -> Unit) {
    var modifier = Modifier.fillMaxSize().imePadding().padding(20.dp)
    if (scrollable) modifier = modifier.verticalScroll(rememberScrollState())
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row {
            Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            if (onBack != null) TextButton(onClick = onBack, modifier = Modifier.testTag("back")) { Text(stringResource(R.string.back)) }
        }
        content()
    }
}

@Composable
fun RestoreFailedScreen(error: AppError, retry: () -> Unit) {
    Screen(stringResource(R.string.restore_failed)) { Error(error, retry) }
}

@Composable
fun LoginScreen(vm: LoginViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    Screen(stringResource(R.string.app_name), scrollable = true) {
        Text(stringResource(R.string.account_subtitle))
        OutlinedTextField(state.username, vm::username, label = { Text(stringResource(R.string.username)) },
            singleLine = true, modifier = Modifier.fillMaxWidth().testTag("username"), enabled = !state.isSubmitting)
        OutlinedTextField(state.password, vm::password, label = { Text(stringResource(R.string.password)) },
            singleLine = true, visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth().testTag("password"), enabled = !state.isSubmitting)
        Button(onClick = vm::submit, enabled = !state.isSubmitting, modifier = Modifier.fillMaxWidth().testTag("login")) {
            Text(stringResource(if (state.isSubmitting) R.string.logging_in else R.string.login))
        }
        Error(state.error)
        OutlinedButton(onClick = vm::demo, enabled = !state.isSubmitting, modifier = Modifier.testTag("demo")) {
            Text(stringResource(R.string.demo_fill))
        }
        Text(stringResource(R.string.demo_access))
    }
}

@Composable
fun ServicesScreen(vm: ServicesViewModel, onOpen: (Long) -> Unit, onRequests: () -> Unit,
                   onNotifications: () -> Unit, onLogout: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    Screen(stringResource(R.string.catalog)) {
        Text(stringResource(R.string.greeting, state.displayName))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TextButton(onClick = onRequests, modifier = Modifier.testTag("requests")) { Text(stringResource(R.string.requests)) }
            TextButton(onClick = onNotifications, modifier = Modifier.testTag("notifications")) {
                Text(if (state.unreadCount == 0) stringResource(R.string.notifications)
                    else stringResource(R.string.notifications_count, state.unreadCount))
            }
        }
        Row {
            TextButton(onClick = onLogout, modifier = Modifier.testTag("logout")) { Text(stringResource(R.string.logout)) }
            TextButton(onClick = vm::load) { Text(stringResource(R.string.refresh)) }
        }
        when (val data = state.catalog) {
            LoadState.Loading -> CircularProgressIndicator()
            is LoadState.Failed -> Error(data.error, vm::load)
            is LoadState.Ready -> {
                Error(data.error, vm::load)
                if (data.isRefreshing) CircularProgressIndicator()
                if (data.data.isEmpty()) Text(stringResource(R.string.empty_catalog))
                LazyColumn {
                    items(data.data, key = { it.id }) { service -> ServiceCard(service) { onOpen(service.id) } }
                }
            }
        }
    }
}

@Composable
fun ServiceDetailScreen(vm: ServiceDetailViewModel, onBack: () -> Unit, onRequests: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    Screen((state.service as? LoadState.Ready)?.data?.title ?: stringResource(R.string.app_name), onBack, scrollable = true) {
        when (val service = state.service) {
            LoadState.Loading -> CircularProgressIndicator()
            is LoadState.Failed -> Error(service.error, vm::load)
            is LoadState.Ready -> { Text(service.data.category); Text(service.data.description) }
        }
        val editable = state.submission is SubmissionUiState.Idle || state.submission is SubmissionUiState.Failed
        OutlinedTextField(state.comment, vm::comment, label = { Text(stringResource(R.string.comment)) }, minLines = 3,
            enabled = editable, modifier = Modifier.fillMaxWidth().testTag("comment"))
        OutlinedTextField(state.address, vm::address, label = { Text(stringResource(R.string.address)) }, singleLine = true,
            enabled = editable, modifier = Modifier.fillMaxWidth().testTag("address"))
        when (val submission = state.submission) {
            SubmissionUiState.Idle -> Unit
            SubmissionUiState.Sending -> { CircularProgressIndicator(); Text(stringResource(R.string.sending)) }
            SubmissionUiState.Restoring -> CircularProgressIndicator()
            is SubmissionUiState.Failed -> Error(submission.error)
            is SubmissionUiState.RestoreFailed -> Error(submission.error, vm::restoreSubmission)
            is SubmissionUiState.Completed -> {
                Text(stringResource(when (submission.outcome) {
                    is SubmissionOutcome.StoredConfirmed -> R.string.saved_confirmed
                    is SubmissionOutcome.StoredUnconfirmed -> R.string.saved_unconfirmed
                    is SubmissionOutcome.ConfirmedNotCached -> R.string.confirmed_not_cached
                }), modifier = Modifier.testTag("submission-result"))
                Button(onClick = onRequests, modifier = Modifier.testTag("open-history")) { Text(stringResource(R.string.open_requests)) }
            }
        }
        if (editable) Button(onClick = vm::submit, enabled = state.service is LoadState.Ready,
            modifier = Modifier.testTag("create-request")) { Text(stringResource(R.string.create_request)) }
    }
}

@Composable
fun RequestsScreen(vm: RequestsViewModel, onBack: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    Screen(stringResource(R.string.requests), onBack) {
        Button(onClick = vm::refresh, modifier = Modifier.testTag("refresh-requests")) { Text(stringResource(R.string.refresh)) }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = state.filter == null, onClick = { vm.select(null) }, label = { Text(stringResource(R.string.all_statuses)) })
            RequestStatus.Known.entries.forEach { status ->
                FilterChip(selected = state.filter == status, onClick = { vm.select(status) }, label = { Text(statusLabel(status)) })
            }
        }
        when (val data = state.requests) {
            LoadState.Loading -> CircularProgressIndicator()
            is LoadState.Failed -> Error(data.error, vm::refresh)
            is LoadState.Ready -> {
                Error(data.error)
                if (data.isRefreshing) CircularProgressIndicator()
                if (data.data.isEmpty()) Text(stringResource(R.string.empty_requests))
                LazyColumn {
                    items(data.data, key = { it.localId }) { RequestCard(it) }
                }
            }
        }
    }
}

@Composable
private fun RequestCard(request: ServiceRequest) {
    Card(Modifier.fillMaxWidth().padding(vertical = 5.dp).testTag("request-${request.localId}")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(request.serverId?.let { stringResource(R.string.request_number, it) } ?: stringResource(R.string.local_request))
            when (request.delivery) {
                DeliveryState.CONFIRMED -> StatusBadge(request.status)
                DeliveryState.UNCONFIRMED -> Text(stringResource(R.string.unconfirmed))
                DeliveryState.LEGACY_UNVERIFIED -> Text(stringResource(R.string.legacy_unverified))
            }
            Text(request.comment)
            Text(stringResource(R.string.request_address, request.address))
            Text(timeLabel(request.createdAt), style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
fun NotificationsScreen(vm: NotificationsViewModel, onBack: () -> Unit) {
    val values by vm.state.collectAsStateWithLifecycle()
    Screen(stringResource(R.string.notifications), onBack) {
        if (values.isEmpty()) Text(stringResource(R.string.empty_notifications))
        LazyColumn {
            items(values, key = { it.id }) { note ->
                Card(onClick = { vm.markRead(note.id) }, modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)
                    .testTag("notification-${note.id}")) {
                    Column(Modifier.padding(16.dp)) {
                        Text(stringResource(R.string.notification_text, note.requestServerId,
                            statusLabel(note.from), statusLabel(note.to)),
                            fontWeight = if (note.isRead) FontWeight.Normal else FontWeight.SemiBold)
                        Spacer(Modifier.height(4.dp))
                        Text(timeLabel(note.createdAt), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun timeLabel(instant: Instant): String {
    val value = TimeFormat.relative(instant)
    return when (value.unit) {
        RelativeTimeUnit.JUST_NOW -> stringResource(R.string.time_just_now)
        RelativeTimeUnit.MINUTES -> stringResource(R.string.time_minutes,value.count)
        RelativeTimeUnit.HOURS -> stringResource(R.string.time_hours,value.count)
        RelativeTimeUnit.YESTERDAY -> stringResource(R.string.time_yesterday)
        RelativeTimeUnit.DAYS -> stringResource(R.string.time_days,value.count)
    }
}
