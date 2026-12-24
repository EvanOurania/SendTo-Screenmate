package com.example.receiver

import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A shortcut's icon as on the Home screen, in a circle: the middle of the square that the launcher
 * gets (see [ShortcutIcons.render]). Null [icon]: that of the shortcuts without one of their own.
 */
@Composable
fun ShortcutIconImage(icon: ShortcutIcon?, size: Dp, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    // The whole square, of which the middle two thirds show
    val squareSize = size * 1.5f
    val pixels = with(LocalDensity.current) { squareSize.roundToPx() }
    // A photo is read from its file away from the main thread; the others are drawn right away
    val bitmap by produceState(
        initialValue = remember { if (icon?.type == IconType.PHOTO) null else ShortcutIcons.render(context, icon, pixels).asImageBitmap() },
        icon, pixels
    ) {
        value = withContext(Dispatchers.Default) { ShortcutIcons.render(context, icon, pixels).asImageBitmap() }
    }
    Box(modifier = modifier.size(size).clip(CircleShape), contentAlignment = Alignment.Center) {
        bitmap?.let { image: ImageBitmap ->
            Image(image, contentDescription = null, modifier = Modifier.requiredSize(squareSize))
        }
    }
}

/**
 * A place's own [icon], or else [fallback]: on a round background of the color [fallbackColor], or without
 * one in the middle of the same space, so that the names line up.
 */
@Composable
fun PlaceIcon(icon: ShortcutIcon?, fallback: Painter, fallbackColor: IconColor? = null, fallbackSize: Dp = 24.dp) {
    if (icon != null) {
        ShortcutIconImage(icon, size = 40.dp)
        return
    }
    val context = LocalContext.current
    val background = if (fallbackColor != null) Modifier.background(Color(fallbackColor.background(context)), CircleShape) else Modifier
    Box(modifier = Modifier.size(40.dp).then(background), contentAlignment = Alignment.Center) {
        Icon(
            fallback,
            contentDescription = null,
            tint = if (fallbackColor != null) Color(fallbackColor.foreground(context)) else MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(if (fallbackColor != null) 24.dp else fallbackSize)
        )
    }
}

/**
 * Chooses the icon of a shortcut or a favorite: a symbol or letters on a color, or a photo. [label]:
 * its name, under the icon as on the Home screen. [onDone] gets null for the icon of the shortcuts
 * without one of their own.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IconPickerScreen(initial: ShortcutIcon?, label: String, onDone: (ShortcutIcon?) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var icon by remember { mutableStateOf(initial ?: ShortcutIcon()) }
    // Being read or saved
    var isPhotoBusy by remember { mutableStateOf(false) }
    // The photo being moved and resized, and the one the icon has, which can be again until the icon is done
    var placing by remember { mutableStateOf<PlacedPhoto?>(null) }
    var placed by remember { mutableStateOf<PlacedPhoto?>(null) }
    val photoError = stringResource(R.string.icon_photo_error)
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        isPhotoBusy = true
        scope.launch {
            val photo = ShortcutIcons.loadPhoto(context, uri)
            isPhotoBusy = false
            if (photo != null) placing = PlacedPhoto(photo, PhotoPlacement(photo.width, photo.height))
            else Toast.makeText(context, photoError, Toast.LENGTH_LONG).show()
        }
    }
    fun choosePhoto() = pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))

    placing?.let { (photo, initialPlacement) ->
        PhotoPlacementScreen(
            photo = photo,
            initial = initialPlacement,
            background = Color(icon.color.background(context)),
            onDone = { placement ->
                placing = null
                isPhotoBusy = true
                scope.launch {
                    // A copy of it is kept, so no permission to read it is needed later
                    val name = ShortcutIcons.savePhoto(context, photo, placement)
                    isPhotoBusy = false
                    if (name != null) {
                        icon = icon.copy(type = IconType.PHOTO, photo = name)
                        placed = PlacedPhoto(photo, placement)
                    } else {
                        Toast.makeText(context, photoError, Toast.LENGTH_LONG).show()
                    }
                }
            },
            onDismiss = { placing = null }
        )
        return
    }

    BackHandler(onBack = onDismiss)
    Scaffold(
        modifier = Modifier.imePadding(),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.shortcut_icon)) },
                navigationIcon = {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    TextButton(onClick = { onDone(icon.takeUnless { it.isDefault }) }, enabled = icon.isComplete && !isPhotoBusy) {
                        Text(stringResource(R.string.done))
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 32.dp)
        ) {
            // As on the Home screen
            Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                ShortcutIconImage(icon, size = 96.dp)
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    label,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 160.dp)
                )
            }

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                IconType.entries.forEachIndexed { index, type ->
                    SegmentedButton(
                        selected = icon.type == type,
                        onClick = {
                            icon = when {
                                // Its initials to start with
                                type == IconType.LETTERS && icon.letters.isBlank() ->
                                    icon.copy(type = type, letters = ShortcutIcon.limitLetters(label.trim(), max = 1).uppercase())
                                else -> icon.copy(type = type)
                            }
                            if (type == IconType.PHOTO && icon.photo == null) choosePhoto()
                        },
                        shape = SegmentedButtonDefaults.itemShape(index, IconType.entries.size)
                    ) {
                        Text(stringResource(type.label))
                    }
                }
            }

            when (icon.type) {
                IconType.SYMBOL -> {
                    SectionHeader(stringResource(R.string.icon_color))
                    ColorChoice(icon.color, onChoose = { icon = icon.copy(color = it) })
                    SectionHeader(stringResource(R.string.icon_symbol))
                    SymbolChoice(icon.symbol, onChoose = { icon = icon.copy(symbol = it) })
                }
                IconType.LETTERS -> {
                    OutlinedTextField(
                        value = icon.letters,
                        onValueChange = { icon = icon.copy(letters = ShortcutIcon.limitLetters(it)) },
                        label = { Text(stringResource(R.string.icon_letters_hint)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 24.dp)
                    )
                    SectionHeader(stringResource(R.string.icon_color))
                    ColorChoice(icon.color, onChoose = { icon = icon.copy(color = it) })
                }
                IconType.PHOTO -> {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        if (isPhotoBusy) {
                            CircularProgressIndicator()
                        } else {
                            placed?.let { current ->
                                Button(onClick = { placing = current }) { Text(stringResource(R.string.photo_place)) }
                            }
                            Button(onClick = ::choosePhoto) {
                                Text(stringResource(if (icon.photo == null) R.string.icon_choose_photo else R.string.icon_other_photo))
                            }
                        }
                        Text(
                            stringResource(R.string.icon_photo_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                    SectionHeader(stringResource(R.string.icon_photo_background))
                    Text(
                        stringResource(R.string.icon_photo_background_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
                    )
                    ColorChoice(icon.color, onChoose = { icon = icon.copy(color = it) })
                }
            }
        }
    }
}

private data class PlacedPhoto(val photo: Bitmap, val placement: PhotoPlacement)

/**
 * The background colors, as circles, and those of the device's theme: the chosen one has a tick.
 * [onChooseNone]: when there can be none ([selected] null), which comes first. [themeNote]: what
 * happens when the theme changes.
 */
@Composable
fun ColorChoice(
    selected: IconColor?,
    onChoose: (IconColor) -> Unit,
    onChooseNone: (() -> Unit)? = null,
    themeNote: String? = stringResource(R.string.icon_theme_colors_note),
) {
    val (theme, fixed) = IconColor.entries.partition { it.isTheme }
    ColorRow(fixed, selected, onChoose, onChooseNone)
    if (IconColor.isThemeAvailable) {
        Text(
            stringResource(R.string.icon_theme_colors),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = if (themeNote == null) 12.dp else 4.dp)
        )
        if (themeNote != null) {
            Text(
                themeNote,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
            )
        }
        ColorRow(theme, selected, onChoose)
    }
}

@Composable
private fun ColorRow(colors: List<IconColor>, selected: IconColor?, onChoose: (IconColor) -> Unit, onChooseNone: (() -> Unit)? = null) {
    val context = LocalContext.current
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (onChooseNone != null) {
            ColorCircle(Color.Transparent, stringResource(R.string.color_none), isSelected = selected == null, onClick = onChooseNone) {
                Icon(Icons.Default.Close, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        for (color in colors) {
            val isSelected = color == selected
            ColorCircle(Color(color.background(context)), stringResource(color.label), isSelected, onClick = { onChoose(color) }) {
                if (isSelected) Icon(Icons.Default.Check, contentDescription = null, tint = Color(color.foreground(context)))
            }
        }
    }
}

@Composable
private fun ColorCircle(color: Color, name: String, isSelected: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(color)
            // Also the white one shows on a light background
            .border(
                width = if (isSelected) 3.dp else 1.dp,
                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                shape = CircleShape
            )
            .selectable(selected = isSelected, onClick = onClick, role = Role.RadioButton)
            .semantics { contentDescription = name },
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

/** The ready-made symbols: the chosen one is highlighted. */
@Composable
private fun SymbolChoice(selected: ShortcutSymbol, onChoose: (ShortcutSymbol) -> Unit) {
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        for (symbol in ShortcutSymbol.entries) {
            val isSelected = symbol == selected
            val vector = remember(symbol) { symbol.imageVector() }
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                    .selectable(selected = isSelected, onClick = { onChoose(symbol) }, role = Role.RadioButton),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    vector,
                    contentDescription = null,
                    tint = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(28.dp)
                )
            }
        }
    }
}
