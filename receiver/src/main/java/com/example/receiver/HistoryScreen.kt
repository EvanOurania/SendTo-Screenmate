package com.example.receiver

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Everything received, the newest first, with a search. Swiping an entry to the right deletes it, to the
 * left adds it to the favorites.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(navigationPadding: PaddingValues, snackbarHostState: SnackbarHostState) {
    val context = LocalContext.current
    val repository = remember { HistoryRepository(context) }
    // Null until loaded, so that "no history" doesn't flash at startup
    val loadedHistoryItems by repository.historyItems.collectAsState(initial = null)
    val historyItems = loadedHistoryItems.orEmpty()
    val deletedMessage = stringResource(R.string.history_item_deleted)
    val undoLabel = stringResource(R.string.undo)
    val addedToFavoritesMessage = stringResource(R.string.added_to_favorites)
    val alreadyInFavoritesMessage = stringResource(R.string.already_in_favorites)
    val favoritesRepository = remember { FavoritesRepository(context) }
    val favorites by favoritesRepository.favorites.collectAsState(initial = emptyList())
    val favoriteUrls = remember(favorites) { favorites.map { it.url }.toSet() }
    val scope = rememberCoroutineScope()

    // The entry put back with Undo, which opens instead of just appearing
    var restoredKey by remember { mutableStateOf<String?>(null) }

    fun deleteWithUndo(item: HistoryItem) {
        scope.launch {
            repository.removeHistoryItem(item)
            // Undo is offered for the last deletion only
            snackbarHostState.currentSnackbarData?.dismiss()
            val result = snackbarHostState.showSnackbar(
                message = deletedMessage,
                actionLabel = undoLabel,
                duration = SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed) {
                restoredKey = item.listKey
                repository.restoreHistoryItem(item)
            }
        }
    }

    fun addToFavorites(item: HistoryItem) {
        scope.launch {
            val isAdded = favoritesRepository.add(item.title, item.url)
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(if (isAdded) addedToFavoritesMessage else alreadyInFavoritesMessage)
        }
    }

    // The addresses not known yet (e.g. received offline, or by a version that didn't look for them), one at
    // a time from the newest: once one is saved the next follows. Without an answer from Google Maps they
    // wait until the screen opens again
    val urlToLookUp = remember(historyItems) { historyItems.firstOrNull { it.address == null }?.url }
    LaunchedEffect(urlToLookUp) {
        if (urlToLookUp != null) repository.lookUpAddress(urlToLookUp)
    }

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var showClearConfirm by remember { mutableStateOf(false) }

    // Null: not searching
    var query by rememberSaveable { mutableStateOf<String?>(null) }
    val shownItems = remember(historyItems, query) { searchHistory(historyItems, query.orEmpty()) }
    val listState = rememberLazyListState()
    // The best place to look is the top, where the newest are. Not when the screen comes back as it was
    var scrolledForQuery by rememberSaveable { mutableStateOf(query) }
    LaunchedEffect(query) {
        if (query != scrolledForQuery) {
            scrolledForQuery = query
            listState.scrollToItem(0)
        }
    }
    BackHandler(enabled = query != null) { query = null }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text(stringResource(R.string.clear_history_confirm_title)) },
            text = { Text(stringResource(R.string.clear_history_confirm_msg)) },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch { repository.clearHistory() }
                        showClearConfirm = false
                    }
                ) {
                    Text(stringResource(R.string.btn_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text(stringResource(R.string.btn_cancel))
                }
            }
        )
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            val searchedText = query
            if (searchedText != null) {
                HistorySearchBar(searchedText, onChange = { query = it }, onClose = { query = null })
            } else {
                LargeTopAppBar(
                    title = { Text(stringResource(R.string.section_history), fontWeight = FontWeight.Medium) },
                    actions = {
                        if (historyItems.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Default.Search, contentDescription = stringResource(R.string.search_history))
                            }
                            IconButton(onClick = { showClearConfirm = true }) {
                                Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.btn_clear_history))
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
        if (loadedHistoryItems == null) {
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
                    stringResource(if (historyItems.isEmpty()) R.string.no_history else R.string.no_search_results),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                // Add top bar padding (scaffoldPadding) and nav bar padding (navigationPadding)
                contentPadding = PaddingValues(
                    top = scaffoldPadding.calculateTopPadding() + 16.dp,
                    bottom = bottomPadding + 32.dp,
                    start = 16.dp,
                    end = 16.dp
                ),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items(shownItems, key = { it.listKey }) { item ->
                    // Swiped to the right it's deleted, to the left it's added to the favorites
                    SwipeableCard(
                        onDelete = { deleteWithUndo(item) },
                        // The entries below move smoothly. No fading in: an entry put back opens instead
                        modifier = Modifier.animateItem(fadeInSpec = null),
                        action = SwipeAction.ADD_TO_FAVORITES,
                        onAction = { addToFavorites(item) },
                        isRestored = item.listKey == restoredKey
                    ) {
                        HistoryItemCard(item, isFavorite = item.url in favoriteUrls) {
                            openSavedLink(context, item.url, item.title)
                        }
                    }
                }
            }
        }
    }
}

/** In place of the title while searching, ready to type in. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HistorySearchBar(text: String, onChange: (String) -> Unit, onClose: () -> Unit) {
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    // Not again when the screen comes back with a search in it: the keyboard would cover the results
    var isFocusRequested by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!isFocusRequested) {
            isFocusRequested = true
            focusRequester.requestFocus()
        }
    }
    TopAppBar(
        navigationIcon = {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
            }
        },
        title = {
            TextField(
                value = text,
                onValueChange = onChange,
                placeholder = { Text(stringResource(R.string.search_history)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent
                ),
                modifier = Modifier.fillMaxWidth().focusRequester(focusRequester)
            )
        },
        actions = {
            if (text.isNotEmpty()) {
                IconButton(onClick = { onChange("") }) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.clear_search))
                }
            }
        }
    )
}

// A history entry is a link received at a time: the same link may come more than once
private val HistoryItem.listKey get() = "$url|$timestamp"

/** Long-pressing a place shows [SavedLinkMenu]. */
@Composable
fun HistoryItemCard(item: HistoryItem, isFavorite: Boolean, onClick: () -> Unit) {
    val sdf = remember { SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()) }
    val dateStr = remember(item.timestamp) { sdf.format(Date(item.timestamp)) }
    var showMenu by remember { mutableStateOf(false) }

    Box {
        Card(
            modifier = Modifier.fillMaxWidth().combinedClickable(
                onClick = onClick,
                // The menu has nothing for web links and text
                onLongClick = if (MapsUtils.isLocationLink(item.url)) ({ showMenu = true }) else null
            ),
            colors = CardDefaults.cardColors(containerColor = savedLinkCardColor())
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        text = item.title.ifBlank { stringResource(untitledLabel(item.url)) },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        // Apart from the star and the time, also when it fills the row
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    if (isFavorite) {
                        Icon(
                            Icons.Default.Star,
                            contentDescription = stringResource(R.string.in_favorites),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(end = 4.dp).size(16.dp)
                        )
                    }
                    Text(
                        text = dateStr,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                SavedLinkAddress(item.address)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = item.url,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 2
                )
            }
        }
        SavedLinkMenu(expanded = showMenu, onDismiss = { showMenu = false }, url = item.url, title = item.title)
    }
}
