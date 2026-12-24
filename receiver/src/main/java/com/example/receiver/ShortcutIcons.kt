package com.example.receiver

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import androidx.annotation.ColorRes
import androidx.annotation.StringRes
import androidx.core.graphics.PathParser
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.IconCompat
import androidx.core.graphics.scale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.text.BreakIterator
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** What a shortcut's icon shows. */
enum class IconType(val key: String, @param:StringRes val label: Int) {
    SYMBOL("symbol", R.string.icon_symbol),
    LETTERS("letters", R.string.icon_letters),
    PHOTO("photo", R.string.icon_photo);

    companion object {
        fun fromKey(key: String?): IconType = entries.firstOrNull { it.key == key } ?: SYMBOL
    }
}

/**
 * A background for the icons, with the color of the symbol or the letters on it. Those of the device's
 * theme (Android 12+) are read when the icon is made, and made again when they change: see
 * [HomeShortcuts.refreshThemeIcons].
 */
@SuppressLint("InlinedApi") // The theme's colors are read on Android 12+ only
enum class IconColor(
    val key: String,
    @param:StringRes val label: Int,
    private val fixedBackground: Long = 0,
    private val fixedForeground: Long = 0,
    @param:ColorRes private val themeBackground: Int = 0,
    @param:ColorRes private val themeForeground: Int = 0,
) {
    // As the app's icon: the default
    WHITE("white", R.string.color_white, 0xFFFFFFFF, 0xFF36808A),
    TEAL("teal", R.string.color_teal, 0xFF36808A, 0xFFFFFFFF),
    BLUE("blue", R.string.color_blue, 0xFF1E88E5, 0xFFFFFFFF),
    PURPLE("purple", R.string.color_purple, 0xFF8E24AA, 0xFFFFFFFF),
    PINK("pink", R.string.color_pink, 0xFFD81B60, 0xFFFFFFFF),
    RED("red", R.string.color_red, 0xFFE53935, 0xFFFFFFFF),
    ORANGE("orange", R.string.color_orange, 0xFFF4511E, 0xFFFFFFFF),
    YELLOW("yellow", R.string.color_yellow, 0xFFFDD835, 0xFF212121),
    GREEN("green", R.string.color_green, 0xFF43A047, 0xFFFFFFFF),
    BROWN("brown", R.string.color_brown, 0xFF6D4C41, 0xFFFFFFFF),
    GREY("grey", R.string.color_grey, 0xFF546E7A, 0xFFFFFFFF),
    BLACK("black", R.string.color_black, 0xFF212121, 0xFFFFFFFF),

    // The device's theme: light, as the themed icons of the Pixel launcher, and dark
    THEME1_LIGHT("theme1_light", R.string.color_theme1_light, themeBackground = android.R.color.system_accent1_100, themeForeground = android.R.color.system_accent1_700),
    THEME2_LIGHT("theme2_light", R.string.color_theme2_light, themeBackground = android.R.color.system_accent2_100, themeForeground = android.R.color.system_accent2_700),
    THEME3_LIGHT("theme3_light", R.string.color_theme3_light, themeBackground = android.R.color.system_accent3_100, themeForeground = android.R.color.system_accent3_700),
    THEME1_DARK("theme1_dark", R.string.color_theme1_dark, themeBackground = android.R.color.system_accent1_800, themeForeground = android.R.color.system_accent1_100),
    THEME2_DARK("theme2_dark", R.string.color_theme2_dark, themeBackground = android.R.color.system_accent2_800, themeForeground = android.R.color.system_accent2_100),
    THEME3_DARK("theme3_dark", R.string.color_theme3_dark, themeBackground = android.R.color.system_accent3_800, themeForeground = android.R.color.system_accent3_100);

    val isTheme: Boolean get() = themeBackground != 0

    /** ARGB. Before Android 12, those of the theme are white. */
    fun background(context: Context): Int = when {
        !isTheme -> fixedBackground.toInt()
        isThemeAvailable -> context.getColor(themeBackground)
        else -> WHITE.background(context)
    }

    fun foreground(context: Context): Int = when {
        !isTheme -> fixedForeground.toInt()
        isThemeAvailable -> context.getColor(themeForeground)
        else -> WHITE.foreground(context)
    }

    companion object {
        /** The device's theme colors are there from Android 12. */
        val isThemeAvailable: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

        fun fromKey(key: String?): IconColor = entries.firstOrNull { it.key == key } ?: WHITE

        /** As the icons get them: when they change, those icons are to be made again. Null before Android 12. */
        fun themeColors(context: Context): String? = if (isThemeAvailable) {
            entries.filter { it.isTheme }.joinToString(",") { "${it.background(context)}/${it.foreground(context)}" }
        } else null
    }
}

/**
 * A shortcut's or a favorite's own icon (see [HomeShortcut.icon] and [FavoriteItem.icon]). It keeps what
 * was chosen for each [IconType], so that going back to one finds it as it was.
 */
data class ShortcutIcon(
    val type: IconType = IconType.SYMBOL,
    val symbol: ShortcutSymbol = ShortcutSymbol.PLACE,
    /** For [IconType.LETTERS]: up to [MAX_LETTERS] letters or emoji. */
    val letters: String = "",
    /** Behind the symbol, the letters or, where the photo doesn't reach or is transparent, the photo. */
    val color: IconColor = IconColor.WHITE,
    /** For [IconType.PHOTO]: its file (see [ShortcutIcons.photoFile]). */
    val photo: String? = null,
) {
    /** Looks like the icon of the shortcuts without one of their own. */
    val isDefault: Boolean get() = type == IconType.SYMBOL && symbol == ShortcutSymbol.PLACE && color == IconColor.WHITE

    /** Its colors change with the device's theme. */
    val usesThemeColor: Boolean get() = color.isTheme

    /** Has what it shows. */
    val isComplete: Boolean get() = when (type) {
        IconType.SYMBOL -> true
        IconType.LETTERS -> letters.isNotBlank()
        IconType.PHOTO -> photo != null
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("type", type.key)
        put("symbol", symbol.key)
        put("letters", letters)
        put("color", color.key)
        photo?.let { put("photo", it) }
    }

    companion object {
        const val MAX_LETTERS = 4

        fun fromJson(json: JSONObject?): ShortcutIcon? = json?.let {
            ShortcutIcon(
                type = IconType.fromKey(it.optString("type")),
                symbol = ShortcutSymbol.fromKey(it.optString("symbol")),
                letters = it.optString("letters"),
                color = IconColor.fromKey(it.optString("color")),
                photo = it.optString("photo").ifBlank { null },
            )
        }

        /** The first [max] characters as they're seen: an emoji made of more than one counts as one. */
        fun limitLetters(text: String, max: Int = MAX_LETTERS): String {
            val characters = BreakIterator.getCharacterInstance().apply { setText(text) }
            var end = 0
            repeat(max) {
                val next = characters.following(end)
                if (next == BreakIterator.DONE) return text
                end = next
            }
            return text.substring(0, end)
        }
    }
}

/** Makes the shortcuts' and the favorites' icons: see [ShortcutIcon]. */
object ShortcutIcons {
    /** Pixels of the icons made: 108 dp, an adaptive icon's size, at the highest density. */
    const val SIZE = 432
    // Of a photo's shorter side, so that it can be enlarged, and of its longer one
    private const val DECODED_SIZE = SIZE * 3
    private const val MAX_DECODED_SIZE = 4096
    private const val PHOTO_DIR = "shortcut_icons"
    // Of an adaptive icon's square, the launcher shows the middle 72 dp of 108, in its own shape
    private const val SYMBOL_PART = 48f / 108f
    private const val LETTERS_WIDTH_PART = 52f / 108f
    private const val LETTERS_SIZE_PART = 44f / 108f

    fun photoFile(context: Context, name: String) = File(File(context.filesDir, PHOTO_DIR), name)

    /** For the Home screen: without one of its own, the app's icon for the shortcuts, with its themed version. */
    fun iconCompat(context: Context, icon: ShortcutIcon?): IconCompat =
        if (icon == null || icon.isDefault) IconCompat.createWithResource(context, R.mipmap.ic_shortcut_place)
        else IconCompat.createWithAdaptiveBitmap(render(context, icon, SIZE))

    /**
     * An adaptive icon's whole square, [size] pixels wide: the launcher shows its middle two thirds.
     * Null [icon]: that of the shortcuts without one of their own.
     */
    fun render(context: Context, icon: ShortcutIcon?, size: Int): Bitmap {
        val bitmap = createBitmap(size, size)
        val canvas = Canvas(bitmap)
        val style = icon ?: ShortcutIcon()
        when (style.type) {
            IconType.SYMBOL -> drawSymbol(context, canvas, style, size)
            IconType.LETTERS -> drawLetters(context, canvas, style, size)
            IconType.PHOTO -> {
                val photo = style.photo?.let { BitmapFactory.decodeFile(photoFile(context, it).path) }
                if (photo != null) {
                    canvas.drawColor(style.color.background(context))
                    canvas.drawBitmap(photo, null, Rect(0, 0, size, size), Paint(Paint.FILTER_BITMAP_FLAG))
                } else {
                    // Its file is gone
                    drawSymbol(context, canvas, ShortcutIcon(), size)
                }
            }
        }
        return bitmap
    }

    private fun drawSymbol(context: Context, canvas: Canvas, icon: ShortcutIcon, size: Int) {
        canvas.drawColor(icon.color.background(context))
        val path: Path = PathParser.createPathFromPathData(icon.symbol.pathData)
        if (icon.symbol.evenOdd) path.fillType = Path.FillType.EVEN_ODD
        val side = size * SYMBOL_PART
        path.transform(Matrix().apply {
            setScale(side / 24f, side / 24f)
            postTranslate((size - side) / 2, (size - side) / 2)
        })
        canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = icon.color.foreground(context) })
    }

    private fun drawLetters(context: Context, canvas: Canvas, icon: ShortcutIcon, size: Int) {
        canvas.drawColor(icon.color.background(context))
        val text = icon.letters.trim()
        if (text.isEmpty()) return
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = icon.color.foreground(context)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            textSize = size * LETTERS_SIZE_PART
        }
        // Smaller when they're too wide
        val width = paint.measureText(text)
        val maxWidth = size * LETTERS_WIDTH_PART
        if (width > maxWidth) paint.textSize *= maxWidth / width
        // In the middle, as they're drawn (an emoji or lowercase letters stand differently on the line)
        val bounds = Rect()
        paint.getTextBounds(text, 0, text.length, bounds)
        canvas.drawText(text, size / 2f, size / 2f - bounds.exactCenterY(), paint)
    }

    /** The photo at [uri], to be placed in an icon (see [PhotoPlacement]). Null when it can't be read. */
    suspend fun loadPhoto(context: Context, uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
        try {
            decode(context, uri)
        } catch (_: Exception) {
            // Not an image, gone, or not allowed
            null
        }
    }

    /**
     * Keeps a copy of [photo] for an icon, as placed in its square: [SIZE] wide, transparent where the
     * photo doesn't reach. Its file name, or null when it can't be saved.
     */
    suspend fun savePhoto(context: Context, photo: Bitmap, placement: PhotoPlacement): String? = withContext(Dispatchers.IO) {
        try {
            // Halved until it's less than twice as big as it's drawn: drawn much smaller, it would lose its detail unevenly
            var source = photo
            while (min(source.width, source.height) > 2 * placement.size * SIZE) source = source.scale(source.width / 2, source.height / 2)
            val square = createBitmap(SIZE, SIZE)
            placement.draw(Canvas(square), source, SIZE.toFloat())
            val name = "${UUID.randomUUID()}.webp"
            val file = photoFile(context, name)
            file.parentFile?.mkdirs()
            @Suppress("DEPRECATION") // The new one is there from Android 11
            val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
            file.outputStream().use { square.compress(format, 90, it) }
            name
        } catch (_: Exception) {
            // No space left
            null
        }
    }

    /** At least [DECODED_SIZE] on its shorter side, when it's that big and not too long; turned as it was taken. */
    private fun decode(context: Context, uri: Uri): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                // To be drawn on a Canvas
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val shorter = min(info.size.width, info.size.height)
                val longer = max(info.size.width, info.size.height)
                val ratio = min(DECODED_SIZE.toFloat() / shorter, MAX_DECODED_SIZE.toFloat() / longer)
                if (ratio < 1) {
                    decoder.setTargetSize((info.size.width * ratio).roundToInt(), (info.size.height * ratio).roundToInt())
                }
            }
        }
        // Before Android 9: not turned as it was taken
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return null
        var sample = 1
        while (
            min(bounds.outWidth, bounds.outHeight) / (sample * 2) >= DECODED_SIZE ||
            max(bounds.outWidth, bounds.outHeight) / sample > MAX_DECODED_SIZE
        ) sample *= 2
        return context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    }

    /**
     * Deletes the photos that no shortcut or favorite has: replaced, or chosen in an editor closed
     * without saving. Not those of the last hour, which an editor still open may have. [icons]: all
     * those of the shortcuts and the favorites.
     */
    suspend fun deleteUnusedPhotos(context: Context, icons: List<ShortcutIcon>) = withContext(Dispatchers.IO) {
        val used = icons.mapNotNull { it.photo }.toSet()
        val recent = System.currentTimeMillis() - 60 * 60 * 1000
        File(context.filesDir, PHOTO_DIR).listFiles()
            ?.filter { it.name !in used && it.lastModified() < recent }
            ?.forEach { it.delete() }
    }
}
