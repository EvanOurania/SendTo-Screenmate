package com.example.receiver

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

private val DOT_GREEN = Color(0xFF4CAF50)
private val DOT_ORANGE = Color(0xFFFFA726)
private val DOT_RED = Color(0xFFF44336)

/** At the top of the settings: whether links can arrive and, if not, what to do. Edge to edge. */
@Composable
fun ListenerStatusBar(status: ListenerStatus, onStart: () -> Unit, onStop: () -> Unit) {
    val isConnected = status == ListenerStatus.Connected
    val contentColor = if (isConnected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (isConnected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
            contentColor = contentColor
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
        shape = RoundedCornerShape(0.dp),
        modifier = Modifier.fillMaxWidth().zIndex(1f)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(modifier = Modifier.size(12.dp).background(dotColor(status), CircleShape))
            Column(modifier = Modifier.weight(1f)) {
                Text(title(status), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                advice(status)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
            val isStopped = status == ListenerStatus.Stopped
            Button(
                onClick = if (isStopped) onStart else onStop,
                modifier = Modifier.height(48.dp),
                colors = if (isStopped) {
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondary,
                        contentColor = MaterialTheme.colorScheme.onSecondary
                    )
                } else {
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    )
                },
                shape = RoundedCornerShape(16.dp)
            ) {
                Text(stringResource(if (isStopped) R.string.btn_start else R.string.btn_stop))
            }
        }
    }
}

private fun dotColor(status: ListenerStatus): Color = when (status) {
    ListenerStatus.Connected -> DOT_GREEN
    ListenerStatus.Connecting -> DOT_ORANGE
    else -> DOT_RED
}

@Composable
private fun title(status: ListenerStatus): String = when (status) {
    ListenerStatus.Stopped -> stringResource(R.string.service_not_running)
    ListenerStatus.Connecting -> stringResource(R.string.status_connecting)
    ListenerStatus.Connected -> stringResource(R.string.status_connected)
    ListenerStatus.WrongKey -> stringResource(R.string.status_wrong_key)
    ListenerStatus.ConnectionLost -> stringResource(R.string.status_connection_lost)
    is ListenerStatus.ServerError -> stringResource(R.string.notification_server_error, status.code)
    ListenerStatus.NoTopic -> stringResource(R.string.notification_topic_not_set)
    ListenerStatus.InvalidTopic -> stringResource(R.string.status_invalid_topic)
}

/** Null when there's nothing to do. */
@Composable
private fun advice(status: ListenerStatus): String? = when (status) {
    ListenerStatus.Stopped -> stringResource(R.string.status_stopped_advice)
    ListenerStatus.Connecting, ListenerStatus.Connected -> null
    ListenerStatus.WrongKey -> stringResource(R.string.status_wrong_key_advice)
    ListenerStatus.ConnectionLost -> stringResource(R.string.status_connection_lost_advice)
    is ListenerStatus.ServerError -> stringResource(R.string.status_server_error_advice)
    ListenerStatus.NoTopic -> stringResource(R.string.status_no_topic_advice)
    ListenerStatus.InvalidTopic -> stringResource(R.string.status_invalid_topic_advice)
}
