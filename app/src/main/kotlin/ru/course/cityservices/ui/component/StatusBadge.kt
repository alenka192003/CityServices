package ru.course.cityservices.ui.component

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import ru.course.cityservices.R
import ru.course.cityservices.domain.RequestStatus

@Composable
fun statusLabel(status: RequestStatus?): String = when (status) {
    RequestStatus.Known.CREATED -> stringResource(R.string.status_created)
    RequestStatus.Known.ACCEPTED -> stringResource(R.string.status_accepted)
    RequestStatus.Known.IN_PROGRESS -> stringResource(R.string.status_progress)
    RequestStatus.Known.DONE -> stringResource(R.string.status_done)
    is RequestStatus.Unknown -> stringResource(R.string.status_unknown, status.wireValue)
    null -> stringResource(R.string.unconfirmed)
}

@Composable
fun StatusBadge(status: RequestStatus?) {
    Text(statusLabel(status), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
}
