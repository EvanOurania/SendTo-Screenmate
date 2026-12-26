package com.example.receiver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlacePagesTest {

    private val home = "geo:0,0?q=1"
    private val work = "geo:0,0?q=2"
    private val gym = "geo:0,0?q=3"
    private val bar = "geo:0,0?q=4"
    private val duomo = "geo:0,0?q=5"
    private val web = "https://example.com"

    private val sources = PlaceSources(
        // In the order of the Favorites screen
        favorites = listOf(
            FavoriteItem("Casa", home, addedAt = 1, pinned = true),
            FavoriteItem("Lavoro", work, addedAt = 2, pinned = true, pinOrder = 1),
            FavoriteItem("Palestra", gym, addedAt = 3),
            FavoriteItem("Un sito", web, addedAt = 4),
        ),
        history = listOf(
            HistoryItem("Bar", bar, timestamp = 40),
            HistoryItem("Gym, old name", gym, timestamp = 30),
            HistoryItem("Un sito", web, timestamp = 50),
            HistoryItem("Gym, older", gym, timestamp = 10),
        ),
        stats = listOf(
            DestinationStat(duomo, "Duomo", lastOpenedAt = 200, uses = 1),
            DestinationStat(home, "Home", lastOpenedAt = 100, uses = 2),
            DestinationStat(bar, "Bar", lastReceivedAt = 40, uses = 5),
        ),
    )

    private fun shown(vararg sections: PlaceSection, noDuplicates: Boolean = false): List<List<String>> =
        resolvePages(listOf(PlacePage(sections = sections.toList())), sources, noDuplicates)
            .single().sections.map { section -> section.places.map { it.title } }

    @Test
    fun eachSourceInItsOrderWithPlacesOnly() {
        assertEquals(
            listOf(
                listOf("Casa", "Lavoro", "Palestra"),
                listOf("Casa", "Lavoro"),
                listOf("Duomo", "Casa"),
                listOf("Bar", "Palestra", "Palestra"),
                listOf("Bar", "Casa", "Duomo"),
            ),
            shown(
                PlaceSection(source = SectionSource.FAVORITES),
                PlaceSection(source = SectionSource.PINNED_FAVORITES),
                PlaceSection(source = SectionSource.RECENTLY_OPENED, limit = null),
                PlaceSection(source = SectionSource.HISTORY, limit = null, noDuplicates = false),
                PlaceSection(source = SectionSource.MOST_USED, limit = null),
            )
        )
    }

    @Test
    fun theFavoritesNamesAreUsedButNotForThePlacesChosen() {
        val chosen = PlaceSection(source = SectionSource.CHOSEN, places = listOf(Destination("Palestra di via Roma", gym)))
        assertEquals(listOf(listOf("Palestra di via Roma")), shown(chosen))
    }

    @Test
    fun limits() {
        assertEquals(
            listOf(listOf("Casa", "Lavoro"), listOf("Bar")),
            shown(
                PlaceSection(source = SectionSource.FAVORITES, limit = 2),
                PlaceSection(source = SectionSource.HISTORY, limit = 1),
            )
        )
    }

    @Test
    fun noDuplicatesInASection() {
        assertEquals(
            listOf(listOf("Bar", "Palestra")),
            shown(PlaceSection(source = SectionSource.HISTORY, limit = null, noDuplicates = true))
        )
    }

    @Test
    fun noDuplicatesInTheWholeShortcutAcrossPages() {
        val pages = listOf(
            PlacePage(sections = listOf(PlaceSection(source = SectionSource.PINNED_FAVORITES))),
            PlacePage(sections = listOf(PlaceSection(source = SectionSource.MOST_USED, limit = 2))),
        )
        val shown = resolvePages(pages, sources, noDuplicates = true).map { page -> page.sections.single().places.map { it.title } }
        assertEquals("Casa is shown already: the next one takes its place", listOf(listOf("Casa", "Lavoro"), listOf("Bar", "Duomo")), shown)
    }

    @Test
    fun theEmptyPagesHidden() {
        val pinned = PlacePage("1", "Fissati", listOf(PlaceSection(source = SectionSource.PINNED_FAVORITES)))
        val none = PlacePage("2", "Scelti", listOf(PlaceSection(source = SectionSource.CHOSEN)))
        val webOnly = PlacePage("3", "Siti", listOf(PlaceSection(source = SectionSource.CHOSEN, places = listOf(Destination("Un sito", web)))))
        val shortcut = HomeShortcut("a", "", null, kind = ShortcutKind.CHOOSER, pages = listOf(none, pinned, webOnly))

        assertEquals(listOf("Scelti", "Fissati", "Siti"), shortcut.shownPages(sources).map { it.title })
        assertEquals(listOf("Fissati"), shortcut.copy(hideEmptyPages = true).shownPages(sources).map { it.title })
        assertEquals(
            "All empty: one says so",
            listOf("Scelti"),
            shortcut.copy(hideEmptyPages = true, pages = listOf(none, webOnly)).shownPages(sources).map { it.title }
        )
    }

    /** A section with as many places as the [names]. */
    private fun section(title: String, vararg names: String) =
        ShownSection(title, names.map { Destination(it, "geo:0,0?q=$it") }, SectionSource.CHOSEN, iconColor = null)

    /** The pages of a [page] when each has room for [lines]: a place, a section's title and the line between two sections take one each. */
    private fun split(page: ShownPage, lines: Int): List<ShownPage> = page.split { part ->
        part.sections.sumOf { it.places.size + if (it.title.isBlank()) 0 else 1 } + part.sections.size - 1 <= lines
    }

    @Test
    fun thePlacesThatDontFitGoOnOtherPages() {
        val page = ShownPage("Vicini", listOf(section("", "a", "b", "c", "d", "e")))
        assertEquals(
            listOf(
                ShownPage("Vicini", listOf(section("", "a", "b")), part = 1),
                ShownPage("Vicini", listOf(section("", "c", "d")), part = 2),
                ShownPage("Vicini", listOf(section("", "e")), part = 3),
            ),
            split(page, lines = 2)
        )
        assertEquals("All of them fit", listOf(page), split(page, lines = 5))
    }

    @Test
    fun aSectionGoesOnInTheNextPageWithItsTitle() {
        val page = ShownPage("", listOf(section("Preferiti", "a", "b", "c"), section("", "d"), section("", "e")))
        assertEquals(
            listOf(
                ShownPage("", listOf(section("Preferiti", "a", "b")), part = 1),
                ShownPage("", listOf(section("Preferiti", "c")), part = 2),
                ShownPage("", listOf(section("", "d"), section("", "e")), part = 3),
            ),
            split(page, lines = 3)
        )
    }

    @Test
    fun aSectionsTitleIsNeverLeftWithoutPlaces() {
        val page = ShownPage("", listOf(section("", "a", "b"), section("Cronologia", "c")))
        assertEquals(
            "There's room for the line and the title, but not for the place",
            listOf(listOf(section("", "a", "b")), listOf(section("Cronologia", "c"))),
            split(page, lines = 4).map { it.sections }
        )
    }

    @Test
    fun aPlaceIsShownEvenIfItDoesntFit() {
        val page = ShownPage("", listOf(section("Preferiti", "a", "b")))
        assertEquals(
            listOf(listOf(section("Preferiti", "a")), listOf(section("Preferiti", "b"))),
            split(page, lines = 0).map { it.sections }
        )
    }

    @Test
    fun aPageWithoutPlacesStaysOne() {
        val shown = split(ShownPage("Vuota", listOf(section("Preferiti"))), lines = 0).single()
        assertEquals("Vuota", shown.title)
        assertTrue(shown.isEmpty)
    }

    @Test
    fun aSectionMovedToTheEndOfAnotherPage() {
        val a = PlaceSection("a", source = SectionSource.FAVORITES)
        val b = PlaceSection("b", source = SectionSource.HISTORY)
        val c = PlaceSection("c", source = SectionSource.MOST_USED)
        val pages = listOf(PlacePage("1", sections = listOf(a, b)), PlacePage("2", sections = listOf(c)), PlacePage("3"))
        assertEquals(
            listOf(PlacePage("1", sections = listOf(b)), PlacePage("2", sections = listOf(c, a)), PlacePage("3")),
            pages.withSectionMoved(fromPage = 0, sectionIndex = 0, toPage = 1)
        )
        assertEquals(
            "To an empty page",
            listOf(PlacePage("1", sections = listOf(a)), PlacePage("2", sections = listOf(c)), PlacePage("3", sections = listOf(b))),
            pages.withSectionMoved(fromPage = 0, sectionIndex = 1, toPage = 2)
        )
    }

    @Test
    fun movedInAList() {
        assertEquals(listOf("b", "c", "a"), listOf("a", "b", "c").moved(0, 2))
        assertEquals(listOf("c", "a", "b"), listOf("a", "b", "c").moved(2, 0))
        assertEquals(listOf("a", "c", "b"), listOf("a", "b", "c").moved(1, 2))
    }

    @Test
    fun savedAndReadBack() {
        val shortcut = HomeShortcut(
            "a", "Dove vado?", null,
            kind = ShortcutKind.CHOOSER,
            noDuplicates = true,
            hideEmptyPages = true,
            compactPlaces = true,
            noScrolling = true,
            pages = listOf(
                PlacePage(
                    title = "Vicini",
                    sections = listOf(
                        PlaceSection(title = "Scelti", source = SectionSource.CHOSEN, places = listOf(Destination("Casa", home))),
                        PlaceSection(source = SectionSource.HISTORY, limit = 3, iconColor = IconColor.GREEN),
                    )
                ),
                PlacePage(sections = listOf(PlaceSection(source = SectionSource.FAVORITES))),
            ),
            createdAt = 1,
        )
        assertEquals(listOf(shortcut), HomeShortcut.listFromJson(HomeShortcut.listToJson(listOf(shortcut))))
    }

    @Test
    fun thePlacesHaveTheIconOfTheirSection() {
        val page = PlacePage(sections = listOf(PlaceSection(source = SectionSource.FAVORITES, iconColor = IconColor.RED), PlaceSection(source = SectionSource.HISTORY)))
        assertEquals(
            listOf(SectionSource.FAVORITES to IconColor.RED, SectionSource.HISTORY to null),
            resolvePages(listOf(page), sources, noDuplicates = false).single().sections.map { it.source to it.iconColor }
        )
    }

    @Test
    fun aChangedFavoriteChangesInTheShortcuts() {
        val old = Destination("Casa", home)
        val renamed = Destination("Home", home)
        val moved = Destination("Casa", work)
        // The same creation time for all, which otherwise is the current one
        fun shortcut(name: String, destination: Destination) = HomeShortcut("a", name, destination, createdAt = 1)
        val place = shortcut("Casa", old)
        assertEquals(shortcut("Home", renamed), place.withFavoriteChanged(old, renamed))
        assertEquals(shortcut("Casa", moved), place.withFavoriteChanged(old, moved))
        assertEquals("A name of its own stays", shortcut("Mia", moved), place.copy(name = "Mia").withFavoriteChanged(old, moved))
        assertEquals("Another place", place, place.withFavoriteChanged(Destination("Bar", bar), moved))

        val chooser = HomeShortcut(
            "b", "", null, kind = ShortcutKind.CHOOSER,
            pages = listOf(PlacePage("p", sections = listOf(PlaceSection("s", source = SectionSource.CHOSEN, places = listOf(Destination("Casa", home), Destination("Bar", bar)))))),
        )
        val changed = chooser.withFavoriteChanged(old, Destination("Home", work))
        assertEquals(listOf(Destination("Home", work), Destination("Bar", bar)), changed.pages.single().sections.single().places)
    }
}
