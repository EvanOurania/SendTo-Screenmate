package com.example.receiver

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private const val TAB_FAVORITES = 0
private const val TAB_HISTORY = 1
private const val TAB_TYPE = 2

/**
 * Picks a place for a shortcut: from the favorites, the history, or typed. Places only, not web links
 * or text. A page of the shortcut editor, in place of it: Back closes it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DestinationPickerScreen(onPick: (Destination) -> Unit, onDismiss: () -> Unit) {
    BackHandler(onBack = onDismiss)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.choose_destination_title)) },
                navigationIcon = {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.btn_cancel))
                    }
                }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding)) {
            var tab by rememberSaveable { mutableIntStateOf(TAB_FAVORITES) }
            PrimaryTabRow(selectedTabIndex = tab) {
                Tab(selected = tab == TAB_FAVORITES, onClick = { tab = TAB_FAVORITES }, text = { Text(stringResource(R.string.section_favorites)) })
                Tab(selected = tab == TAB_HISTORY, onClick = { tab = TAB_HISTORY }, text = { Text(stringResource(R.string.section_history)) })
                Tab(selected = tab == TAB_TYPE, onClick = { tab = TAB_TYPE }, text = { Text(stringResource(R.string.tab_type_destination)) })
            }
            when (tab) {
                TAB_FAVORITES -> FavoritePlaces(onPick)
                TAB_HISTORY -> HistoryPlaces(onPick)
                else -> TypedPlace(onPick)
            }
        }
    }
}

/** In the order of the Favorites screen. */
@Composable
private fun FavoritePlaces(onPick: (Destination) -> Unit) {
    val context = LocalContext.current
    val repository = remember { FavoritesRepository(context) }
    val favorites by repository.favorites.collectAsState(initial = null)
    val sort by repository.sort.collectAsState(initial = FavoritesSort.ADDED)
    val places = remember(favorites, sort) {
        favorites?.let { items -> sortFavorites(items.filter { MapsUtils.isLocationLink(it.url) }, sort).map { Destination(it.title, it.url) } }
    }
    val icons = remember(favorites) { favorites.orEmpty().customIcons() }
    val addresses = remember(favorites) { favorites.orEmpty().associate { it.url to it.address } }
    PlaceList(places, Icons.Default.Star, onPick, addresses, icons)
}

/** The newest first, each place once. */
@Composable
private fun HistoryPlaces(onPick: (Destination) -> Unit) {
    val context = LocalContext.current
    val history by remember { HistoryRepository(context) }.historyItems.collectAsState(initial = null)
    val places = remember(history) {
        history?.filter { MapsUtils.isLocationLink(it.url) }?.distinctBy { it.url }?.map { Destination(it.title, it.url) }
    }
    // Of the newest entry of each, as its name
    val addresses = remember(history) { history.orEmpty().distinctBy { it.url }.associate { it.url to it.address } }
    PlaceList(places, Icons.Default.Place, onPick, addresses)
}

/**
 * [places]: null while loading. [addresses]: by link, those that are known. [icons]: by link, those of the
 * places that have their own instead of [icon].
 */
@Composable
private fun PlaceList(
    places: List<Destination>?,
    icon: ImageVector,
    onPick: (Destination) -> Unit,
    addresses: Map<String, String?>,
    icons: Map<String, ShortcutIcon> = emptyMap(),
) {
    when {
        places == null -> {}
        places.isEmpty() -> Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.no_places), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        else -> LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
            items(places, key = { it.url }) { place ->
                ListItem(
                    headlineContent = {
                        Text(place.title.ifBlank { stringResource(untitledLabel(place.url)) }, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    },
                    supportingContent = {
                        Column {
                            addresses[place.url]?.ifBlank { null }?.let { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                            Text(place.url, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.primary)
                        }
                    },
                    leadingContent = { PlaceIcon(icons[place.url], fallback = rememberVectorPainter(icon)) },
                    modifier = Modifier.clickable { onPick(place) }
                )
            }
        }
    }
}

/**
 * An address, coordinates or a link (see [MapsUtils.destinationFromText]), and a name for it. For a link, the
 * name fills in by itself and the address shows below it (see [rememberLinkPlace]).
 */
@Composable
private fun TypedPlace(onPick: (Destination) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val nameState = rememberSaveable { mutableStateOf("") }
    var name by nameState
    val place = rememberLinkPlace(text, nameState)
    val destination = MapsUtils.destinationFromText(text, name.ifBlank { place?.name.orEmpty() })
    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text(stringResource(R.string.type_destination_hint)) },
            supportingText = linkPlaceNote(text, place, name, noAnswer = R.string.link_place_no_answer_type_name),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth()
        )
        PlaceNameField(name, onChange = { name = it }, modifier = Modifier.fillMaxWidth())
        Button(
            onClick = { destination?.let(onPick) },
            // Without a name it waits for the place's, or it would be called after the link
            enabled = destination != null && (name.isNotBlank() || !isLookingUp(text, place)),
            modifier = Modifier.align(Alignment.End)
        ) {
            Text(stringResource(R.string.use_destination))
        }
    }
}
