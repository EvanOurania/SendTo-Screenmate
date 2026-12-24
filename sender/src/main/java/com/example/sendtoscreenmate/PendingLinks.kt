package com.example.sendtoscreenmate

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The links not confirmed by their Receiver yet, which [OutboxWorker] takes care of. Nothing if there are none. */
@Composable
fun PendingLinks(repository: WebhookRepository) {
    val context = LocalContext.current
    val outbox = remember { OutboxRepository(context) }
    val scope = rememberCoroutineScope()
    val items by outbox.items.collectAsState(initial = emptyList())
    // Not the ones being sent right now: they'd show up for a moment each time
    val inFlight by MessageSender.inFlight.collectAsState()
    val pending = items.filter { it.id !in inFlight }
    val receivers by repository.receivers.collectAsState(initial = emptyList())
    if (pending.isEmpty()) return

    Spacer(modifier = Modifier.height(8.dp))
    SectionHeader(stringResource(R.string.section_pending))
    SettingsGroupCard {
        Column(modifier = Modifier.padding(vertical = 8.dp)) {
            for (item in pending) {
                PendingLinkRow(
                    item,
                    // With only one it goes without saying
                    receiver = receivers.takeIf { it.size > 1 }?.firstOrNull { it.id == item.receiverId },
                    onRemove = { scope.launch { outbox.remove(setOf(item.id)) } }
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.2f)
                )
            }
            TextButton(
                onClick = {
                    scope.launch {
                        outbox.extendRetries(System.currentTimeMillis())
                        OutboxWorker.schedule(context)
                        Toast.makeText(context, R.string.retrying, Toast.LENGTH_SHORT).show()
                    }
                },
                modifier = Modifier.align(Alignment.End).padding(horizontal = 8.dp)
            ) {
                Text(stringResource(R.string.btn_retry_now))
            }
        }
    }
}

/** [receiver]: the one it's for, null when there's no need to say it. */
@Composable
private fun PendingLinkRow(item: OutboxItem, receiver: PairedReceiver?, onRemove: () -> Unit) {
    // As in the Receiver's history
    val time = remember(item.createdAt) { SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date(item.createdAt)) }
    val status = when {
        !item.isRetried(System.currentTimeMillis()) -> R.string.pending_given_up
        item.isPublished -> R.string.pending_not_confirmed
        else -> R.string.pending_not_sent
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title.ifBlank { item.data.trim() },
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (receiver != null) {
                Text(
                    text = stringResource(R.string.pending_for, shownName(receiver)),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = stringResource(status, time),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        IconButton(onClick = onRemove) {
            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.remove_pending))
        }
    }
}
