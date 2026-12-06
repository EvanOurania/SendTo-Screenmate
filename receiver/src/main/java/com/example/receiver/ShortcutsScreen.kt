package com.example.receiver

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// The colors of the shortcuts' icon on the Home screen (res/mipmap-anydpi-v26/ic_shortcut_place.xml)
private val SHORTCUT_ICON_BACKGROUND = Color.White
private val SHORTCUT_ICON_COLOR = Color(0xFF36808A)

/**
 * The shortcuts built in the app ([HomeShortcut]), the newest first. Each says whether it's on the
 * Home screen, or can be put there. Tapping one edits it in [ShortcutEditorActivity]; swiping it to the
 * right deletes it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShortcutsScreen(navigationPadding: PaddingValues, snackbarHostState: SnackbarHostState) {
    val context = LocalContext.current
    val repository = remember { ShortcutsRepository(context) }
    // Null until loaded, so that "no shortcuts" doesn't flash at startup
    val loadedShortcuts by repository.shortcuts.collectAsState(initial = null)
    val shortcuts = loadedShortcuts.orEmpty()
    val scope = rememberCoroutineScope()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val deletedMessage = stringResource(R.string.shortcut_deleted)
    val undoLabel = stringResource(R.string.undo)
    val isPinSupported = remember { HomeShortcuts.isPinSupported(context) }

    // Which are on the Home screen. Read again when the app comes back (e.g. one was removed from the
    // Home screen meanwhile) and after one is put there, also a moment later: the launcher may add it
    // after its confirmation closed.
    var pinnedIds by remember { mutableStateOf(HomeShortcuts.pinnedIds(context)) }
    var pinnedCheck by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { pinnedCheck++ }
    LaunchedEffect(pinnedCheck, shortcuts) {
        repeat(3) {
            pinnedIds = HomeShortcuts.pinnedIds(context)
            delay(1000)
        }
    }

    // The shortcut put back with Undo, which opens instead of just appearing
    var restoredId by remember { mutableStateOf<String?>(null) }

    fun deleteWithUndo(shortcut: HomeShortcut) {
        scope.launch {
            repository.remove(shortcut.id)
            HomeShortcuts.disable(context, shortcut.id)
            // Undo is offered for the last deletion only
            snackbarHostState.currentSnackbarData?.dismiss()
            val result = snackbarHostState.showSnackbar(
                message = deletedMessage,
                actionLabel = undoLabel,
                duration = SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed) {
                restoredId = shortcut.id
                repository.save(shortcut)
                HomeShortcuts.enable(context, shortcut)
            }
        }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        // The bottom is the navigation bar's (navigationPadding)
        contentWindowInsets = WindowInsets(0),
        topBar = {
            LargeTopAppBar(
                title = { Text(stringResource(R.string.section_shortcuts), fontWeight = FontWeight.Medium) },
                scrollBehavior = scrollBehavior
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { context.startActivity(ShortcutEditorActivity.intent(context, null)) },
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text(stringResource(R.string.new_shortcut)) },
                modifier = Modifier.padding(bottom = navigationPadding.calculateBottomPadding())
            )
        }
    ) { scaffoldPadding ->
        if (loadedShortcuts == null) {
            // Loading
        } else if (shortcuts.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(scaffoldPadding)
                    .padding(navigationPadding)
                    .padding(horizontal = 32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        stringResource(R.string.no_shortcuts),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    if (!isPinSupported) {
                        Spacer(modifier = Modifier.height(16.dp))
                        PinUnsupportedNote()
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    top = scaffoldPadding.calculateTopPadding() + 16.dp,
                    // Room for the button that adds one
                    bottom = navigationPadding.calculateBottomPadding() + 96.dp,
                    start = 16.dp,
                    end = 16.dp
                ),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (!isPinSupported) {
                    item { PinUnsupportedNote(modifier = Modifier.padding(bottom = 16.dp)) }
                }
                items(shortcuts, key = { it.id }) { shortcut ->
                    // Swiped to the right it's deleted. No fading in: one put back opens instead
                    SwipeableCard(
                        onDelete = { deleteWithUndo(shortcut) },
                        modifier = Modifier.animateItem(fadeInSpec = null),
                        isRestored = shortcut.id == restoredId
                    ) {
                        ShortcutCard(
                            shortcut = shortcut,
                            isPinned = shortcut.id in pinnedIds,
                            canPin = isPinSupported,
                            onClick = { context.startActivity(ShortcutEditorActivity.intent(context, shortcut.id)) },
                            onPin = {
                                HomeShortcuts.requestPin(context, shortcut)
                                pinnedCheck++
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PinUnsupportedNote(modifier: Modifier = Modifier) {
    Text(
        stringResource(R.string.home_shortcut_unsupported),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
        textAlign = TextAlign.Center,
        modifier = modifier.fillMaxWidth()
    )
}

@Composable
private fun ShortcutCard(
    shortcut: HomeShortcut,
    isPinned: Boolean,
    canPin: Boolean,
    onClick: () -> Unit,
    onPin: () -> Unit,
) {
    val context = LocalContext.current
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = savedLinkCardColor())
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ShortcutIcon(size = 44.dp)
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = shortcut.label(context),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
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
            Spacer(modifier = Modifier.width(8.dp))
            if (isPinned) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        stringResource(R.string.on_home_screen),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            } else if (canPin) {
                FilledTonalButton(onClick = onPin) {
                    Text(stringResource(R.string.put_on_home_screen))
                }
            }
        }
    }
}

/** What tapping it does. */
@Composable
private fun shortcutSummary(shortcut: HomeShortcut): String {
    if (shortcut.kind == ShortcutKind.CHOOSER) {
        val sections = shortcut.pages.flatMap { it.sections }.map { it.title.ifBlank { stringResource(it.source.label) } }.distinct()
        return stringResource(R.string.shortcut_chooses_from, sections.joinToString(", "))
    }
    val destination = shortcut.destination ?: return stringResource(R.string.no_destination)
    return stringResource(R.string.shortcut_navigates_to, destination.title.ifBlank { destination.url })
}

/** As it looks on the Home screen. */
@Composable
fun ShortcutIcon(size: Dp) {
    Box(
        modifier = Modifier.size(size).background(SHORTCUT_ICON_BACKGROUND, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Default.Place, contentDescription = null, tint = SHORTCUT_ICON_COLOR, modifier = Modifier.size(size * 0.55f))
    }
}
