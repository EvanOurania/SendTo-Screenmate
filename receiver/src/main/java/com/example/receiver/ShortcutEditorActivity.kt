package com.example.receiver

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.receiver.ui.theme.ReceiverTheme
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableColumn
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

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
    // A shortcut's own settings start from those of the app
    val appNavigatorSettings by remember { ReceiverRepository(context).navigatorSettings }.collectAsState(initial = NavigatorSettings())
    var showDestinationPicker by remember { mutableStateOf(false) }
    var editingSection by remember { mutableStateOf<SectionEdit?>(null) }
    var showDiscardDialog by remember { mutableStateOf(false) }
    var showPreview by remember { mutableStateOf(false) }
    var showIconPicker by remember { mutableStateOf(false) }
    // Here, so that the list is where it was when back from editing a section
    val listState = rememberLazyListState()
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        // Only the pages are items of the list: the sections move inside their page
        val current = draft ?: return@rememberReorderableLazyListState
        val fromIndex = current.pages.indexOfFirst { pageKey(it) == from.key }
        val toIndex = current.pages.indexOfFirst { pageKey(it) == to.key }
        if (fromIndex >= 0 && toIndex >= 0) draft = current.copy(pages = current.pages.moved(fromIndex, toIndex))
    }

    val shortcut = draft
    if (showDestinationPicker && shortcut != null) {
        DestinationPickerScreen(
            onPick = { destination ->
                // Named after the place, unless it has a name of its own
                val isNamedAfterPlace = shortcut.name.isBlank() || shortcut.name == shortcut.destination?.title
                draft = shortcut.copy(destination = destination, name = if (isNamedAfterPlace) destination.title else shortcut.name)
                showDestinationPicker = false
            },
            onDismiss = { showDestinationPicker = false }
        )
        return
    }
    if (showIconPicker && shortcut != null) {
        IconPickerScreen(
            initial = shortcut.icon,
            label = shortcut.label(context),
            onDone = { icon ->
                draft = shortcut.copy(icon = icon)
                showIconPicker = false
            },
            onDismiss = { showIconPicker = false }
        )
        return
    }
    val edit = editingSection
    if (edit != null && shortcut != null) {
        SectionEditorScreen(
            initial = edit.section,
            isNew = edit.sectionIndex == null,
            onDone = { section ->
                draft = shortcut.withSection(edit.pageIndex, edit.sectionIndex, section)
                editingSection = null
            },
            onDismiss = { editingSection = null }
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
                    TextButton(onClick = ::save, enabled = shortcut?.isComplete == true) {
                        Text(stringResource(R.string.save))
                    }
                }
            )
        },
        floatingActionButton = {
            if (shortcut?.kind == ShortcutKind.CHOOSER) {
                ExtendedFloatingActionButton(
                    onClick = { showPreview = true },
                    icon = { Icon(painterResource(R.drawable.ic_visibility), contentDescription = null) },
                    text = { Text(stringResource(R.string.preview)) }
                )
            }
        }
    ) { padding ->
        if (shortcut == null) return@Scaffold // Loading
        val pageLabels = shortcut.pages.mapIndexed { index, page ->
            if (page.title.isBlank()) stringResource(R.string.page_number, index + 1)
            else stringResource(R.string.page_number_titled, index + 1, page.title)
        }
        fun changeDraft(change: (HomeShortcut) -> HomeShortcut) {
            draft = draft?.let(change)
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.padding(padding),
            // Room at the end for the Preview button, so that it doesn't cover the last row
            contentPadding = PaddingValues(bottom = if (shortcut.kind == ShortcutKind.CHOOSER) 96.dp else 32.dp)
        ) {
            item(key = "name") {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButtonWithBadge(icon = shortcut.icon, onClick = { showIconPicker = true })
                    Spacer(modifier = Modifier.width(16.dp))
                    OutlinedTextField(
                        value = shortcut.name,
                        onValueChange = { draft = shortcut.copy(name = it) },
                        label = { Text(stringResource(R.string.shortcut_name)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item(key = "destination") {
                Column {
                    SectionHeader(stringResource(R.string.shortcut_destination))
                    SettingsGroupCard {
                        Column {
                            Column(modifier = Modifier.padding(vertical = 8.dp)) {
                                ChoiceRow(
                                    label = stringResource(R.string.shortcut_kind_place),
                                    selected = shortcut.kind == ShortcutKind.PLACE,
                                    onClick = { draft = shortcut.copy(kind = ShortcutKind.PLACE) }
                                )
                                ChoiceRow(
                                    label = stringResource(R.string.shortcut_kind_chooser),
                                    selected = shortcut.kind == ShortcutKind.CHOOSER,
                                    onClick = {
                                        // The first time, a page with the favorites
                                        val pages = shortcut.pages.ifEmpty { listOf(PlacePage(sections = listOf(PlaceSection(source = SectionSource.FAVORITES)))) }
                                        draft = shortcut.copy(kind = ShortcutKind.CHOOSER, pages = pages)
                                    }
                                )
                            }
                            EditorDivider()
                            when (shortcut.kind) {
                                ShortcutKind.PLACE -> DestinationRow(shortcut.destination, onChoose = { showDestinationPicker = true })
                                ShortcutKind.CHOOSER -> Column(modifier = Modifier.padding(vertical = 8.dp)) {
                                    CheckboxRow(
                                        label = stringResource(R.string.no_duplicates_overall),
                                        checked = shortcut.noDuplicates,
                                        onCheckedChange = { draft = shortcut.copy(noDuplicates = it) }
                                    )
                                    CheckboxRow(
                                        label = stringResource(R.string.hide_empty_pages),
                                        checked = shortcut.hideEmptyPages,
                                        onCheckedChange = { draft = shortcut.copy(hideEmptyPages = it) }
                                    )
                                    CheckboxRow(
                                        label = stringResource(R.string.compact_places),
                                        note = stringResource(R.string.compact_places_note),
                                        checked = shortcut.compactPlaces,
                                        onCheckedChange = { draft = shortcut.copy(compactPlaces = it) }
                                    )
                                    CheckboxRow(
                                        label = stringResource(R.string.no_scrolling),
                                        note = stringResource(R.string.no_scrolling_note),
                                        checked = shortcut.noScrolling,
                                        onCheckedChange = { draft = shortcut.copy(noScrolling = it) }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (shortcut.kind == ShortcutKind.CHOOSER) {
                itemsIndexed(shortcut.pages, key = { _, page -> pageKey(page) }) { pageIndex, page ->
                    val canMove = shortcut.pages.size > 1
                    ReorderableItem(reorderState, key = pageKey(page), enabled = canMove) { isDragging ->
                        PageEditor(
                            page = page,
                            pageIndex = pageIndex,
                            pageLabels = pageLabels,
                            isDragging = isDragging,
                            onChange = { changed ->
                                changeDraft { it.copy(pages = it.pages.map { old -> if (old.id == changed.id) changed else old }) }
                            },
                            onDelete = if (canMove) {
                                { changeDraft { it.copy(pages = it.pages.filter { old -> old.id != page.id }) } }
                            } else null,
                            onMoveSection = { sectionIndex, toPage ->
                                changeDraft { it.copy(pages = it.pages.withSectionMoved(pageIndex, sectionIndex, toPage)) }
                            },
                            onEditSection = { sectionIndex ->
                                editingSection = SectionEdit(pageIndex, sectionIndex, page.sections[sectionIndex])
                            },
                            onAddSection = { editingSection = SectionEdit(pageIndex, null, PlaceSection(source = SectionSource.FAVORITES)) },
                            dragHandle = if (canMove) {
                                { DragHandle(Modifier.draggableHandle()) }
                            } else null
                        )
                    }
                }

                item(key = "add-page") {
                    TextButton(
                        onClick = { changeDraft { it.copy(pages = it.pages + PlacePage()) } },
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.add_page))
                    }
                }
            }

            item(key = "auto-open") {
                Column {
                    SectionHeader(stringResource(R.string.section_auto_open))
                    SettingsGroupCard {
                        Column {
                            Column(modifier = Modifier.padding(vertical = 8.dp)) {
                                ChoiceRow(
                                    label = stringResource(R.string.shortcut_apps_as_settings),
                                    selected = shortcut.navigator == null,
                                    onClick = { draft = shortcut.copy(navigator = null) }
                                )
                                ChoiceRow(
                                    label = stringResource(R.string.shortcut_apps_custom),
                                    selected = shortcut.navigator != null,
                                    onClick = { if (shortcut.navigator == null) draft = shortcut.copy(navigator = appNavigatorSettings) }
                                )
                            }
                            val navigator = shortcut.navigator
                            if (navigator != null) {
                                EditorDivider()
                                NavigatorSettingsEditor(
                                    settings = navigator,
                                    onChange = { changed -> draft = draft?.copy(navigator = changed) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showPreview && shortcut != null) {
        PlaceChooserPreview(shortcut, onClose = { showPreview = false })
    }

    if (showDiscardDialog) {
        DiscardChangesDialog(onDiscard = onClose, onKeepEditing = { showDiscardDialog = false })
    }
}

/** The section being made or edited ([sectionIndex] null: a new one), in the page [pageIndex]. */
private data class SectionEdit(val pageIndex: Int, val sectionIndex: Int?, val section: PlaceSection)

private fun HomeShortcut.withPage(index: Int, change: (PlacePage) -> PlacePage) =
    copy(pages = pages.mapIndexed { i, page -> if (i == index) change(page) else page })

/** [sectionIndex] null: added at the end of the page. */
private fun HomeShortcut.withSection(pageIndex: Int, sectionIndex: Int?, section: PlaceSection) = withPage(pageIndex) { page ->
    page.copy(sections = if (sectionIndex == null) page.sections + section else page.sections.mapIndexed { i, old -> if (i == sectionIndex) section else old })
}

@Composable
private fun EditorDivider() =
    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.2f))

private fun pageKey(page: PlacePage) = "page:${page.id}"

/**
 * A page of a place chooser: its title and its sections, which are dragged among themselves or moved
 * to another page from their menu. [onDelete] and [dragHandle] (to drag it among the other pages):
 * null when it's the only one.
 */
@Composable
private fun PageEditor(
    page: PlacePage,
    pageIndex: Int,
    pageLabels: List<String>,
    isDragging: Boolean,
    onChange: (PlacePage) -> Unit,
    onDelete: (() -> Unit)?,
    onMoveSection: (sectionIndex: Int, toPage: Int) -> Unit,
    onEditSection: (sectionIndex: Int) -> Unit,
    onAddSection: () -> Unit,
    dragHandle: (@Composable () -> Unit)?,
) {
    // The dragged sections are put in their place once dropped: with the page as it is then
    val currentPage by rememberUpdatedState(page)
    val currentOnChange by rememberUpdatedState(onChange)
    // Lifted while dragged, and opaque over the others
    val elevation by animateDpAsState(if (isDragging) 8.dp else 0.dp, label = "pageElevation")
    Surface(color = MaterialTheme.colorScheme.background, shadowElevation = elevation, shape = RoundedCornerShape(16.dp)) {
        Column(modifier = Modifier.padding(bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Box(modifier = Modifier.weight(1f)) {
                    SectionHeader(stringResource(R.string.page_number, pageIndex + 1))
                }
                if (onDelete != null) {
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.delete_page))
                    }
                }
                if (dragHandle != null) {
                    Box(modifier = Modifier.padding(end = 16.dp)) { dragHandle() }
                }
            }
            SettingsGroupCard {
                Column {
                    OutlinedTextField(
                        value = page.title,
                        onValueChange = { title -> onChange(page.copy(title = title)) },
                        label = { Text(stringResource(R.string.page_title_hint)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(16.dp)
                    )
                    if (page.sections.isEmpty()) {
                        Text(
                            stringResource(R.string.no_sections),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                    }
                    // Opaque, as the card looks, while dragged over the others
                    val draggedColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f).compositeOver(MaterialTheme.colorScheme.background)
                    ReorderableColumn(
                        list = page.sections,
                        onSettle = { from, to ->
                            currentOnChange(currentPage.copy(sections = currentPage.sections.moved(from, to)))
                        }
                    ) { sectionIndex, section, isSectionDragging ->
                        key(section.id) {
                            ReorderableItem {
                                val sectionElevation by animateDpAsState(if (isSectionDragging) 4.dp else 0.dp, label = "sectionElevation")
                                Surface(
                                    color = if (isSectionDragging) draggedColor else Color.Transparent,
                                    shadowElevation = sectionElevation
                                ) {
                                    SectionRow(
                                        section,
                                        pageIndex = pageIndex,
                                        pageLabels = pageLabels,
                                        onClick = { onEditSection(sectionIndex) },
                                        onMoveTo = { toPage -> onMoveSection(sectionIndex, toPage) },
                                        onDelete = { onChange(page.copy(sections = page.sections.filterIndexed { i, _ -> i != sectionIndex })) },
                                        dragHandle = if (page.sections.size > 1) {
                                            { DragHandle(Modifier.draggableHandle()) }
                                        } else null
                                    )
                                }
                            }
                        }
                    }
                    TextButton(onClick = onAddSection, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.add_section))
                    }
                }
            }
        }
    }
}

/** The place chooser as the shortcut will show it, with the places there are now. Tapping one doesn't open it. */
@Composable
private fun PlaceChooserPreview(shortcut: HomeShortcut, onClose: () -> Unit) {
    val context = LocalContext.current
    val sources by produceState<PlaceSources?>(null) { value = PlaceSources.load(context) }
    val loaded = sources ?: return
    val pages = remember(shortcut, loaded) { shortcut.shownPages(loaded) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        PlaceChooserContent(
            title = shortcut.label(context),
            pages = pages,
            icons = loaded.icons,
            compact = shortcut.compactPlaces,
            scrolls = !shortcut.noScrolling,
            onPick = { Toast.makeText(context, R.string.preview_pick_note, Toast.LENGTH_SHORT).show() },
            onClose = onClose
        )
    }
}

/** Leaving an editor with changes that aren't saved. */
@Composable
fun DiscardChangesDialog(onDiscard: () -> Unit, onKeepEditing: () -> Unit) {
    AlertDialog(
        onDismissRequest = onKeepEditing,
        title = { Text(stringResource(R.string.discard_changes_title)) },
        confirmButton = {
            TextButton(onClick = onDiscard) { Text(stringResource(R.string.discard)) }
        },
        dismissButton = {
            TextButton(onClick = onKeepEditing) { Text(stringResource(R.string.keep_editing)) }
        }
    )
}

/** The icon of a shortcut or a favorite as on the Home screen, with a pencil: tapping it changes it. */
@Composable
fun IconButtonWithBadge(icon: ShortcutIcon?, onClick: () -> Unit) {
    val description = stringResource(R.string.change_icon)
    Box(
        modifier = Modifier
            .size(60.dp)
            // A round ripple, without cutting the pencil as a clip would
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(bounded = false, radius = 30.dp),
                role = Role.Button,
                onClick = onClick
            )
            .semantics { contentDescription = description }
    ) {
        ShortcutIconImage(icon, size = 56.dp, modifier = Modifier.align(Alignment.Center))
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .size(24.dp)
                // A ring of the background around it, apart from the icon
                .background(MaterialTheme.colorScheme.background, CircleShape)
                .padding(2.dp)
                .background(MaterialTheme.colorScheme.primary, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.Edit, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(14.dp))
        }
    }
}

/** A radio button with its label. */
@Composable
fun ChoiceRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(12.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(top = 8.dp, bottom = 8.dp, end = 8.dp))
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
            // Not saved with the shortcut: for a short link Google Maps is asked again
            val place by produceState<LinkPlace?>(null, destination.url) { value = LinkPlace.find(destination.url) }
            Icon(Icons.Default.Place, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    destination.title.ifBlank { stringResource(untitledLabel(destination.url)) },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                SavedLinkAddress(place?.address(destination.title))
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
