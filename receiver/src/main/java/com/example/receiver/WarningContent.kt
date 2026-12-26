package com.example.receiver

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** A [text] about the place [title] that stays until OK is tapped. Shown by [ChooserOverlay.showWarning]. */
@Composable
fun WarningContent(title: String, text: String, onOk: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(CHOOSER_CARD_CORNER),
        color = MaterialTheme.colorScheme.background,
        // It makes the card stand out from what's behind it, e.g. a map
        shadowElevation = 12.dp,
        // Room for the shadow, which the window would cut
        modifier = Modifier.padding(24.dp).widthIn(max = 400.dp),
    ) {
        Column(
            modifier = Modifier.padding(24.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (title.isNotBlank()) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(16.dp))
            }
            Text(text = text, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Spacer(modifier = Modifier.height(24.dp))
            Button(
                onClick = onOk,
                shape = RoundedCornerShape(PLACE_OPTION_CORNER),
                modifier = Modifier.fillMaxWidth().height(68.dp),
            ) {
                Text(text = stringResource(android.R.string.ok), style = MaterialTheme.typography.titleLarge)
            }
        }
    }
}
