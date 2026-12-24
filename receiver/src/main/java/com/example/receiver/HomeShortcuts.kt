package com.example.receiver

import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import kotlinx.coroutines.flow.first

/**
 * The [HomeShortcut]s on the Home screen. Tapping one opens [ChooserActivity] with its id, which reads
 * what to do from [ShortcutsRepository], so that editing a shortcut changes the one on the Home screen.
 *
 * Android 8+ only: Android 7 launchers would need the INSTALL_SHORTCUT permission and an exported
 * [ChooserActivity], which other apps could then start with any link.
 */
object HomeShortcuts {

    const val EXTRA_SHORTCUT_ID = "shortcutId"
    /** In the shortcuts added before the Shortcuts screen existed, which had the link in their intent. */
    const val EXTRA_FROM_SHORTCUT = "fromShortcut"

    private const val EXTRA_URL = "url"
    private const val EXTRA_TITLE = "title"

    fun isPinSupported(context: Context): Boolean = ShortcutManagerCompat.isRequestPinShortcutSupported(context)

    /** Asks the launcher to add it: it shows its own confirmation. */
    fun requestPin(context: Context, shortcut: HomeShortcut) {
        if (!isPinSupported(context)) {
            Toast.makeText(context, R.string.home_shortcut_unsupported, Toast.LENGTH_LONG).show()
            return
        }
        ShortcutManagerCompat.requestPinShortcut(context, build(context, shortcut), null)
    }

    /** After it's edited: the one on the Home screen changes too, if it's there. */
    fun update(context: Context, shortcut: HomeShortcut) = update(context, listOf(shortcut))

    private fun update(context: Context, shortcuts: List<HomeShortcut>) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || shortcuts.isEmpty()) return
        ShortcutManagerCompat.updateShortcuts(context, shortcuts.map { build(context, it) })
    }

    /** The ids of the shortcuts on the Home screen, except the deleted ones (see [disable]). */
    fun pinnedIds(context: Context): Set<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return emptySet()
        return ShortcutManagerCompat.getShortcuts(context, ShortcutManagerCompat.FLAG_MATCH_PINNED)
            .filter { it.isEnabled }
            .map { it.id }
            .toSet()
    }

    /** Deleted from the Shortcuts screen: its icon stays on the Home screen, since an app can't remove it, but greyed out. */
    fun disable(context: Context, id: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val message = context.getString(R.string.shortcut_disabled_message, context.getString(R.string.app_name))
        ShortcutManagerCompat.disableShortcuts(context, listOf(id), message)
    }

    /** Its deletion undone (see [disable]). */
    fun enable(context: Context, shortcut: HomeShortcut) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        ShortcutManagerCompat.enableShortcuts(context, listOf(build(context, shortcut)))
    }

    /**
     * Deleted earlier and now back from a file (see [BackupFile]): those whose greyed out icon is still
     * on the Home screen (see [disable]) work again.
     */
    fun enableAgain(context: Context, shortcuts: List<HomeShortcut>) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val disabledIds = ShortcutManagerCompat.getShortcuts(context, ShortcutManagerCompat.FLAG_MATCH_PINNED)
            .filterNot { it.isEnabled }
            .map { it.id }
            .toSet()
        val disabled = shortcuts.filter { it.id in disabledIds }
        disabled.forEach { enable(context, it) }
        update(context, disabled) // They may have been different when they were deleted
    }

    /**
     * "Add to Home screen" on a favorite or a history entry: the place's shortcut, made the first time,
     * with the favorite's own icon ([icon]) if it has one.
     */
    suspend fun addForPlace(context: Context, url: String, title: String, icon: ShortcutIcon? = null) {
        if (!isPinSupported(context)) {
            Toast.makeText(context, R.string.home_shortcut_unsupported, Toast.LENGTH_LONG).show()
            return
        }
        val repository = ShortcutsRepository(context)
        val shortcut = repository.shortcuts.first().firstOrNull { it.kind == ShortcutKind.PLACE && it.destination?.url == url }
            ?: HomeShortcut(HomeShortcut.newId(), title, Destination(title, url), icon = icon?.takeUnless { it.isDefault }).also { repository.save(it) }
        requestPin(context, shortcut)
    }

    /** The name or the link of a favorite was changed: in the shortcuts, where it's as it was it changes too. */
    suspend fun onFavoriteChanged(context: Context, old: Destination, new: Destination) {
        // Now a web page: the shortcuts are for places only
        if (!MapsUtils.isLocationLink(new.url)) return
        val repository = ShortcutsRepository(context)
        val changed = repository.shortcuts.first().mapNotNull { shortcut ->
            shortcut.withFavoriteChanged(old, new).takeIf { it != shortcut }
        }
        changed.forEach { repository.save(it) }
        update(context, changed)
    }

    /**
     * The device's theme colors changed (e.g. with a new wallpaper): the shortcuts that have them get
     * their icon made again. Checked at each start of the app, which can't learn of the change sooner.
     */
    suspend fun refreshThemeIcons(context: Context) {
        val colors = IconColor.themeColors(context) ?: return
        val repository = ShortcutsRepository(context)
        if (repository.themeColors() == colors) return
        update(context, repository.shortcuts.first().filter { it.icon?.usesThemeColor == true })
        repository.saveThemeColors(colors)
    }

    /**
     * The shortcuts added from the favorites and the history before the Shortcuts screen existed, which
     * have the link in their intent: they go into it, and get the id in their intent instead. Checked
     * at each start, at no cost once there are none left.
     */
    suspend fun importLegacy(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val pinned = ShortcutManagerCompat.getShortcuts(context, ShortcutManagerCompat.FLAG_MATCH_PINNED)
            .filter { it.intent.hasExtra(EXTRA_URL) }
        if (pinned.isEmpty()) return
        // They navigated right away: with the settings' apps and no delay
        val navigator = ReceiverRepository(context).navigatorSettings.first().copy(delaySeconds = 0)
        val legacy = pinned.map { info ->
            val url = info.intent.getStringExtra(EXTRA_URL).orEmpty()
            val title = info.intent.getStringExtra(EXTRA_TITLE).orEmpty()
            HomeShortcut(info.id, info.shortLabel.toString(), Destination(title, url), navigator = navigator)
        }
        ShortcutsRepository(context).addMissing(legacy)
        update(context, legacy)
    }

    private fun build(context: Context, shortcut: HomeShortcut): ShortcutInfoCompat {
        val intent = Intent(context, ChooserActivity::class.java).apply {
            action = Intent.ACTION_VIEW // Required for a shortcut
            putExtra(EXTRA_SHORTCUT_ID, shortcut.id)
        }
        val label = shortcut.label(context)
        return ShortcutInfoCompat.Builder(context, shortcut.id)
            .setShortLabel(label)
            .setLongLabel(label)
            .setIcon(ShortcutIcons.iconCompat(context, shortcut.icon))
            .setIntent(intent)
            .build()
    }
}
