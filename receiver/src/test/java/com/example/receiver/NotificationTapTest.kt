package com.example.receiver

import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationTapTest {

    @Test
    fun readsBackAsSaved() {
        for (tap in listOf(NotificationTap.History, NotificationTap.Favorites, NotificationTap.Shortcut("4f1c-id"))) {
            assertEquals(tap, NotificationTap.fromKey(tap.key))
        }
    }

    @Test
    fun keepsTheChoiceSavedBeforeShortcuts() {
        assertEquals(NotificationTap.Favorites, NotificationTap.fromKey(null, legacyOpensFavorites = true))
        assertEquals(NotificationTap.History, NotificationTap.fromKey(null, legacyOpensFavorites = false))
        assertEquals(NotificationTap.History, NotificationTap.fromKey(null))
        // Once saved again, the old setting no longer counts
        assertEquals(NotificationTap.History, NotificationTap.fromKey(NotificationTap.History.key, legacyOpensFavorites = true))
    }

    @Test
    fun opensTheHistoryForWhatItDoesNotKnow() {
        assertEquals(NotificationTap.History, NotificationTap.fromKey("shortcut:"))
        assertEquals(NotificationTap.History, NotificationTap.fromKey("something newer"))
    }

    @Test
    fun opensTheHistoryInsteadOfADeletedShortcut() {
        val tap = NotificationTap.Shortcut("kept")
        assertEquals(tap, tap.withShortcuts(listOf("other", "kept")))
        assertEquals(NotificationTap.History, tap.withShortcuts(listOf("other")))
        assertEquals(NotificationTap.Favorites, NotificationTap.Favorites.withShortcuts(emptyList()))
    }
}
