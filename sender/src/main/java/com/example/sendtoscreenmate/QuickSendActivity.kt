package com.example.sendtoscreenmate

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.example.sendtoscreenmate.ui.theme.SendToScreenMateTheme
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class QuickSendActivity : ComponentActivity() {

    private val viewModel: QuickSendViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        // Set transparent theme programmatically just in case
        setTheme(R.style.Theme_SendToScreenMate_Transparent)
        window.setBackgroundDrawableResource(android.R.color.transparent)
        super.onCreate(savedInstanceState)

        if (viewModel.wasSentBefore) {
            finish()
            return
        }

        setContent {
            SendToScreenMateTheme {
                val choices = viewModel.choices
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            enabled = choices != null || viewModel.isPublished,
                        ) {
                            // Without choosing a Receiver nothing is sent
                            if (choices == null) {
                                Toast.makeText(this@QuickSendActivity, R.string.sent_ntfy, Toast.LENGTH_SHORT).show()
                            }
                            finish()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (choices != null) {
                        ReceiverChooser(choices, onChoose = viewModel::choose)
                    } else if (viewModel.isSending) {
                        SendingProgress()
                    }
                }
            }
        }
        lifecycleScope.launch {
            val result = viewModel.result.filterNotNull().first()
            result.showToast(this@QuickSendActivity)
            finish()
        }
        if (!viewModel.isStarted) handleIncomingData(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingData(intent)
    }

    @Composable
    private fun SendingProgress() {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp,
            modifier = Modifier.widthIn(min = 120.dp, max = 240.dp),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.padding(16.dp),
            ) {
                CircularProgressIndicator(modifier = Modifier.size(48.dp))
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(viewModel.statusText),
                    style = MaterialTheme.typography.labelMedium,
                    textAlign = TextAlign.Center,
                )
                if (viewModel.isPublished) {
                    Text(
                        text = stringResource(R.string.tap_to_close),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }

    private fun handleIncomingData(intent: Intent) {
        val fullText = intent.getStringExtra(Intent.EXTRA_TEXT) ?: ""
        val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT) ?: ""
        val dataString = intent.dataString ?: ""

        val message = when {
            // Shared text, e.g. a place from Google Maps
            intent.action == Intent.ACTION_SEND && fullText.isNotBlank() -> ShareParser.prepareSharedText(fullText, subject)
            // A geo: link opened or "navigated to" with this app
            dataString.startsWith("geo:") -> ShareParser.prepareGeoLink(dataString)
            else -> null
        }

        if (message != null) {
            viewModel.start(message)
        } else {
            Toast.makeText(this, getString(R.string.no_data_error), Toast.LENGTH_SHORT).show()
            finish()
        }
    }
}

/** Asks which Receiver to send to: a tap on its name sends. */
@Composable
private fun ReceiverChooser(receivers: List<PairedReceiver>, onChoose: (PairedReceiver) -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 8.dp,
        // A tap between two names, or on the title, must not close it as one outside does
        modifier = Modifier.padding(24.dp).width(280.dp).pointerInput(Unit) { detectTapGestures { } },
    ) {
        Column(modifier = Modifier.padding(vertical = 16.dp)) {
            Text(
                text = stringResource(R.string.send_to),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 24.dp),
            )
            Spacer(modifier = Modifier.height(8.dp))
            // They may be more than fit in height, above all with the phone on its side
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                for (receiver in receivers) {
                    Text(
                        text = shownName(receiver),
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.Button) { onChoose(receiver) }
                            .padding(horizontal = 24.dp, vertical = 16.dp),
                    )
                }
            }
        }
    }
}
