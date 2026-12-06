package com.example.receiver

/** What tapping the listener's notification opens, as set in the settings. */
sealed interface NotificationTap {
    /** As saved. */
    val key: String

    data object History : NotificationTap {
        override val key = "history"
    }

    data object Favorites : NotificationTap {
        override val key = "favorites"
    }

    /** One of the Shortcuts screen ([HomeShortcut]), as if tapped on the Home screen. */
    data class Shortcut(val id: String) : NotificationTap {
        override val key = SHORTCUT_PREFIX + id
    }

    /** A shortcut since deleted: the history instead. Deleting it doesn't change the setting, so that Undo keeps it. */
    fun withShortcuts(shortcutIds: Collection<String>): NotificationTap =
        if (this is Shortcut && id !in shortcutIds) History else this

    companion object {
        private const val SHORTCUT_PREFIX = "shortcut:"

        // A getter: a stored value would be null when History, being set up, sets up this companion
        val DEFAULT: NotificationTap get() = History

        /** [legacyOpensFavorites]: saved until a shortcut could be chosen too, which only had the history or the favorites. */
        fun fromKey(key: String?, legacyOpensFavorites: Boolean? = null): NotificationTap = when {
            key == null -> if (legacyOpensFavorites == true) Favorites else DEFAULT
            key == Favorites.key -> Favorites
            key.startsWith(SHORTCUT_PREFIX) && key.length > SHORTCUT_PREFIX.length -> Shortcut(key.removePrefix(SHORTCUT_PREFIX))
            else -> History
        }
    }
}
