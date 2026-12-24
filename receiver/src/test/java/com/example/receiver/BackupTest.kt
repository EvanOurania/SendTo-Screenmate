package com.example.receiver

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupTest {

    private val photoName = "0a1b2c3d-0000-1111-2222-333344445555.webp"
    private val photoIcon = ShortcutIcon(type = IconType.PHOTO, photo = photoName)
    private val home = FavoriteItem("Casa", "geo:0,0?q=Via%20Roma%201", addedAt = 5, lastOpenedAt = 9, openCount = 2, pinned = true, pinOrder = 1, icon = photoIcon)
    private val news = FavoriteItem("Notizie", "https://example.com", addedAt = 6)
    private val shortcut = HomeShortcut("a", "Casa", Destination("Casa", home.url), icon = photoIcon, createdAt = 7)

    @Test
    fun savedAndReadBack() {
        val photo = ByteArray(300) { it.toByte() }
        val read = Backup.fromJson(Backup(listOf(home, news), listOf(shortcut), mapOf(photoName to photo)).toJson().toString())!!
        assertEquals(listOf(home, news), read.favorites)
        assertEquals(listOf(shortcut), read.shortcuts)
        assertArrayEquals(photo, read.photos.getValue(photoName))
    }

    @Test
    fun otherFilesArentRead() {
        for (text in listOf("", "Hello", "[]", "{}", """{"favorites":[{"url":"https://example.com"}]}""", """{"format":"other"}""")) {
            assertNull(text, Backup.fromJson(text))
        }
        assertTrue(Backup.fromJson("""{"format":"screenmate-receiver-backup"}""")!!.isEmpty)
    }

    @Test
    fun whatCantBeUsedIsLeftOut() {
        val json = JSONObject()
            .put("format", "screenmate-receiver-backup")
            .put("favorites", JSONArray(listOf(news.toJson(), news.toJson(), FavoriteItem("No link", " ", 1).toJson())))
            .put("shortcuts", JSONArray(listOf(shortcut.copy(destination = null).toJson(), shortcut.copy(id = "").toJson())))
        val read = Backup.fromJson(json.toString())!!
        assertEquals(listOf(news), read.favorites)
        assertTrue(read.shortcuts.isEmpty())
    }

    @Test
    fun anIconWithoutItsPhotoGoesBackToTheUsualOne() {
        val lettersIcon = ShortcutIcon(type = IconType.LETTERS, letters = "AB", photo = photoName)
        val backup = Backup(listOf(home, news.copy(icon = lettersIcon)), listOf(shortcut))
        val read = Backup.fromJson(backup.toJson().toString())!!
        assertNull(read.favorites[0].icon)
        assertEquals("Its letters stay", lettersIcon.copy(photo = null), read.favorites[1].icon)
        assertNull(read.shortcuts.single().icon)
    }

    @Test
    fun aPhotoCantBeWrittenElsewhere() {
        val names = listOf("../datastore/favorites.preferences_pb", "../../$photoName", "photo.webp")
        val backup = Backup(
            names.map { FavoriteItem(it, "https://example.com/$it", 1, icon = photoIcon.copy(photo = it)) },
            emptyList(),
            names.associateWith { ByteArray(1) }
        )
        val read = Backup.fromJson(backup.toJson().toString())!!
        assertTrue(read.photos.isEmpty())
        assertTrue(read.favorites.all { it.icon == null })
    }

    @Test
    fun mergingKeepsWhatIsThere() {
        val renamed = home.copy(title = "Casa mia", pinOrder = 0)
        val work = FavoriteItem("Lavoro", "geo:1,1", addedAt = 1, pinned = true, pinOrder = 4)
        val gym = FavoriteItem("Palestra", "geo:2,2", addedAt = 1, pinned = true, pinOrder = 2)
        val merged = mergeFavorites(listOf(renamed), listOf(work, home, news, gym))
        assertEquals(listOf(renamed, work.copy(pinOrder = 2), news, gym.copy(pinOrder = 1)), merged)
        assertEquals("Again: nothing new", merged, mergeFavorites(merged, listOf(work, home, news, gym)))
    }
}
