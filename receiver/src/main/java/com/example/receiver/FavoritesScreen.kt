package com.example.receiver

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/**
 * The saved links: from the history (swiped to the left there), shared by other apps, or typed in
 * [FavoriteEditorActivity]. The pinned ones come first, in the order the user drags them into; the others
 * are sorted as chosen in the top bar, which has a search too. Swiping one to the right deletes it, to the
 * left pins it (or unpins it).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoritesScreen(navigationPadding: PaddingValues, snackbarHostState: SnackbarHostState) {
    val context = LocalContext.current
    val repository = remember { FavoritesRepository(context) }
    // Null until loaded, so that "no favorites" doesn't flash at startup
    val loadedFavorites by repository.favorites.collectAsState(initial = null)
    val favorites = loadedFavorites.orEmpty()
    val sort by repository.sort.collectAsState(initial = FavoritesSort.ADDED)
    val deletedMessage = stringResource(R.string.favorite_deleted)
    val undoLabel = stringResource(R.string.undo)
    val scope = rememberCoroutineScope()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var showSortMenu by remember { mutableStateOf(false) }
    var renamedItem by remember { mutableStateOf<FavoriteItem?>(null) }

    renamedItem?.let { item ->
        RenameFavoriteDialog(
            item = item,
            onRename = { title ->
                scope.launch {
                    repository.rename(item.url, title)
                    HomeShortcuts.onFavoriteChanged(context, Destination(item.title, item.url), Destination(title, item.url))
                }
            },
            onDismiss = { renamedItem = null }
        )
    }

    // The favorite put back with Undo, which opens instead of just appearing
    var restoredUrl by remember { mutableStateOf<String?>(null) }

    val focusManager = LocalFocusManager.current

    fun deleteWithUndo(item: FavoriteItem) {
        // While searching, the keyboard would cover Undo
        focusManager.clearFocus()
        scope.launch {
            repository.remove(item)
            // Undo is offered for the last deletion only
            snackbarHostState.currentSnackbarData?.dismiss()
            val result = snackbarHostState.showSnackbar(
                message = deletedMessage,
                actionLabel = undoLabel,
                duration = SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed) {
                restoredUrl = item.url
                repository.restore(item)
            }
        }
    }

    // While a pinned favorite is dragged, the list in its new order, until the saved order comes back
    val sortedItems = remember(favorites, sort) { sortFavorites(favorites, sort) }
    var draggedItems by remember { mutableStateOf<List<FavoriteItem>?>(null) }
    LaunchedEffect(favorites) { draggedItems = null }

    // Null: not searching
    var query by rememberSaveable { mutableStateOf<String?>(null) }
    val shownItems = remember(sortedItems, draggedItems, query) {
        searchFavorites(draggedItems ?: sortedItems, query.orEmpty())
    }
    BackHandler(enabled = query != null) { query = null }

    // The addresses not known yet, one at a time: once one is saved the next follows. Without an answer from
    // Google Maps they wait until the screen opens again. Not while one is dragged: saving would put the
    // list back in its old order
    val urlToLookUp = remember(sortedItems) { sortedItems.firstOrNull { it.address == null }?.url }
    val isReordered = draggedItems != null
    LaunchedEffect(urlToLookUp, isReordered) {
        if (urlToLookUp != null && !isReordered) repository.lookUpAddress(urlToLookUp)
    }

    val lazyListState = rememberLazyListState()
    // What's found shows from the top. Not when the screen comes back as it was
    var scrolledForQuery by rememberSaveable { mutableStateOf(query) }
    LaunchedEffect(query) {
        if (query != scrolledForQuery) {
            scrolledForQuery = query
            lazyListState.scrollToItem(0)
        }
    }
    val reorderableState = rememberReorderableLazyListState(lazyListState) { from, to ->
        val items = draggedItems ?: sortedItems
        // The pinned favorites move only among themselves (the others aren't reorderable)
        if (items.getOrNull(to.index)?.pinned == true) {
            draggedItems = items.toMutableList().apply { add(to.index, removeAt(from.index)) }
        }
    }

    Scaffold(
        // Not while searching: the first scroll would go into collapsing the title, which isn't there
        modifier = if (query == null) Modifier.nestedScroll(scrollBehavior.nestedScrollConnection) else Modifier,
        // The bottom is the navigation bar's (navigationPadding)
        contentWindowInsets = WindowInsets(0),
        floatingActionButton = {
            // Not while searching: it would cover what's found, in the little room above the keyboard
            if (query == null) {
                ExtendedFloatingActionButton(
                    onClick = { context.startActivity(FavoriteEditorActivity.intent(context, null)) },
                    icon = { Icon(Icons.Default.Add, contentDescription = stringResource(R.string.new_favorite)) },
                    text = { Text(stringResource(R.string.new_favorite)) },
                    // Only the + once scrolled, to cover less of the favorites
                    expanded = !lazyListState.canScrollBackward,
                    modifier = Modifier.padding(bottom = navigationPadding.calculateBottomPadding())
                )
            }
        },
        topBar = {
            val searchedText = query
            if (searchedText != null) {
                SavedLinksSearchBar(
                    searchedText,
                    hint = stringResource(R.string.search_favorites),
                    onChange = { query = it },
                    onClose = { query = null }
                )
            } else {
                LargeTopAppBar(
                    title = { Text(stringResource(R.string.section_favorites), fontWeight = FontWeight.Medium) },
                    actions = {
                        if (favorites.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Default.Search, contentDescription = stringResource(R.string.search_favorites))
                            }
                            Box {
                                IconButton(onClick = { showSortMenu = true }) {
                                    Icon(painterResource(R.drawable.ic_sort), contentDescription = stringResource(R.string.sort))
                                }
                                DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                                    for (option in FavoritesSort.entries) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(option.label)) },
                                            onClick = {
                                                showSortMenu = false
                                                scope.launch { repository.saveSort(option) }
                                            },
                                            leadingIcon = {
                                                // An empty slot for the others, so that the texts line up
                                                Box(modifier = Modifier.size(24.dp)) {
                                                    if (option == sort) Icon(Icons.Default.Check, contentDescription = null)
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    },
                    scrollBehavior = scrollBehavior
                )
            }
        }
    ) { scaffoldPadding ->
        // Above the keyboard too, while searching
        val bottomPadding = maxOf(
            navigationPadding.calculateBottomPadding(),
            WindowInsets.ime.asPaddingValues().calculateBottomPadding()
        )
        if (loadedFavorites == null) {
            // Loading
        } else if (shownItems.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(scaffoldPadding)
                    .padding(bottom = bottomPadding)
                    .padding(horizontal = 32.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    stringResource(if (favorites.isEmpty()) R.string.no_favorites else R.string.no_favorites_found),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            LazyColumn(
                state = lazyListState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    top = scaffoldPadding.calculateTopPadding() + 16.dp,
                    // Room for the button that adds one, which isn't there while searching
                    bottom = bottomPadding + if (query == null) 96.dp else 32.dp,
                    start = 16.dp,
                    end = 16.dp
                ),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items(shownItems, key = { it.url }) { item ->
                    // Not while searching: their order is that of all the pinned ones, not only of those found
                    val canMove = item.pinned && query == null
                    ReorderableItem(
                        reorderableState,
                        key = item.url,
                        enabled = canMove,
                        // No fading in: a favorite put back opens instead
                        animateItemModifier = Modifier.animateItem(fadeInSpec = null)
                    ) {
                        // Swiped to the right it's deleted, to the left pinned or unpinned
                        SwipeableCard(
                            onDelete = { deleteWithUndo(item) },
                            action = if (item.pinned) SwipeAction.UNPIN else SwipeAction.PIN,
                            onAction = { scope.launch { repository.setPinned(item.url, !item.pinned) } },
                            isRestored = item.url == restoredUrl
                        ) {
                            FavoriteItemCard(
                                item = item,
                                onClick = {
                                    openSavedLink(context, item.url, item.title)
                                    scope.launch { repository.recordOpen(item.url) }
                                },
                                onRename = { renamedItem = item },
                                onEdit = { context.startActivity(FavoriteEditorActivity.intent(context, item.url)) },
                                onChangeIcon = { context.startActivity(FavoriteEditorActivity.iconIntent(context, item.url)) },
                                onTogglePin = { scope.launch { repository.setPinned(item.url, !item.pinned) } },
                                canMove = canMove,
                                dragHandle = {
                                    // Dragging it moves the favorite among the pinned ones
                                    IconButton(
                                        onClick = {},
                                        modifier = Modifier.draggableHandle(
                                            onDragStopped = {
                                                draggedItems?.let { items ->
                                                    scope.launch { repository.savePinnedOrder(items.filter { it.pinned }.map { it.url }) }
                                                }
                                            }
                                        )
                                    ) {
                                        Icon(
                                            painterResource(R.drawable.ic_drag_handle),
                                            contentDescription = stringResource(R.string.drag_to_move),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

/** [dragHandle] is shown if it [canMove]. Long-pressing the card shows [SavedLinkMenu]. */
@Composable
private fun FavoriteItemCard(
    item: FavoriteItem,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onEdit: () -> Unit,
    onChangeIcon: () -> Unit,
    onTogglePin: () -> Unit,
    canMove: Boolean,
    dragHandle: @Composable () -> Unit,
) {
    var showMenu by remember { mutableStateOf(false) }
    Box {
        Card(
            modifier = Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = { showMenu = true }),
            colors = CardDefaults.cardColors(containerColor = savedLinkCardColor())
        ) {
            Row(
                modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ShortcutIconImage(item.shownIcon, size = 40.dp)
                Spacer(modifier = Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f).padding(vertical = 8.dp)) {
                    Text(
                        text = item.title.ifBlank { stringResource(untitledLabel(item.url)) },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    SavedLinkAddress(remember(item) { item.address })
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = item.url,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 2
                    )
                }
                if (canMove) dragHandle()
                IconButton(onClick = onTogglePin) {
                    Icon(
                        painterResource(if (item.pinned) R.drawable.ic_push_pin else R.drawable.ic_push_pin_outline),
                        contentDescription = stringResource(if (item.pinned) R.string.unpin else R.string.pin),
                        tint = if (item.pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        SavedLinkMenu(
            expanded = showMenu,
            onDismiss = { showMenu = false },
            url = item.url,
            title = item.title,
            icon = item.icon,
            onRename = onRename,
            onEdit = onEdit,
            onChangeIcon = onChangeIcon
        )
    }
}

/** "Rename" in a favorite's long-press menu: its name, which comes from the history, can be changed. */
@Composable
private fun RenameFavoriteDialog(item: FavoriteItem, onRename: (String) -> Unit, onDismiss: () -> Unit) {
    // All of the name selected, ready to be typed over
    var title by remember(item) { mutableStateOf(TextFieldValue(item.title, TextRange(0, item.title.length))) }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rename_favorite)) },
        text = {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().focusRequester(focusRequester)
            )
        },
        confirmButton = {
            TextButton(
                enabled = title.text.isNotBlank(),
                onClick = {
                    onRename(title.text.trim())
                    onDismiss()
                }
            ) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.btn_cancel)) }
        }
    )
}
