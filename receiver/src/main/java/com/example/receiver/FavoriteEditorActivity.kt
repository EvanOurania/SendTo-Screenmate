package com.example.receiver

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.example.receiver.ui.theme.ReceiverTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Adds a [FavoriteItem] by typing it, edits one, or changes only its icon: opened from the Favorites screen. */
class FavoriteEditorActivity : ComponentActivity() {

    companion object {
        private const val EXTRA_URL = "url"
        private const val EXTRA_ICON_ONLY = "iconOnly"

        /** [url]: the favorite to edit, null for a new one. */
        fun intent(context: Context, url: String?): Intent =
            Intent(context, FavoriteEditorActivity::class.java).putExtra(EXTRA_URL, url)

        /** To change only the icon of the favorite [url]. */
        fun iconIntent(context: Context, url: String): Intent = intent(context, url).putExtra(EXTRA_ICON_ONLY, true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val url = intent.getStringExtra(EXTRA_URL)
        val isIconOnly = intent.getBooleanExtra(EXTRA_ICON_ONLY, false)
        setContent {
            ReceiverTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    if (url == null) {
                        FavoriteEditor(original = null, onClose = ::finish)
                    } else {
                        var favorite by remember { mutableStateOf<FavoriteItem?>(null) }
                        LaunchedEffect(Unit) {
                            favorite = FavoritesRepository(this@FavoriteEditorActivity).favorites.first().firstOrNull { it.url == url }
                            // Deleted meanwhile
                            if (favorite == null) finish()
                        }
                        favorite?.let {
                            if (isIconOnly) FavoriteIconScreen(it, onClose = ::finish) else FavoriteEditor(it, onClose = ::finish)
                        }
                    }
                }
            }
        }
    }
}

/**
 * A place or a web page (see [SharedLink.fromTyped]), with a name and an icon if the user wants them.
 * [original]: the favorite to edit, null for a new one.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FavoriteEditor(original: FavoriteItem?, onClose: () -> Unit) {
    val context = LocalContext.current
    val repository = remember { FavoritesRepository(context) }
    val scope = rememberCoroutineScope()
    val originalText = remember { original?.let { SharedLink.typedText(it.url) }.orEmpty() }
    // Left empty when it's only the address again, so that it changes with it
    val originalName = remember {
        original?.title?.takeUnless { it == SharedLink.fromTyped(originalText, originalUrl = original.url)?.title }.orEmpty()
    }
    var text by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(originalText, TextRange(originalText.length)))
    }
    var name by rememberSaveable { mutableStateOf(originalName) }
    // Null until one is chosen
    var icon by remember { mutableStateOf(original?.icon) }
    var showIconPicker by remember { mutableStateOf(false) }
    var showDiscardDialog by remember { mutableStateOf(false) }
    val link = SharedLink.fromTyped(text.text, name, original?.url)
    val shownIcon = icon ?: link?.let { FavoriteItem.defaultIcon(it.url) } ?: ShortcutIcon()

    if (showIconPicker) {
        IconPickerScreen(
            initial = shownIcon,
            label = link?.title ?: name.ifBlank { stringResource(R.string.new_favorite) },
            onDone = {
                icon = it ?: ShortcutIcon()
                showIconPicker = false
            },
            onDismiss = { showIconPicker = false }
        )
        return
    }

    fun close() {
        if (text.text != originalText || name != originalName || icon != original?.icon) showDiscardDialog = true else onClose()
    }
    BackHandler(onBack = ::close)

    fun save() {
        val saved = link ?: return
        scope.launch {
            val isSaved = if (original == null) repository.add(saved.title, saved.url, icon)
            else repository.change(original.url, saved.title, saved.url, icon)
            if (!isSaved) {
                // Still open, so that what was typed isn't lost
                Toast.makeText(context, R.string.already_in_favorites, Toast.LENGTH_SHORT).show()
                return@launch
            }
            if (original == null) Toast.makeText(context, R.string.added_to_favorites, Toast.LENGTH_SHORT).show()
            else HomeShortcuts.onFavoriteChanged(context, Destination(original.title, original.url), Destination(saved.title, saved.url))
            onClose()
        }
    }

    Scaffold(
        modifier = Modifier.imePadding(),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (original == null) R.string.new_favorite else R.string.edit_favorite)) },
                navigationIcon = {
                    IconButton(onClick = ::close) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    TextButton(onClick = ::save, enabled = link != null) { Text(stringResource(R.string.save)) }
                }
            )
        }
    ) { padding ->
        val focusRequester = remember { FocusRequester() }
        // Ready to type, but not again when back from choosing the icon
        LaunchedEffect(Unit) { if (text.text == originalText && icon == original?.icon) focusRequester.requestFocus() }
        Column(
            modifier = Modifier.padding(padding).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(stringResource(R.string.type_destination_hint)) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth().focusRequester(focusRequester)
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButtonWithBadge(icon = shownIcon, onClick = { showIconPicker = true })
                Spacer(modifier = Modifier.width(16.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.destination_name_hint)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }

    if (showDiscardDialog) {
        DiscardChangesDialog(onDiscard = onClose, onKeepEditing = { showDiscardDialog = false })
    }
}

@Composable
private fun FavoriteIconScreen(favorite: FavoriteItem, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    IconPickerScreen(
        initial = favorite.shownIcon,
        label = favorite.title.ifBlank { stringResource(untitledLabel(favorite.url)) },
        onDone = { icon ->
            scope.launch {
                FavoritesRepository(context).setIcon(favorite.url, icon ?: ShortcutIcon())
                onClose()
            }
        },
        onDismiss = onClose
    )
}
