package com.example.receiver

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private const val MAX_LIMIT = 50

/**
 * Makes or edits a [PlaceSection]: a page of the shortcut editor, in place of it. Back cancels,
 * "Done" hands it to [onDone].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SectionEditorScreen(initial: PlaceSection, isNew: Boolean, onDone: (PlaceSection) -> Unit, onDismiss: () -> Unit) {
    var section by remember { mutableStateOf(initial) }
    var showDestinationPicker by remember { mutableStateOf(false) }
    // Here, to be where it was when back from choosing a place
    val scrollState = rememberScrollState()
    if (showDestinationPicker) {
        DestinationPickerScreen(
            onPick = { place ->
                section = section.copy(places = section.places + place)
                showDestinationPicker = false
            },
            onDismiss = { showDestinationPicker = false }
        )
        return
    }

    BackHandler(onBack = onDismiss)
    Scaffold(
        modifier = Modifier.imePadding(),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (isNew) R.string.new_section else R.string.edit_section)) },
                navigationIcon = {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.btn_cancel))
                    }
                },
                actions = {
                    val complete = section.source != SectionSource.CHOSEN || section.places.isNotEmpty()
                    TextButton(onClick = { onDone(section.copy(title = section.title.trim())) }, enabled = complete) {
                        Text(stringResource(R.string.done))
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .verticalScroll(scrollState)
                .padding(bottom = 32.dp)
        ) {
            OutlinedTextField(
                value = section.title,
                onValueChange = { section = section.copy(title = it) },
                label = { Text(stringResource(R.string.section_title_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            )

            SectionHeader(stringResource(R.string.section_shows))
            SettingsGroupCard {
                Column(modifier = Modifier.padding(vertical = 8.dp)) {
                    for (source in SectionSource.entries) {
                        SourceRow(source, section.iconColor, selected = source == section.source) {
                            section = section.copy(
                                source = source,
                                // A number already chosen stays
                                limit = if (section.limit != null && source.defaultLimit != null) section.limit else source.defaultLimit,
                                noDuplicates = source.canHaveDuplicates,
                            )
                        }
                    }
                }
            }

            if (section.source == SectionSource.CHOSEN) {
                SectionHeader(stringResource(R.string.source_chosen))
                SettingsGroupCard {
                    Column(modifier = Modifier.padding(vertical = 8.dp)) {
                        section.places.forEachIndexed { index, place ->
                            ChosenPlaceRow(place, section.iconColor, onRemove = {
                                section = section.copy(places = section.places.filterIndexed { i, _ -> i != index })
                            })
                        }
                        TextButton(onClick = { showDestinationPicker = true }, modifier = Modifier.padding(horizontal = 8.dp)) {
                            Icon(Icons.Default.Add, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.add_place))
                        }
                    }
                }
            } else {
                SectionHeader(stringResource(R.string.section_how_many))
                SettingsGroupCard {
                    Column(modifier = Modifier.padding(vertical = 8.dp)) {
                        ChoiceRow(
                            label = stringResource(R.string.limit_all),
                            selected = section.limit == null,
                            onClick = { section = section.copy(limit = null) }
                        )
                        LimitRow(section, onLimitChange = { section = section.copy(limit = it) })
                        if (section.source.canHaveDuplicates) {
                            CheckboxRow(
                                label = stringResource(R.string.no_duplicates),
                                checked = section.noDuplicates,
                                onCheckedChange = { section = section.copy(noDuplicates = it) }
                            )
                        }
                    }
                }
            }

            SectionHeader(stringResource(R.string.section_icon_color))
            SettingsGroupCard {
                Column(modifier = Modifier.padding(vertical = 16.dp)) {
                    Text(
                        stringResource(R.string.section_icon_color_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
                    )
                    ColorChoice(
                        section.iconColor,
                        onChoose = { section = section.copy(iconColor = it) },
                        onChooseNone = { section = section.copy(iconColor = null) },
                        themeNote = null
                    )
                }
            }
        }
    }
}

@Composable
private fun SourceRow(source: SectionSource, iconColor: IconColor?, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(12.dp))
        PlaceIcon(icon = null, fallback = sourceIcon(source), fallbackColor = iconColor)
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(stringResource(source.label), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(source.note), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** "The first 5", with buttons for more or fewer. */
@Composable
private fun LimitRow(section: PlaceSection, onLimitChange: (Int) -> Unit) {
    val limit = section.limit
    val shown = limit ?: section.source.defaultLimit ?: 5
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(selected = limit != null, onClick = { onLimitChange(shown) }, role = Role.RadioButton)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = limit != null, onClick = null, modifier = Modifier.padding(12.dp))
        Text(
            stringResource(if (section.source.newestFirst) R.string.limit_last else R.string.limit_first, shown),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f)
        )
        IconButton(onClick = { onLimitChange(shown - 1) }, enabled = shown > 1) {
            Icon(painterResource(R.drawable.ic_remove), contentDescription = stringResource(R.string.decrease))
        }
        Text(shown.toString(), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 24.dp))
        IconButton(onClick = { onLimitChange(shown + 1) }, enabled = shown < MAX_LIMIT) {
            Icon(Icons.Default.Add, contentDescription = stringResource(R.string.increase))
        }
    }
}

@Composable
fun CheckboxRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit, note: String? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = checked, onValueChange = onCheckedChange, role = Role.Checkbox)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked = checked, onCheckedChange = null, modifier = Modifier.padding(12.dp))
        // As far from the card's edge as the checkbox
        Column(modifier = Modifier.weight(1f).padding(top = 8.dp, bottom = 8.dp, end = 8.dp)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (note != null) Text(note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ChosenPlaceRow(place: Destination, iconColor: IconColor?, onRemove: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PlaceIcon(icon = null, fallback = sourceIcon(SectionSource.CHOSEN), fallbackColor = iconColor)
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            place.title.ifBlank { place.url },
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        IconButton(onClick = onRemove) {
            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.remove_place))
        }
    }
}

/** Also of the section's places, in the place chooser. */
@Composable
fun sourceIcon(source: SectionSource): Painter = when (source) {
    SectionSource.CHOSEN -> rememberVectorPainter(Icons.Default.Place)
    SectionSource.FAVORITES -> rememberVectorPainter(Icons.Default.Star)
    SectionSource.PINNED_FAVORITES -> painterResource(R.drawable.ic_push_pin)
    SectionSource.RECENTLY_OPENED -> painterResource(R.drawable.ic_schedule)
    SectionSource.HISTORY -> painterResource(R.drawable.ic_history)
    SectionSource.MOST_USED -> painterResource(R.drawable.ic_trending_up)
}

/** E.g. "The last 5 · No duplicates", or "3 places". */
@Composable
fun sectionSummary(section: PlaceSection): String {
    val limit = section.limit
    val count = when {
        section.source == SectionSource.CHOSEN -> pluralStringResource(R.plurals.chosen_places_count, section.places.size, section.places.size)
        limit == null -> stringResource(R.string.limit_all)
        section.source.newestFirst -> stringResource(R.string.limit_last, limit)
        else -> stringResource(R.string.limit_first, limit)
    }
    return if (section.source.canHaveDuplicates && section.noDuplicates) "$count · ${stringResource(R.string.no_duplicates)}" else count
}

/**
 * A section in the shortcut editor: tap to edit it. Its menu moves it to the end of another page
 * ([pageLabels]: the names of all the pages, its own being [pageIndex]) or deletes it.
 * [dragHandle]: to drag it among the sections of its page.
 */
@Composable
fun SectionRow(
    section: PlaceSection,
    pageIndex: Int,
    pageLabels: List<String>,
    onClick: () -> Unit,
    onMoveTo: (pageIndex: Int) -> Unit,
    onDelete: () -> Unit,
    dragHandle: (@Composable () -> Unit)? = null,
) {
    val sourceLabel = stringResource(section.source.label)
    var showMenu by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PlaceIcon(icon = null, fallback = sourceIcon(section.source), fallbackColor = section.iconColor)
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(section.title.ifBlank { sourceLabel }, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val summary = sectionSummary(section)
            Text(
                if (section.title.isBlank()) summary else "$sourceLabel · $summary",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Box {
            IconButton(onClick = { showMenu = true }) {
                Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.more_options))
            }
            DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                pageLabels.forEachIndexed { index, label ->
                    if (index != pageIndex) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.move_to_page, label)) },
                            leadingIcon = { Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null) },
                            onClick = {
                                showMenu = false
                                onMoveTo(index)
                            }
                        )
                    }
                }
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.delete_section)) },
                    leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
                    onClick = {
                        showMenu = false
                        onDelete()
                    }
                )
            }
        }
        dragHandle?.invoke()
    }
}

/** Press and drag to move what it's in: give it the library's draggableHandle modifier. */
@Composable
fun DragHandle(modifier: Modifier) {
    IconButton(onClick = {}, modifier = modifier) {
        Icon(
            painterResource(R.drawable.ic_drag_handle),
            contentDescription = stringResource(R.string.drag_to_move),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
