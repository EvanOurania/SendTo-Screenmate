package com.example.receiver

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.delay

// Where a link and a name for its place are typed: for a favorite (FavoriteEditorActivity) and for a
// shortcut (DestinationPicker)

// While a short link is being typed, Google Maps isn't asked for every letter
private const val TYPING_PAUSE_MS = 400L

/**
 * What the link in the typed [text] says of its place: null until it's known, or without a link. Its name
 * fills in the [name], unless the user typed another. [initial]: what's known already.
 */
@Composable
fun rememberLinkPlace(text: String, name: MutableState<String>, initial: LinkPlace? = null): LinkPlace? {
    var place by remember { mutableStateOf(initial) }
    val link = remember(text) { LinkPlace.linkIn(text) }
    LaunchedEffect(link) {
        fun showPlace(newPlace: LinkPlace?) {
            // The name of the place before goes away with it. One typed by the user stays
            if (name.value.isBlank() || name.value == place?.name) name.value = newPlace?.name.orEmpty()
            place = newPlace
        }
        if (place?.url != link) showPlace(null)
        if (link == null || place?.nameAndAddress != null) return@LaunchedEffect
        if (MapsUtils.isShortLink(link)) delay(TYPING_PAUSE_MS)
        showPlace(LinkPlace.find(text))
    }
    return place
}

/** Whether Google Maps is being asked for the place of the link in [text]. [place]: see [rememberLinkPlace]. */
fun isLookingUp(text: String, place: LinkPlace?): Boolean {
    val link = LinkPlace.linkIn(text)
    return link != null && place?.url != link && MapsUtils.isShortLink(link)
}

/**
 * Below the field of the typed [text]: the address of its [place] (see [rememberLinkPlace]), as it will show
 * next to the [name]. For a short link also that Google Maps is being asked, or, with [noAnswer], that it
 * didn't answer. Null if there's nothing to say.
 */
@Composable
fun linkPlaceNote(text: String, place: LinkPlace?, name: String, @StringRes noAnswer: Int): (@Composable () -> Unit)? {
    val note = when {
        isLookingUp(text, place) -> stringResource(R.string.link_place_looking_up)
        place == null || place.url != LinkPlace.linkIn(text) -> return null
        // Without a name of the user's own it gets the place's
        else -> place.address(name.ifBlank { place.name }) ?: stringResource(noAnswer)
    }
    return if (note.isEmpty()) null else { { Text(note, style = MaterialTheme.typography.bodyMedium) } }
}

/** For the name of a place, with a button to type another instead of the one that filled in by itself. */
@Composable
fun PlaceNameField(name: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val focusRequester = remember { FocusRequester() }
    OutlinedTextField(
        value = name,
        onValueChange = onChange,
        label = { Text(stringResource(R.string.destination_name_hint)) },
        singleLine = true,
        trailingIcon = if (name.isEmpty()) null else {
            {
                IconButton(
                    onClick = {
                        onChange("")
                        // Or what's typed next would go in the link's field
                        focusRequester.requestFocus()
                    }
                ) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.clear_name))
                }
            }
        },
        modifier = modifier.focusRequester(focusRequester)
    )
}
