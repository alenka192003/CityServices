package ru.course.cityservices.ui.component

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import ru.course.cityservices.domain.Service

@Composable
fun ServiceCard(service: Service, onOpen: () -> Unit) {
    Card(onClick = onOpen, modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp).testTag("service-${service.id}")) {
        Column(Modifier.padding(16.dp)) {
            Text(service.category, style = MaterialTheme.typography.labelSmall)
            Text(service.title, style = MaterialTheme.typography.titleMedium)
            Text(service.description, style = MaterialTheme.typography.bodySmall)
        }
    }
}
