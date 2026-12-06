package com.example.receiver

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.receiver.ui.theme.ReceiverTheme
import kotlinx.coroutines.launch

/** Makes or edits a [HomeShortcut]: opened from the Shortcuts screen. */
class ShortcutEditorActivity : ComponentActivity() {

    companion object {
        private const val EXTRA_ID = "shortcutId"

        /** [id]: the shortcut to edit, null for a new one. */
        fun intent(context: Context, id: String?): Intent =
            Intent(context, ShortcutEditorActivity::class.java).putExtra(EXTRA_ID, id)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val id = intent.getStringExtra(EXTRA_ID)
        setContent {
            ReceiverTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    ShortcutEditor(id, onClose = ::finish)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShortcutEditor(id: String?, onClose: () -> Unit) {
    val context = LocalContext.current
    val repository = remember { ShortcutsRepository(context) }
    val scope = rememberCoroutineScope()
    val isNew = id == null
    // As saved (a new one: empty) and as edited. Null until loaded.
    var original by remember { mutableStateOf<HomeShortcut?>(null) }
    var draft by remember { mutableStateOf<HomeShortcut?>(null) }
    LaunchedEffect(id) {
        val loaded = id?.let { repository.get(it) } ?: HomeShortcut(HomeShortcut.newId(), name = "", destination = null)
        original = loaded
        draft = loaded
    }
    var showDestinationPicker by remember { mutableStateOf(false) }
    var showDiscardDialog by remember { mutableStateOf(false) }

    val shortcut = draft
    if (showDestinationPicker && shortcut != null) {
        DestinationPickerScreen(
            onPick = { destination ->
                // Named after the place, unless it has a name already
                draft = shortcut.copy(destination = destination, name = shortcut.name.ifBlank { destination.title })
                showDestinationPicker = false
            },
            onDismiss = { showDestinationPicker = false }
        )
        return
    }

    val hasChanges = shortcut != original
    fun close() {
        if (hasChanges) showDiscardDialog = true else onClose()
    }
    BackHandler(onBack = ::close)

    fun save() {
        val saved = shortcut?.copy(name = shortcut.name.trim()) ?: return
        scope.launch {
            repository.save(saved)
            // A new one goes on the Home screen right away; the launcher asks first
            if (isNew) HomeShortcuts.requestPin(context, saved) else HomeShortcuts.update(context, saved)
            onClose()
        }
    }

    Scaffold(
        modifier = Modifier.imePadding(),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (isNew) R.string.new_shortcut else R.string.edit_shortcut)) },
                navigationIcon = {
                    IconButton(onClick = ::close) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    TextButton(onClick = ::save, enabled = shortcut?.destination != null) {
                        Text(stringResource(R.string.save))
                    }
                }
            )
        }
    ) { padding ->
        if (shortcut == null) return@Scaffold // Loading
        Column(
            modifier = Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 32.dp)
        ) {
            OutlinedTextField(
                value = shortcut.name,
                onValueChange = { draft = shortcut.copy(name = it) },
                label = { Text(stringResource(R.string.shortcut_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            )

            SectionHeader(stringResource(R.string.shortcut_destination))
            SettingsGroupCard {
                DestinationRow(shortcut.destination, onChoose = { showDestinationPicker = true })
            }
        }
    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text(stringResource(R.string.discard_changes_title)) },
            confirmButton = {
                TextButton(onClick = onClose) { Text(stringResource(R.string.discard)) }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) { Text(stringResource(R.string.keep_editing)) }
            }
        )
    }
}

@Composable
private fun DestinationRow(destination: Destination?, onChoose: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        if (destination == null) {
            Text(
                stringResource(R.string.no_destination),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            Button(onClick = onChoose) { Text(stringResource(R.string.choose)) }
        } else {
            Icon(Icons.Default.Place, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    destination.title.ifBlank { stringResource(R.string.history_untitled) },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    destination.url,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            TextButton(onClick = onChoose) { Text(stringResource(R.string.change)) }
        }
    }
}
