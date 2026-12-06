package com.example.receiver

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

// Where a RadioRow's label starts, after its radio button
private val RADIO_LABEL_START = 48.dp

/**
 * The choices for "Tapping the notification opens": the history, the favorites or one of the
 * [shortcuts] (null while loading), picked in a dialog. A shortcut since deleted shows as the history,
 * which is what the tap opens then.
 */
@Composable
fun NotificationTapSelector(tap: NotificationTap, shortcuts: List<HomeShortcut>?, onChange: (NotificationTap) -> Unit) {
    val context = LocalContext.current
    var isPickerShown by remember { mutableStateOf(false) }
    val shownTap = if (shortcuts == null) tap else tap.withShortcuts(shortcuts.map { it.id })
    val chosenShortcut = (shownTap as? NotificationTap.Shortcut)?.let { chosen -> shortcuts?.firstOrNull { it.id == chosen.id } }

    Column {
        RadioRow(
            label = stringResource(R.string.section_history),
            selected = shownTap == NotificationTap.History,
            onClick = { onChange(NotificationTap.History) }
        )
        RadioRow(
            label = stringResource(R.string.section_favorites),
            selected = shownTap == NotificationTap.Favorites,
            onClick = { onChange(NotificationTap.Favorites) }
        )
        RadioRow(
            label = stringResource(R.string.notification_opens_shortcut),
            selected = shownTap is NotificationTap.Shortcut,
            enabled = !shortcuts.isNullOrEmpty(),
            onClick = { isPickerShown = true }
        )
        if (chosenShortcut != null) {
            // Tapped, it lets another be chosen
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { isPickerShown = true }
                    .padding(start = RADIO_LABEL_START),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ShortcutIconImage(chosenShortcut.icon, size = 32.dp)
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = chosenShortcut.label(context),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { isPickerShown = true }) { Text(stringResource(R.string.change)) }
            }
        } else if (shortcuts != null && shortcuts.isEmpty()) {
            Text(
                text = stringResource(R.string.notification_opens_no_shortcuts),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = RADIO_LABEL_START)
            )
        }
    }

    if (isPickerShown && shortcuts != null) {
        ShortcutPickerDialog(
            shortcuts = shortcuts,
            selectedId = chosenShortcut?.id,
            onPick = { shortcut ->
                isPickerShown = false
                onChange(NotificationTap.Shortcut(shortcut.id))
            },
            onDismiss = { isPickerShown = false }
        )
    }
}

/** The shortcuts of the Shortcuts screen, as listed there, to pick one. */
@Composable
private fun ShortcutPickerDialog(
    shortcuts: List<HomeShortcut>,
    selectedId: String?,
    onPick: (HomeShortcut) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.choose_shortcut_title)) },
        text = {
            LazyColumn(modifier = Modifier.heightIn(max = 400.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(shortcuts, key = { it.id }) { shortcut ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPick(shortcut) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = shortcut.id == selectedId, onClick = { onPick(shortcut) })
                        ShortcutIconImage(shortcut.icon, size = 36.dp)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = shortcut.label(context),
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = shortcutSummary(shortcut),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.btn_cancel)) }
        }
    )
}
