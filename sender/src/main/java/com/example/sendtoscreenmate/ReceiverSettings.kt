package com.example.sendtoscreenmate

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The pairing with the Receivers. With only one it's all there is, plus a button to add another; with
 * more there's also a list to pick the one to change, which then has a name and can be removed.
 */
@Composable
fun ReceiverSettings(repository: WebhookRepository) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val receivers by repository.receivers.collectAsState(initial = emptyList())
    // The one shown, with its fields as they're typed. Read from storage only when another one is
    // picked or scanned: reading it again after every save would overwrite what the user is still
    // typing (lost characters, jumping cursor)
    var edited by remember { mutableStateOf<PairedReceiver?>(null) }
    LaunchedEffect(Unit) {
        val lastUsedId = repository.sendTargets.first().lastUsed.id
        edited = repository.receivers.first().firstOrNull { it.id == lastUsedId }
    }
    var showAddDialog by remember { mutableStateOf(false) }
    var showRemoveDialog by remember { mutableStateOf(false) }

    /** [receiverId]: the one paired again, null to add one. */
    fun savePairing(pairing: Pairing, receiverId: String?) {
        scope.launch {
            val pairedBefore = repository.receivers.first().filter { it.isPaired }.map { it.id }
            val paired = repository.pair(pairing, receiverId)
            edited = paired
            // Not the one asked for: the QR code is of a Receiver that was there already
            val isOther = paired.id != receiverId && paired.id in pairedBefore
            Toast.makeText(context, if (isOther) R.string.receiver_already_paired else R.string.save_success_ntfy, Toast.LENGTH_SHORT).show()
            // Its links that were waiting can now arrive
            OutboxWorker.scheduleIfPending(context)
        }
    }

    val scanToPair = rememberQrScanner { savePairing(it, edited?.id) }
    val scanToAdd = rememberQrScanner { savePairing(it, receiverId = null) }
    // Nothing until both are loaded
    val current = edited?.takeIf { receivers.isNotEmpty() } ?: return
    val hasMore = receivers.size > 1

    if (hasMore) {
        SectionHeader(stringResource(R.string.section_receivers))
        SettingsGroupCard {
            Column(modifier = Modifier.padding(vertical = 8.dp).selectableGroup()) {
                for (receiver in receivers) {
                    ReceiverRow(shownName(receiver), selected = receiver.id == current.id, onClick = { edited = receiver })
                }
                AddReceiverButton(onClick = { showAddDialog = true })
            }
        }
    }

    SectionHeader(stringResource(R.string.section_configuration))
    SettingsGroupCard {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (hasMore) {
                OutlinedTextField(
                    value = current.name,
                    onValueChange = { name ->
                        edited = current.copy(name = name)
                        scope.launch { repository.updateReceiver(current.id) { it.copy(name = name) } }
                    },
                    label = { Text(stringResource(R.string.receiver_name_label)) },
                    // The name it has until it's given one
                    placeholder = { Text(stringResource(R.string.receiver_default_name, current.number)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
            }
            PairingEditor(
                receiver = current,
                onScan = scanToPair,
                onChange = { changed, save ->
                    edited = changed
                    if (save != null) scope.launch { repository.updateReceiver(current.id, save) }
                }
            )
            if (hasMore) {
                TextButton(
                    onClick = { showRemoveDialog = true },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.remove_receiver))
                }
            }
        }
        // Not before the first one is paired
        if (!hasMore && current.isPaired) AddReceiverButton(onClick = { showAddDialog = true })
    }

    if (showAddDialog) {
        AddReceiverDialog(
            onScan = scanToAdd,
            onType = { scope.launch { edited = repository.addUnpairedReceiver() } },
            onDismiss = { showAddDialog = false }
        )
    }
    if (showRemoveDialog) {
        RemoveReceiverDialog(
            name = shownName(current),
            onRemove = {
                scope.launch {
                    MessageSender.removeReceiver(repository, OutboxRepository(context), current.id)
                    edited = repository.receivers.first().first()
                }
            },
            onDismiss = { showRemoveDialog = false }
        )
    }
}

/**
 * What the QR code fills in, which can also be typed. [onChange] gets [receiver] as it's shown from now
 * on and, when there's something to save, the change to make to the saved one.
 */
@Composable
private fun PairingEditor(
    receiver: PairedReceiver,
    onScan: () -> Unit,
    onChange: (PairedReceiver, save: ((PairedReceiver) -> PairedReceiver)?) -> Unit,
) {
    Button(
        onClick = onScan,
        // As the Receiver's "Generate Topic and Key"
        modifier = Modifier.fillMaxWidth().height(56.dp),
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
        shape = RoundedCornerShape(16.dp)
    ) {
        Text(
            text = stringResource(R.string.scan_qr),
            textAlign = TextAlign.Center
        )
    }

    OutlinedTextField(
        value = receiver.serverUrl,
        onValueChange = { server -> onChange(receiver.copy(serverUrl = server)) { it.copy(serverUrl = server) } },
        label = { Text(stringResource(R.string.ntfy_server_label)) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true
    )
    OutlinedTextField(
        value = receiver.topic,
        onValueChange = { topic -> onChange(receiver.copy(topic = topic)) { it.copy(topic = topic) } },
        label = { Text(stringResource(R.string.ntfy_topic_label)) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true
    )

    // As the Receiver shows it in its settings, for a phone that can't scan its QR code
    val typedKey = receiver.secretKey.filterNot { it.isWhitespace() }
    val isKeyInvalid = typedKey.isNotEmpty() && !CryptoManager.isValidKey(typedKey)
    OutlinedTextField(
        value = receiver.secretKey,
        onValueChange = { text ->
            // Only a key that can encrypt: until it's whole, the one before stays
            val newKey = text.filterNot { it.isWhitespace() }
            val isSaved = newKey.isEmpty() || CryptoManager.isValidKey(newKey)
            onChange(receiver.copy(secretKey = text), if (isSaved) ({ it.copy(secretKey = newKey) }) else null)
        },
        label = { Text(stringResource(R.string.encryption_key)) },
        singleLine = true,
        textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace),
        isError = isKeyInvalid,
        supportingText = if (isKeyInvalid) {
            { Text(stringResource(R.string.invalid_key)) }
        } else {
            null
        },
        // A password keyboard: no suggestions, and the keyboard doesn't learn the key
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth()
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(stringResource(R.string.encryption_label), style = MaterialTheme.typography.bodyLarge)
        Switch(
            checked = receiver.isEncryptionEnabled,
            onCheckedChange = { isOn -> onChange(receiver.copy(isEncryptionEnabled = isOn)) { it.copy(isEncryptionEnabled = isOn) } }
        )
    }
}

/** One of the Receivers to change. */
@Composable
private fun ReceiverRow(name: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = name,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        // The whole row is the button. In line with those of the service, which have more room around them
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(14.dp))
    }
}

@Composable
private fun AddReceiverButton(onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp)) {
        Text(stringResource(R.string.add_receiver))
    }
}

/** By scanning its QR code or, on a phone that can't, by typing what the Receiver shows. */
@Composable
private fun AddReceiverDialog(onScan: () -> Unit, onType: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.add_receiver)) },
        text = { Text(stringResource(R.string.add_receiver_msg)) },
        confirmButton = {
            Button(onClick = { onDismiss(); onScan() }) { Text(stringResource(R.string.add_receiver_scan)) }
        },
        dismissButton = {
            TextButton(onClick = { onDismiss(); onType() }) { Text(stringResource(R.string.add_receiver_type)) }
        }
    )
}

@Composable
private fun RemoveReceiverDialog(name: String, onRemove: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.remove_receiver_title, name), maxLines = 3, overflow = TextOverflow.Ellipsis) },
        text = { Text(stringResource(R.string.remove_receiver_msg)) },
        confirmButton = {
            Button(onClick = { onDismiss(); onRemove() }) { Text(stringResource(R.string.btn_remove)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.btn_cancel)) }
        }
    )
}

/** Returns what opens the camera on the Receiver's QR code; other QR codes are ignored. */
@Composable
private fun rememberQrScanner(onScanned: (Pairing) -> Unit): () -> Unit {
    val scanPrompt = stringResource(R.string.scan_qr)
    val launcher = rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.let { Pairing.fromQrCode(it) }?.let(onScanned)
    }
    return {
        val options = ScanOptions().apply {
            setDesiredBarcodeFormats(ScanOptions.QR_CODE)
            setPrompt(scanPrompt)
            setBeepEnabled(false)
            setOrientationLocked(true)
            captureActivity = CaptureActivityPortrait::class.java
        }
        launcher.launch(options)
    }
}
