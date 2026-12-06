package com.example.receiver

import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import java.util.UUID

/**
 * Shortcuts on the Home screen that navigate to a place: long-pressing a favorite or a history entry
 * adds one. Tapping it opens [ChooserActivity], which goes straight to the app set to open by itself.
 *
 * Android 8+ only: Android 7 launchers would need the INSTALL_SHORTCUT permission and an exported
 * [ChooserActivity], which other apps could then start with any link.
 */
object HomeShortcuts {

    const val EXTRA_FROM_SHORTCUT = "fromShortcut"

    /** Asks the launcher to add the shortcut: it shows its own confirmation. */
    fun requestPin(context: Context, url: String, title: String) {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) {
            Toast.makeText(context, R.string.home_shortcut_unsupported, Toast.LENGTH_LONG).show()
            return
        }
        ShortcutManagerCompat.requestPinShortcut(context, build(context, url, title), null)
    }

    /** After a favorite is renamed: the shortcut of the same link takes the new name, if there is one. */
    fun updateTitle(context: Context, url: String, title: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        ShortcutManagerCompat.updateShortcuts(context, listOf(build(context, url, title)))
    }

    private fun build(context: Context, url: String, title: String): ShortcutInfoCompat {
        val label = title.ifBlank { context.getString(R.string.history_untitled) }
        val intent = Intent(context, ChooserActivity::class.java).apply {
            action = Intent.ACTION_VIEW // Required for a shortcut
            putExtra("url", url)
            putExtra("title", title)
            putExtra(EXTRA_FROM_SHORTCUT, true)
        }
        // One shortcut per link, whether it's added from the favorites or the history
        val id = UUID.nameUUIDFromBytes(url.toByteArray()).toString()
        return ShortcutInfoCompat.Builder(context, id)
            .setShortLabel(label)
            .setLongLabel(label)
            .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_shortcut_place))
            .setIntent(intent)
            .build()
    }
}
