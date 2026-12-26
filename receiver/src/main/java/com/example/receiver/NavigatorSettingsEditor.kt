package com.example.receiver

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * The settings' section "Navigation Apps and Auto-Open", also for a shortcut's own settings.
 * The apps added from those that take shares are the same everywhere: removing one takes it out
 * of the shortcuts too.
 */
@Composable
fun NavigatorSettingsEditor(
    settings: NavigatorSettings,
    onChange: (NavigatorSettings) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember { ReceiverRepository(context) }
    val shareApps by repository.shareApps.collectAsState(initial = emptySet())
    // The apps besides Google Maps and Waze that can open each kind of location
    val otherMapsApps by produceState(emptyList<OtherApp>()) {
        value = NavigatorLauncher.findOtherApps(context, NavigatorLauncher.GOOGLE_MAPS_SAMPLE_LINKS)
    }
    val otherGeoApps by produceState(emptyList<OtherApp>()) {
        value = NavigatorLauncher.findOtherApps(context, listOf(NavigatorLauncher.GEO_SAMPLE_LINK))
    }
    fun addShareApp(app: String) {
        scope.launch { repository.addShareApp(app) }
    }

    fun removeShareApp(app: String) {
        scope.launch {
            repository.removeShareApp(app)
            ShortcutsRepository(context).removeApp(app)
        }
        onChange(settings.withoutApp(app))
    }

    @Composable
    fun Divider() = HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.2f))

    Column(modifier = modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        DelaySlider(settings.delaySeconds, onChange = { onChange(settings.copy(delaySeconds = it)) })
        SwitchRow(
            label = stringResource(R.string.compact_chooser),
            note = stringResource(R.string.compact_chooser_note),
            checked = settings.isChooserCompact,
            onCheckedChange = { onChange(settings.copy(isChooserCompact = it)) }
        )
        Divider()

        Text(stringResource(R.string.auto_open_maps_label), style = MaterialTheme.typography.titleSmall)
        ChooserAppsSelector(
            shownApps = settings.mapsApps,
            defaultApp = settings.mapsDefaultApp,
            otherApps = otherMapsApps,
            shareApps = shareApps,
            onAddShareApp = ::addShareApp,
            onRemoveShareApp = ::removeShareApp,
            onShownAppsChange = { onChange(settings.copy(mapsApps = it)) },
            onDefaultAppChange = { onChange(settings.copy(mapsDefaultApp = it)) }
        )

        Divider()

        Text(stringResource(R.string.auto_open_geo_label), style = MaterialTheme.typography.titleSmall)
        ChooserAppsSelector(
            shownApps = settings.geoApps,
            defaultApp = settings.geoDefaultApp,
            otherApps = otherGeoApps,
            shareApps = shareApps,
            onAddShareApp = ::addShareApp,
            onRemoveShareApp = ::removeShareApp,
            onShownAppsChange = { onChange(settings.copy(geoApps = it)) },
            onDefaultAppChange = { onChange(settings.copy(geoDefaultApp = it)) }
        )

        Divider()

        // Waze only: its link is built here, while Google Maps and the other apps get
        // the link as it is, with routes whole
        Text(stringResource(R.string.app_waze), style = MaterialTheme.typography.titleSmall)
        SwitchRow(
            label = stringResource(R.string.waze_start_navigation),
            note = stringResource(R.string.waze_start_navigation_note),
            checked = settings.wazeStartNavigation,
            onCheckedChange = { onChange(settings.copy(wazeStartNavigation = it)) }
        )
        // Routes come only as Google Maps links
        Text(stringResource(R.string.waze_route_label), style = MaterialTheme.typography.bodyLarge)
        Column {
            for (firstStop in listOf(false, true)) {
                RadioRow(
                    label = stringResource(if (firstStop) R.string.waze_route_first_stop else R.string.waze_route_destination),
                    selected = settings.wazeRouteFirstStop == firstStop,
                    onClick = { onChange(settings.copy(wazeRouteFirstStop = firstStop)) }
                )
            }
        }
    }
}

@Composable
private fun SwitchRow(label: String, note: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/** Seconds before the default app opens by itself: [onChange] once the finger is lifted, not at every step. */
@Composable
private fun DelaySlider(seconds: Int, onChange: (Int) -> Unit, modifier: Modifier = Modifier) {
    var delay by remember(seconds) { mutableIntStateOf(seconds) }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(pluralStringResource(R.plurals.auto_open_delay_label, delay, delay), style = MaterialTheme.typography.bodyLarge)
        Slider(
            value = delay.toFloat(),
            onValueChange = { delay = it.roundToInt() },
            onValueChangeFinished = { onChange(delay) },
            valueRange = 0f..30f,
            steps = 29 // 29 stops between the ends = one per second
        )
    }
}
