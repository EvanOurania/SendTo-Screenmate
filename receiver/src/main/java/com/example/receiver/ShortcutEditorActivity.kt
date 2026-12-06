package com.example.receiver

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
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
    // A shortcut's own settings start from those of the app
    val appNavigatorSettings by remember { ReceiverRepository(context).navigatorSettings }.collectAsState(initial = NavigatorSettings())
    var showDestinationPicker by remember { mutableStateOf(false) }
    var editingSection by remember { mutableStateOf<SectionEdit?>(null) }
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
                        ShortcutKind.CHOOSER -> CheckboxRow(
                            label = stringResource(R.string.no_duplicates_overall),
                            checked = shortcut.noDuplicates,
                            onCheckedChange = { draft = shortcut.copy(noDuplicates = it) }
                        )
                    }
                }
            }

            if (shortcut.kind == ShortcutKind.CHOOSER) {
                PagesEditor(
                    pages = shortcut.pages,
                    onPagesChange = { draft = shortcut.copy(pages = it) },
                    onEditSection = { pageIndex, sectionIndex ->
                        editingSection = SectionEdit(pageIndex, sectionIndex, shortcut.pages[pageIndex].sections[sectionIndex])
                    },
                    onAddSection = { pageIndex -> editingSection = SectionEdit(pageIndex, null, PlaceSection(source = SectionSource.FAVORITES)) }
                )
            }

            SectionHeader(stringResource(R.string.section_auto_open))
            SettingsGroupCard {
                Column {
                    // Its own, also with the apps of the settings
                    DelaySlider(
                        seconds = shortcut.delaySeconds,
                        onChange = { seconds -> draft = draft?.copy(delaySeconds = seconds) },
                        modifier = Modifier.padding(16.dp)
                    )
                    EditorDivider()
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
                            onChange = { changed -> draft = draft?.copy(navigator = changed) },
                            showDelay = false // The shortcut's own, above
                        )
                    }
                }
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

/** The pages of a place chooser, each with its title and sections. */
@Composable
private fun PagesEditor(
    pages: List<PlacePage>,
    onPagesChange: (List<PlacePage>) -> Unit,
    onEditSection: (pageIndex: Int, sectionIndex: Int) -> Unit,
    onAddSection: (pageIndex: Int) -> Unit,
) {
    fun changePage(index: Int, change: (PlacePage) -> PlacePage) =
        onPagesChange(pages.mapIndexed { i, page -> if (i == index) change(page) else page })

    pages.forEachIndexed { pageIndex, page ->
        Row(verticalAlignment = Alignment.Bottom) {
            Box(modifier = Modifier.weight(1f)) {
                SectionHeader(stringResource(R.string.page_number, pageIndex + 1))
            }
            if (pages.size > 1) {
                IconButton(onClick = { onPagesChange(pages.filterIndexed { i, _ -> i != pageIndex }) }, modifier = Modifier.padding(end = 16.dp)) {
                    Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.delete_page))
                }
            }
        }
        SettingsGroupCard {
            Column {
                OutlinedTextField(
                    value = page.title,
                    onValueChange = { title -> changePage(pageIndex) { it.copy(title = title) } },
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
                page.sections.forEachIndexed { sectionIndex, section ->
                    SectionRow(
                        section,
                        onClick = { onEditSection(pageIndex, sectionIndex) },
                        onDelete = { changePage(pageIndex) { it.copy(sections = it.sections.filterIndexed { i, _ -> i != sectionIndex }) } }
                    )
                }
                TextButton(onClick = { onAddSection(pageIndex) }, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.add_section))
                }
            }
        }
    }
    TextButton(onClick = { onPagesChange(pages + PlacePage()) }, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Icon(Icons.Default.Add, contentDescription = null)
        Spacer(modifier = Modifier.width(8.dp))
        Text(stringResource(R.string.add_page))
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
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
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
