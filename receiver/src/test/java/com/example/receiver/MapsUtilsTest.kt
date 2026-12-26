package com.example.receiver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MapsUtilsTest {

    @Test
    fun testIsGoogleMapsLink() {
        // Simple containment checks as per implementation
        assertTrue("Contains google. and /maps/", MapsUtils.isGoogleMapsLink("https://www.google.com/maps/place/Colosseo/"))
        assertTrue("Contains goo.gl", MapsUtils.isGoogleMapsLink("https://goo.gl/maps/abcde"))
    }

    @Test
    fun testIsLocationLink() {
        assertTrue("geo: link", MapsUtils.isLocationLink("geo:41.8902,12.4922?q=Colosseo"))
        assertTrue("Google Maps link", MapsUtils.isLocationLink("https://www.google.com/maps/place/Colosseo/"))
        assertTrue("Google Maps short link", MapsUtils.isLocationLink("https://maps.app.goo.gl/abcde"))
        assertFalse("Web link", MapsUtils.isLocationLink("https://www.example.com/page"))
        assertFalse("Text", MapsUtils.isLocationLink("Via del Corso 1, Roma"))
    }

    @Test
    fun testDestinationFromText() {
        assertEquals(
            Destination("Via Roma 1, Milano", "geo:0,0?q=Via%20Roma%201%2C%20Milano"),
            MapsUtils.destinationFromText("  Via Roma 1, Milano ")
        )
        assertEquals(
            Destination("Casa", "geo:45.4642,9.19?q=45.4642,9.19"),
            MapsUtils.destinationFromText("45.4642, 9.19", name = "Casa")
        )
        // As Google Maps shares a place: its name, then the link
        assertEquals(
            Destination("Colosseo", "https://maps.app.goo.gl/abc"),
            MapsUtils.destinationFromText("Colosseo\nhttps://maps.app.goo.gl/abc")
        )
        assertEquals(
            Destination("Colosseo", "https://www.google.com/maps/place/Colosseo/@41.89,12.49,17z"),
            MapsUtils.destinationFromText("https://www.google.com/maps/place/Colosseo/@41.89,12.49,17z")
        )
        assertEquals(null, MapsUtils.destinationFromText("   "))
    }

    @Test
    fun testWazeUriForTypedAddress() {
        // Waze searches for the address, not for the whole geo: link
        assertEquals(
            "waze://?q=Via+Roma+1%2C+Milano&navigate=yes",
            MapsUtils.getWazeUri("geo:0,0?q=Via%20Roma%201%2C%20Milano", "Via Roma 1, Milano")
        )
    }

    @Test
    fun testIsMapLink() {
        assertTrue("Google Maps link", MapsUtils.isMapLink("https://www.google.com/maps/place/Colosseo/"))
        assertTrue("Waze link", MapsUtils.isMapLink("https://www.waze.com/ul?ll=41.89,12.49"))
        // Test false positive
        assertFalse("Generic Google Search", MapsUtils.isMapLink("https://www.google.com/search?q=pizza"))
    }

    @Test
    fun testExtractCoordinates() {
        // Test AT_COORDS regex: @([-+]?\\d+\\.\\d+),([-+]?\\d+\\.\\d+)
        val url = "https://www.google.com/maps/@41.8902,12.4922,15z"
        assertEquals("41.8902,12.4922", MapsUtils.extractCoordinates(url))
        
        // Test GENERIC_COORDS regex: ([-+]?\\d+\\.\\d+)\\s*,\\s*([-+]?\\d+\\.\\d+)
        assertEquals("41.89,12.49", MapsUtils.extractCoordinates("41.89, 12.49"))
    }

    @Test
    fun testExtractCoordinatesUsesDirectionsDestination() {
        // Directions from Rome to Milan: the destination is the last waypoint, not the first
        val url = "https://www.google.com/maps/dir/Roma/Milano/@43.5,10.9,7z/data=!3m1!4b1!4m13!4m12" +
            "!1m5!1m1!1s0x132f6196f9928ebb:0xb90f770693656e38!2m2!1d12.4963655!2d41.9027835" +
            "!1m5!1m1!1s0x4786c1493f1275e7:0x3cffcd13c6740e8d!2m2!1d9.1899820!2d45.4642035"
        assertEquals("45.4642035,9.1899820", MapsUtils.extractCoordinates(url))
    }

    @Test
    fun testWazeUriForRealDirectionsLink() {
        // Where a real maps.app.goo.gl route link redirects to: 4 stops, the last one is the destination
        val url = "https://www.google.com/maps/dir/Centro+%E0%B8%AD%E0%B9%88%E0%B8%AD%E0%B8%99%E0%B8%99%E0%B8%B8%E0%B8%8A/" +
            "ANAPANA+-+Lad+Krabang/%E0%B8%AA%E0%B8%A3%E0%B8%B2%E0%B8%8D%E0%B8%AA%E0%B8%B4%E0%B8%A3%E0%B8%B4/" +
            "%E0%B8%9A%E0%B8%A3%E0%B8%B4%E0%B8%97%E0%B8%B2%E0%B9%80%E0%B8%99%E0%B8%B5%E0%B8%A2/" +
            "@13.6860887,100.731166,12z/data=!4m26!4m25" +
            "!1m5!1m1!1s0x311d67ac86235af1:0x8410ef05f53686d9!2m2!1d100.7392196!2d13.723162" +
            "!1m5!1m1!1s0x311d67835fe657d5:0xcb0331728d125c3b!2m2!1d100.7930087!2d13.7204914" +
            "!1m5!1m1!1s0x311d6778a9e16419:0xcfb638412001d639!2m2!1d100.795794!2d13.7008666" +
            "!1m5!1m1!1s0x311d5b87b96c8fe9:0xe3809f382f1c3e37!2m2!1d100.786181!2d13.6522024" +
            "!3e0?authuser=0&coh=198943&entry=tts"
        assertEquals("waze://?ll=13.6522024,100.786181&navigate=yes", MapsUtils.getWazeUri(url, "Centro"))
        // The first stop after the start (Centro) is the second one, with the second coordinate pair
        assertEquals("waze://?ll=13.7204914,100.7930087&navigate=yes", MapsUtils.getWazeUri(url, "Centro", firstStop = true))
    }

    @Test
    fun testWazeUriWithoutNavigating() {
        // With coordinates Waze shows the way there, and the user starts navigating
        val place = "https://www.google.com/maps/place/Colosseo/@41.8902102,12.4922309,17z/data=!3m1!4b1!4m6!3m5" +
            "!1s0x132f61b6532013ad:0x28f1c82e908503c4!8m2!3d41.8902102!4d12.4922309"
        val preview = "waze://?ll=41.8902102,12.4922309&navigate=yes&overview=yes"
        assertEquals(preview, MapsUtils.getWazeUri(place, "", navigate = false))
        assertEquals("Typed", preview, MapsUtils.getWazeUri("geo:41.8902102,12.4922309?q=41.8902102,12.4922309", "Gita", navigate = false))
        assertEquals(
            "Route",
            preview,
            MapsUtils.getWazeUri("https://www.google.com/maps/dir/?api=1&destination=41.8902102,12.4922309", "Gita", navigate = false)
        )
        assertEquals(
            "waze://?q=Firenze",
            MapsUtils.getWazeUri("https://www.google.com/maps/dir/Roma/Firenze/Milano", "", firstStop = true, navigate = false)
        )
        assertEquals(
            "waze://?q=https%3A%2F%2Fmaps.app.goo.gl%2Fabc123",
            MapsUtils.getWazeUri("https://maps.app.goo.gl/abc123", "", navigate = false)
        )
    }

    @Test
    fun testWazeUriForFirstStop() {
        // From the user's location (empty start), the only stop is also the first one
        assertEquals(
            "waze://?ll=41.8902102,12.4922309&navigate=yes",
            MapsUtils.getWazeUri(
                "https://www.google.com/maps/dir//Colosseo,+Roma/@41.89,12.49,15z/data=!4m8!4m7!1m0" +
                    "!1m5!1m1!1s0x132f61b6532013ad:0x28f1c82e908503c4!2m2!1d12.4922309!2d41.8902102",
                "",
                firstStop = true
            )
        )
        assertEquals(
            "waze://?q=Firenze&navigate=yes",
            MapsUtils.getWazeUri("https://www.google.com/maps/dir/Roma/Firenze/Milano/@43.5,10.9,7z", "", firstStop = true)
        )
        assertEquals(
            "waze://?q=Firenze&navigate=yes",
            MapsUtils.getWazeUri(
                "https://www.google.com/maps/dir/?api=1&origin=Roma&destination=Milano&waypoints=Firenze%7CBologna",
                "",
                firstStop = true
            )
        )
        // Without stops in between, the first stop is the destination
        assertEquals(
            "waze://?q=Milano&navigate=yes",
            MapsUtils.getWazeUri("https://www.google.com/maps/dir/?api=1&origin=Roma&destination=Milano", "", firstStop = true)
        )
        assertEquals(
            "waze://?q=Firenze&navigate=yes",
            MapsUtils.getWazeUri("https://maps.google.com/maps?saddr=Roma&daddr=Firenze+to:Milano", "", firstStop = true)
        )
        assertEquals(
            "waze://?q=Milano&navigate=yes",
            MapsUtils.getWazeUri("https://maps.google.com/maps?saddr=Roma&daddr=Firenze+to:Milano", "")
        )
    }

    @Test
    fun testWazeUriForDirectionsFromCurrentLocation() {
        // Empty start = current location, which has no coordinates in the route details
        val url = "https://www.google.com/maps/dir//Colosseo,+Roma/@41.89,12.49,15z/data=!4m8!4m7!1m0" +
            "!1m5!1m1!1s0x132f61b6532013ad:0x28f1c82e908503c4!2m2!1d12.4922309!2d41.8902102"
        assertEquals("waze://?ll=41.8902102,12.4922309&navigate=yes", MapsUtils.getWazeUri(url, ""))
    }

    @Test
    fun testWazeUriForDirectionsWithoutCoordinates() {
        // Without route details, search the destination instead of using the map center (@...)
        val url = "https://www.google.com/maps/dir/Roma/Milano,+MI/@43.5,10.9,7z"
        assertEquals("waze://?q=Milano%2C+MI&navigate=yes", MapsUtils.getWazeUri(url, "Roma"))
    }

    @Test
    fun testWazeUriForDirectionsApiLinks() {
        assertEquals(
            "waze://?ll=45.4642,9.19&navigate=yes",
            MapsUtils.getWazeUri("https://www.google.com/maps/dir/?api=1&origin=Roma&destination=45.4642,+9.19", "")
        )
        assertEquals(
            "waze://?q=Milano&navigate=yes",
            MapsUtils.getWazeUri("https://maps.google.com/maps?saddr=Roma&daddr=Milano", "")
        )
    }

    @Test
    fun testWazeUriForPlaceWithCoordinates() {
        val url = "https://www.google.com/maps/place/Colosseo/@41.8902102,12.4922309,17z/data=!3m1!4b1!4m6!3m5" +
            "!1s0x132f61b6532013ad:0x28f1c82e908503c4!8m2!3d41.8902102!4d12.4922309"
        // Without the name, from the link or the title: with it Waze stops at the preview of the route
        val expected = "waze://?ll=41.8902102,12.4922309&navigate=yes"
        assertEquals(expected, MapsUtils.getWazeUri(url, ""))
        assertEquals(expected, MapsUtils.getWazeUri("geo:41.8902102,12.4922309?q=41.8902102,12.4922309", "Gita"))
    }

    // Where a real maps.app.goo.gl link to a place shared from the app redirects to: no coordinates
    private val shortPlaceUrl = "https://maps.app.goo.gl/v4MDUi9mCrh3mNjz8"
    private val fullPlaceUrl = "https://maps.google.com?q=Caf%C3%A9+Heinemann,+Bismarckstra%C3%9Fe+91,+41061+M%C3%B6nchengladbach" +
        "&ftid=0x47b8ac99b0a68bdd:0x8024629be3e9996&entry=gps"
    // The form that newer ones redirect to
    private val newerFullPlaceUrl = "https://www.google.com/maps/place/Colosseo,+Piazza+del+Colosseo,+1,+00184+Roma+RM" +
        "/data=!4m2!3m1!1s0x132f61b6532013ad:0x28f1c82e908503c4!18m1!1e1?utm_source=mstt_1&entry=gps"

    @Test
    fun testWazeUriForExpandedShortLink() {
        // Without coordinates, Waze searches for the place's name and address: it doesn't open the link
        assertEquals(
            "waze://?q=Caf%C3%A9+Heinemann%2C+Bismarckstra%C3%9Fe+91%2C+41061+M%C3%B6nchengladbach&navigate=yes",
            MapsUtils.getWazeUri(shortPlaceUrl, fullPlaceUrl, "Café Heinemann")
        )
        assertEquals(
            "waze://?q=Colosseo%2C+Piazza+del+Colosseo%2C+1%2C+00184+Roma+RM&navigate=yes",
            MapsUtils.getWazeUri("https://maps.app.goo.gl/abc123", newerFullPlaceUrl, "Colosseo")
        )
        // Not expanded, e.g. offline: there's only the short link
        assertEquals(
            "waze://?q=https%3A%2F%2Fmaps.app.goo.gl%2Fv4MDUi9mCrh3mNjz8&navigate=yes",
            MapsUtils.getWazeUri(shortPlaceUrl, shortPlaceUrl, "Café Heinemann")
        )
        // A dropped pin's full link has its coordinates
        assertEquals(
            "waze://?ll=39.920439,116.331538&navigate=yes",
            MapsUtils.getWazeUri(
                "https://maps.app.goo.gl/FP3EV7tTUKYbmcVp7",
                "https://www.google.com/maps/search/39.920439,+116.331538?entry=tts",
                "Dropped pin"
            )
        )
    }

    @Test
    fun testWazeWarning() {
        // Nothing to say: an address, coordinates, a route
        assertEquals(null, MapsUtils.getWazeWarning(shortPlaceUrl, fullPlaceUrl, "Café Heinemann"))
        assertEquals(null, MapsUtils.getWazeWarning("https://maps.app.goo.gl/abc123", newerFullPlaceUrl, "Colosseo"))
        val pin = "https://www.google.com/maps/search/39.920439,+116.331538?entry=tts"
        assertEquals(null, MapsUtils.getWazeWarning("https://maps.app.goo.gl/abc123", pin, "Dropped pin"))
        val route = "https://www.google.com/maps/dir/?api=1&origin=Roma&waypoints=Firenze&destination=45.4642,9.19"
        assertEquals(null, MapsUtils.getWazeWarning(route, route, ""))
        // Its first stop, instead, has only a name
        assertEquals(WazeWarning.NAME_ONLY, MapsUtils.getWazeWarning(route, route, "", firstStop = true))

        val nameOnly = "https://www.google.com/maps/place/Bar+Sport/data=!4m2!3m1!1s0x132f61b6532013ad:0x28f1c82e908503c4"
        assertEquals(WazeWarning.NAME_ONLY, MapsUtils.getWazeWarning("https://maps.app.goo.gl/abc123", nameOnly, "Bar Sport"))

        // Not expanded: Google didn't answer, or the link doesn't exist anymore
        assertEquals(WazeWarning.NO_DESTINATION, MapsUtils.getWazeWarning(shortPlaceUrl, shortPlaceUrl, "Café Heinemann"))
        // Unless the title has the coordinates, as for a dropped pin
        val pinTitle = "41°53'24.8\"N 12°29'32.2\"E"
        assertEquals(null, MapsUtils.getWazeWarning(shortPlaceUrl, shortPlaceUrl, pinTitle))

        // Typed by the user
        val typed = "geo:0,0?q=Colosseo"
        assertEquals(null, MapsUtils.getWazeWarning(typed, typed, "Colosseo"))
    }

    @Test
    fun testExtractPlaceText() {
        assertEquals("Colosseo, Piazza del Colosseo, 1, 00184 Roma RM", MapsUtils.extractPlaceText(newerFullPlaceUrl))
        // The house number's "/" is part of the address
        assertEquals("Bar, Via Roma, 1/A, Milano", MapsUtils.extractPlaceText("https://www.google.com/maps/place/Bar,+Via+Roma,+1%2FA,+Milano/data=!4m2"))
        assertEquals("Via Roma 1, Milano", MapsUtils.extractPlaceText("https://www.google.com/maps/search/?api=1&query=Via+Roma+1%2C+Milano"))
        assertEquals(null, MapsUtils.extractPlaceText(shortPlaceUrl))
        assertEquals(null, MapsUtils.extractPlaceText("https://www.google.com/search?q=pizza"))
    }

    @Test
    fun testExtractAddress() {
        // Without the name, which is the title
        assertEquals("Bismarckstraße 91, 41061 Mönchengladbach", MapsUtils.extractAddress(fullPlaceUrl, "Café Heinemann"))
        assertEquals("Piazza del Colosseo, 1, 00184 Roma RM", MapsUtils.extractAddress(newerFullPlaceUrl, "colosseo"))
        // Also when the title is another one, or only its beginning
        assertEquals("Piazza del Colosseo, 1, 00184 Roma RM", MapsUtils.extractAddress(newerFullPlaceUrl, "Gita a Roma"))
        assertEquals("Piazza del Colosseo, 1, 00184 Roma RM", MapsUtils.extractAddress(newerFullPlaceUrl, "Colos"))
        assertEquals("The title is the street", "00184 Roma RM", MapsUtils.extractAddress(newerFullPlaceUrl, "Piazza del Colosseo, 1"))
        // Without a title, the name is only here
        val whole = "Colosseo, Piazza del Colosseo, 1, 00184 Roma RM"
        assertEquals(whole, MapsUtils.extractAddress(newerFullPlaceUrl, ""))
        assertEquals("The title says it all", null, MapsUtils.extractAddress(newerFullPlaceUrl, whole))
    }

    @Test
    fun testExtractName() {
        assertEquals("Café Heinemann", MapsUtils.extractName(fullPlaceUrl))
        assertEquals("Colosseo", MapsUtils.extractName(newerFullPlaceUrl))
        assertEquals("Only a name", "Colosseo", MapsUtils.extractName("https://www.google.com/maps/place/Colosseo/@41.89,12.49,17z"))
        assertEquals("A route's destination", "Piazza del Duomo", MapsUtils.extractName("https://www.google.com/maps/dir/Roma/Piazza+del+Duomo,+Milano/@43.5,10.9,7z"))
        assertEquals("39.920439, 116.331538", MapsUtils.extractName("https://www.google.com/maps/search/39.920439,+116.331538?entry=tts"))
        assertEquals("Not expanded", null, MapsUtils.extractName(shortPlaceUrl))
        assertEquals("Not a map", null, MapsUtils.extractName("https://example.com/?q=Colosseo"))
    }

    @Test
    fun testNameWithoutAddress() {
        // Only an address: the number stays with the street
        for (street in listOf("Via Dante, 215", "Via Dante, 12/A", "Via Dante, 12 bis", "Via Dante, 1-3", "Via Dante, snc", "Via Dante")) {
            assertEquals(street, MapsUtils.nameWithoutAddress("$street, 20863 Concorezzo MB"))
        }
        assertEquals("Centro Commerciale Globo", MapsUtils.nameWithoutAddress("Centro Commerciale Globo, Via Italia, 197, 20874 Busnago MB"))
        assertEquals("Tour Eiffel", MapsUtils.nameWithoutAddress("Tour Eiffel, 5 Av. Anatole France, 75007 Paris, Francia"))
        assertEquals("Monza", MapsUtils.nameWithoutAddress("Monza, 20900 MB"))
        assertEquals("", MapsUtils.nameWithoutAddress(""))
    }

    @Test
    fun testAddressWithAnotherTitle() {
        val withName = mapOf(
            "Poste Italiane, Via Giovanni XXIII, Via Brianza, 20877 Busnago MB" to "Via Giovanni XXIII, Via Brianza, 20877 Busnago MB",
            "Café Heinemann, Bismarckstraße 91, 41061 Mönchengladbach" to "Bismarckstraße 91, 41061 Mönchengladbach",
            "Tour Eiffel, 5 Av. Anatole France, 75007 Paris, Francia" to "5 Av. Anatole France, 75007 Paris, Francia",
            "10 Corso Como, Corso Como, 10, 20154 Milano MI" to "Corso Como, 10, 20154 Milano MI",
            "Bar 2000, Via Dante, 12/A, 20863 Concorezzo MB" to "Via Dante, 12/A, 20863 Concorezzo MB",
            "Via Veneto, Piazza Garibaldi, 4, 12051 Alba CN" to "Piazza Garibaldi, 4, 12051 Alba CN",
            "Parco Nord, 20126 Milano MI" to "20126 Milano MI",
        )
        for ((text, address) in withName) assertEquals(address, MapsUtils.addressBesideTitle(text, "Casa"))
        val onlyAddresses = listOf(
            "Via Dante, 215, 20863 Concorezzo MB",
            "Piazza del Duomo, 20122 Milano MI",
            "Lungarno Corsini, 50123 Firenze FI",
            "Via Giovanni XXIII, Via Brianza, 20877 Busnago MB",
            "Columbiadamm 160, 12049 Berlin, Germany",
            "Bahnhofstrasse 1, 8001 Zürich, Svizzera",
            "1600 Pennsylvania Avenue NW, Washington, DC 20500, USA",
            "Agrate Brianza, 20864 MB",
        )
        for (text in onlyAddresses) assertEquals(text, MapsUtils.addressBesideTitle(text, "Casa"))
        assertEquals("Typed by the user", "Colosseo, Roma", MapsUtils.extractAddress("geo:0,0?q=Colosseo%2C%20Roma", "Gita"))
    }

    @Test
    fun testForeignAddressWithAnotherTitle() {
        val withName = listOf(
            "Sagrada Família, C/ de Mallorca, 401, L'Eixample, 08013 Barcelona, Spagna",
            "The Shard, 32 London Bridge St, London SE1 9SG, Regno Unito",
            "Musée du Louvre, 75001 Paris, Francia",
            "Galerie Vivienne, Rue Vivienne, 75002 Paris, Francia",
            "Rijksmuseum, Museumstraat 1, 1071 XX Amsterdam, Paesi Bassi",
            "Tokyo Tower, 4 Chome-2-8 Shibakoen, Minato City, Tokyo 105-0011, Giappone",
            "MASP, Av. Paulista, 1578 - Bela Vista, São Paulo - SP, 01310-200, Brasile",
            "Parque Ibirapuera, Av. Pedro Álvares Cabral, s/n - Vila Mariana, São Paulo - SP, 04094-050, Brasile",
            "Empire State Building, 20 W 34th St., New York, NY 10001, Stati Uniti",
            "Googleplex, 1600 Amphitheatre Pkwy, Mountain View, CA 94043, Stati Uniti",
            "Plaza Hotel, 768 5th Ave, New York, NY 10019, Stati Uniti",
            "Volkspark Hasenheide, 12049 Berlin, Germania",
            "Parkplatz, 10117 Berlin, Germania",
        )
        for (text in withName) assertEquals(text.substringAfter(", "), MapsUtils.addressBesideTitle(text, "Casa"))
        val onlyAddresses = listOf(
            // French
            "Rue de Rivoli, 75001 Paris, Francia",
            "Av. des Champs-Élysées, 75008 Paris, Francia",
            "Bd Saint-Germain, 75006 Paris, Francia",
            "Pl. de la Concorde, 75008 Paris, Francia",
            // Spanish and Catalan
            "C/ de Mallorca, 401, 08013 Barcelona, Spagna",
            "Calle de Alcalá, 28014 Madrid, Spagna",
            "Gran Vía, Madrid, Spagna",
            "La Rambla, Barcelona, Spagna",
            "Passeig de Gràcia, Barcelona, Spagna",
            // Portuguese
            "Rua Augusta, Lisboa, Portogallo",
            "R. Augusta, São Paulo - SP, Brasile",
            "Av. Paulista, 1578 - Bela Vista, São Paulo - SP, 01310-200, Brasile",
            "Rod. Raposo Tavares, 12995 - Jardim Arpoador, São Paulo - SP, Brasile",
            // German and Dutch
            "Friedrichstraße, 10117 Berlin, Germania",
            "Straße des 17. Juni, 10557 Berlin, Germania",
            "Karl-Marx-Allee, 10178 Berlin, Germania",
            "Potsdamer Platz, 10785 Berlin, Germania",
            "Museumstraat 1, 1071 XX Amsterdam, Paesi Bassi",
            "Leidseplein, Amsterdam, Paesi Bassi",
            // English
            "10 Downing St, London SW1A 2AA, Regno Unito",
            "Abbey Road, London, Regno Unito",
            "Wall St, New York, NY, Stati Uniti",
            "Pennsylvania Avenue NW, Washington, DC, Stati Uniti",
        )
        for (text in onlyAddresses) assertEquals(text, MapsUtils.addressBesideTitle(text, "Casa"))
        // The street's name is what fills in for a link without a place's
        assertEquals("Rue de Rivoli", MapsUtils.nameWithoutAddress("Rue de Rivoli, 75001 Paris, Francia"))
        assertEquals("Av. Paulista, 1578 - Bela Vista", MapsUtils.nameWithoutAddress("Av. Paulista, 1578 - Bela Vista, São Paulo - SP, Brasile"))
    }

    @Test
    fun testExtractAddressOfARoute() {
        assertEquals(
            "Piazza del Duomo, Milano",
            MapsUtils.extractAddress(
                "https://www.google.com/maps/dir/Roma/Piazza+del+Duomo,+Milano/@43.5,10.9,7z/data=!4m2!1d12.49!2d41.89!1d9.19!2d45.46", ""
            )
        )
        assertEquals(
            "Via Roma 1, Milano",
            MapsUtils.extractAddress("https://www.google.com/maps/dir/?api=1&destination=Via+Roma+1,+Milano", "Casa")
        )
        assertEquals(null, MapsUtils.extractAddress("https://www.google.com/maps/dir//45.4642,9.19", ""))
    }

    @Test
    fun testExtractAddressOfAGeoLink() {
        assertEquals("Via Roma 1", MapsUtils.extractAddress("geo:0,0?q=Via%20Roma%201", "Casa"))
        assertEquals("Via Roma 1", MapsUtils.extractAddress("geo:0,0?q=Via+Roma+1(Casa)", "Casa"))
        assertEquals("Its title is the address", null, MapsUtils.extractAddress("geo:0,0?q=Via%20Roma%201", "Via Roma 1"))
        assertEquals(null, MapsUtils.extractAddress("geo:45.4642,9.19?q=45.4642,9.19(Casa)", "Casa"))
        assertEquals(null, MapsUtils.extractAddress("geo:45.4642,9.19", ""))
    }

    @Test
    fun testExtractAddressWhenThereIsNone() {
        assertEquals("Not expanded", null, MapsUtils.extractAddress(shortPlaceUrl, "Café Heinemann"))
        assertEquals("Only a name", null, MapsUtils.extractAddress("https://www.google.com/maps/place/Colosseo/@41.89,12.49,17z", ""))
        assertEquals("Coordinates", null, MapsUtils.extractAddress("https://www.google.com/maps/search/41.89,+12.49", ""))
        assertEquals(
            "Coordinates", null,
            MapsUtils.extractAddress("https://www.google.com/maps/place/41%C2%B053'24.1%22N+12%C2%B029'32.2%22E/@41.89,12.49,17z", "")
        )
        assertEquals("Not a map", null, MapsUtils.extractAddress("https://example.com/?destination=Via+Roma,+Milano", ""))
        assertEquals("Text", null, MapsUtils.extractAddress("Via Roma 1, Milano", ""))
    }

    @Test
    fun testIsShortLink() {
        assertTrue(MapsUtils.isShortLink(shortPlaceUrl))
        assertTrue(MapsUtils.isShortLink("https://goo.gl/maps/abcde"))
        assertFalse(MapsUtils.isShortLink(newerFullPlaceUrl))
        assertFalse(MapsUtils.isShortLink("geo:0,0?q=Via%20Roma%201"))
        assertFalse(MapsUtils.isShortLink("Via Roma 1, Milano"))
    }

    @Test
    fun testHasStopsBeforeDestination() {
        assertTrue(MapsUtils.hasStopsBeforeDestination("https://www.google.com/maps/dir/Roma/Firenze/Milano/@43.5,10.9,7z"))
        assertTrue(MapsUtils.hasStopsBeforeDestination("https://www.google.com/maps/dir//Firenze/Milano"))
        assertTrue(MapsUtils.hasStopsBeforeDestination("https://www.google.com/maps/dir/?api=1&destination=Milano&waypoints=Firenze"))
        assertTrue(MapsUtils.hasStopsBeforeDestination("https://maps.google.com/maps?saddr=Roma&daddr=Firenze+to:Milano"))
        // Only a destination: Waze has nothing to choose
        assertFalse(MapsUtils.hasStopsBeforeDestination("https://www.google.com/maps/dir/Roma/Milano/@43.5,10.9,7z"))
        assertFalse(MapsUtils.hasStopsBeforeDestination("https://www.google.com/maps/dir//Colosseo,+Roma/"))
        assertFalse(MapsUtils.hasStopsBeforeDestination("https://www.google.com/maps/dir/?api=1&origin=Roma&destination=Milano"))
        assertFalse(MapsUtils.hasStopsBeforeDestination("https://www.google.com/maps/place/Colosseo/@41.89,12.49,17z"))
        assertFalse(MapsUtils.hasStopsBeforeDestination("https://maps.app.goo.gl/abc123"))
    }

    @Test
    fun testIsDroppedPinTitle() {
        assertTrue(MapsUtils.isDroppedPinTitle("Dropped pin"))
        assertTrue(MapsUtils.isDroppedPinTitle("Segnaposto"))
        assertTrue(MapsUtils.isDroppedPinTitle("Repère placé"))
        assertFalse(MapsUtils.isDroppedPinTitle("Pinerolo"))
        assertFalse(MapsUtils.isDroppedPinTitle("Pizzeria Alpina"))
    }

    @Test
    fun testGetTextToCopy() {
        assertEquals("https://maps.app.goo.gl/abc123", MapsUtils.getTextToCopy("https://maps.app.goo.gl/abc123"))
        // The Sender's "Send Address", and geo: links from other apps
        assertEquals("Via Roma 1, Milano", MapsUtils.getTextToCopy("geo:0,0?q=Via%20Roma%201%2C%20Milano"))
        assertEquals("Via Roma 1", MapsUtils.getTextToCopy("geo:0,0?q=Via+Roma+1"))
    }

    @Test
    fun testGetShareText() {
        assertEquals(
            "Volkspark Hasenheide\nhttps://maps.app.goo.gl/2ZjYqkBPrcgeVoJS6",
            MapsUtils.getShareText("https://maps.app.goo.gl/2ZjYqkBPrcgeVoJS6", "Volkspark Hasenheide")
        )
        assertEquals("https://maps.app.goo.gl/abc123", MapsUtils.getShareText("https://maps.app.goo.gl/abc123", ""))
        // An address sent with "Send Address" has itself as the title
        assertEquals("Via Roma 1", MapsUtils.getShareText("geo:0,0?q=Via%20Roma%201", "Via Roma 1"))
    }

    @Test
    fun testGetGenericMapsUri() {
        // Test when it should wrap in geo:
        val input = "google.com/maps/place/Rome"
        val expected = "geo:0,0?q=google.com%2Fmaps%2Fplace%2FRome"
        assertEquals(expected, MapsUtils.getGenericMapsUri(input))
    }
}
