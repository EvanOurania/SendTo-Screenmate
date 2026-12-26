package com.example.receiver

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import java.text.Normalizer

// The search in the history and in the favorites

/**
 * The entries with all the words of [query], in any order, in their title, address or link (also in the
 * address written inside a link). Uppercase letters and accents don't matter.
 */
fun searchHistory(items: List<HistoryItem>, query: String): List<HistoryItem> =
    search(items, query) { searchableText(it.title, it.address, it.url) }

/** The same for the favorites, which stay in their order. */
fun searchFavorites(items: List<FavoriteItem>, query: String): List<FavoriteItem> =
    search(items, query) { searchableText(it.title, it.address, it.url) }

private fun <T> search(items: List<T>, query: String, textOf: (T) -> String): List<T> {
    val words = simplified(query).split(' ').filter { it.isNotEmpty() }
    if (words.isEmpty()) return items
    return items.filter { item ->
        val text = simplified(textOf(item))
        words.all { it in text }
    }
}

// The link as it is too: one pasted to look for it is encoded
private fun searchableText(title: String, address: String?, url: String): String =
    "$title ${address.orEmpty()} $url ${MapsUtils.decode(url)}"

private val ACCENTS = Regex("\\p{Mn}+")

private fun simplified(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD).replace(ACCENTS, "").lowercase()

/** In place of the title while searching, ready to type in. [hint] says what is searched. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SavedLinksSearchBar(text: String, hint: String, onChange: (String) -> Unit, onClose: () -> Unit) {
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
                placeholder = { Text(hint) },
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
