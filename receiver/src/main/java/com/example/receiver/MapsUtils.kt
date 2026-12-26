package com.example.receiver

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

/** Why Waze may not go where the link says (see [MapsUtils.getWazeWarning]). */
enum class WazeWarning {
    /** Nothing to search for, e.g. a short link that couldn't be expanded: Waze opens, but doesn't navigate. */
    NO_DESTINATION,

    /** Only a name, no address: Waze may find another place with the same name. */
    NAME_ONLY,
}

object MapsUtils {
    // --- Google Maps Patterns ---
    private val GOOGLE_PRECISE_LAT = Regex("!3d([-+]?\\d+\\.\\d+)")
    private val GOOGLE_PRECISE_LON = Regex("!4d([-+]?\\d+\\.\\d+)")
    // Support for Google Directions/Waypoints (!1d LON, !2d LAT)
    private val GOOGLE_WAYPOINT_LON = Regex("!1d([-+]?\\d+\\.\\d+)")
    private val GOOGLE_WAYPOINT_LAT = Regex("!2d([-+]?\\d+\\.\\d+)")
    
    // --- Generic & Other Provider Patterns ---
    private val QUERY_COORDS = Regex("query=([-+]?\\d+\\.\\d+),([-+]?\\d+\\.\\d+)")
    private val LL_COORDS = Regex("ll=([-+]?\\d+\\.\\d+),([-+]?\\d+\\.\\d+)")
    private val AT_COORDS = Regex("@([-+]?\\d+\\.\\d+),([-+]?\\d+\\.\\d+)")
    private val LOC_COORDS = Regex("loc:([-+]?\\d+\\.\\d+)\\+([-+]?\\d+\\.\\d+)")
    private val GENERIC_COORDS = Regex("([-+]?\\d+\\.\\d+)\\s*,\\s*([-+]?\\d+\\.\\d+)")

    // --- Directions ---
    private const val DIRECTIONS_PATH = "/maps/dir/"
    // maps/dir/?api=1&destination=... and the older maps?saddr=...&daddr=...
    private val DESTINATION_PARAM = Regex("[?&](?:destination|daddr)=([^&#]+)")
    // The intermediate stops of maps/dir/?api=1 links, separated by "|"
    private val WAYPOINTS_PARAM = Regex("[?&]waypoints=([^&#]+)")
    private val COORDS_ONLY = Regex("^([-+]?\\d+(?:\\.\\d+)?)\\s*,\\s*([-+]?\\d+(?:\\.\\d+)?)$")
    // A link typed or pasted for a shortcut
    private val TYPED_LINK = Regex("(https?://|geo:)\\S+")
    
    // --- Metadata & Misc ---
    private val PLACE_NAME_REGEX = Regex("/maps/place/([^/]+)")
    // What a link without coordinates says of its place: maps/place/<name, address>/data=... and
    // maps.google.com?q=<name, address>&ftid=... (what short links expand to), or a search
    private val PLACE_TEXT_PATH = Regex("/maps/(?:place|search)/([^/?#]+)")
    private val PLACE_TEXT_PARAM = Regex("[?&](?:q|query)=([^&#]+)")
    // The label of the place in a geo: link, after its coordinates or address
    private val GEO_LABEL = Regex("\\([^()]*\\)$")
    // After the street, between commas: "197", "12/A", "12 bis", "snc" and "s/n" (a street without numbers). In
    // Brazil with the neighborhood: "1578 - Bela Vista"
    private val HOUSE_NUMBER = Regex(
        "\\d{1,4}(\\s?[a-z]{1,3})?(\\s?[/-]\\s?\\w{1,4})?|snc|s/n|(\\d{1,5}[a-z]?|s/n)\\s-\\s\\p{L}.*",
        RegexOption.IGNORE_CASE
    )
    // With its number, before or after: "Bismarckstraße 91", "5 Av. Anatole France". Not a postcode: "8001 Zürich"
    private val NUMBERED_STREET = Regex("\\d{1,3}[a-z]?\\s\\p{L}.*|.*\\p{L}\\.?\\s\\d{1,3}[a-z]?(/\\w+)?", RegexOption.IGNORE_CASE)
    // Without a number, it's told by the word for "street", in the most common languages. At the start:
    // "Piazza del Duomo", "Rue de Rivoli", "SP2"
    private const val STREET_START =
        // Italian
        "via|viale|v\\.le|piazza|piazzale|piazzetta|p\\.?za|p\\.zza|p\\.le|corso|c\\.so|largo|vicolo|vico|strada|salita|traversa|" +
            "circonvallazione|contrada|c\\.da|località|loc\\.|frazione|fraz\\.|lung\\p{L}+|s[ps]\\s?\\d+|" +
            // French
            "rue|avenue|av\\.?|ave\\.?|boulevard|bd\\.?|blvd\\.?|place|pl\\.|quai|chemin|chem\\.|route|rte|allées?|all\\.|impasse|imp\\.|cours|" +
            // Spanish and Catalan
            "calle|avenida|avda\\.?|plaza|paseo|camino|carretera|ctra\\.?|ronda|travesía|glorieta|gran v[ií]a|" +
            "carrer|avinguda|plaça|passeig|(la )?rambla|" +
            // Portuguese
            "rua|r\\.|praça|travessa|estrada|rodovia|rod\\.|alameda|al\\.|" +
            // German
            "straße|strasse"
    // At the end. German and Dutch: "Friedrichstraße", "Potsdamer Platz", "Leidseplein". Not "Parkplatz" (a car park)
    private const val STREET_SUFFIX = "allee|chaussee|damm|gasse|(?<!camping|park|rast|spiel|sport)platz|weg|gracht|laan|plein|straat"
    // English: "Abbey Road", "Pennsylvania Avenue NW"
    private const val STREET_END =
        "street|st\\.?|road|rd\\.?|avenue|ave\\.?|boulevard|blvd\\.?|lane|ln\\.?|drive|dr\\.?|square|sq\\.?|parkway|pkwy|highway|hwy"
    private val STREET = Regex(
        "($STREET_START)(\\s.*)?|c/.*|.*(straße|strasse|str\\.)|(\\S+\\s)?\\S*($STREET_SUFFIX)|.*\\s($STREET_END)(\\s[nsew]{1,2})?",
        RegexOption.IGNORE_CASE
    )
    // After a town, with its province: "20864 MB"
    private val ONLY_POSTCODE = Regex("\\d{4,5}(\\s[A-Z]{2})?")
    private val DMS_REGEX = Regex("(\\d+)°(\\d+)'([\\d.]+)\"([NS])\\s+(\\d+)°(\\d+)'([\\d.]+)\"([EW])")
    // Whole words only, so that e.g. "Pinerolo" or "Pizzeria Alpina" are not taken for a dropped pin
    private val DROPPED_PIN_TITLE = Regex("\\b(pin|segnaposto|marcador|repère|gesetzte nadel)\\b", RegexOption.IGNORE_CASE)

    private val client = OkHttpClient.Builder()
        .followRedirects(false) // We want to manually inspect the 'Location' header
        .callTimeout(5, TimeUnit.SECONDS) // Don't hold up opening the navigator on a slow network
        .build()

    /** A Google Maps link (maps.app.goo.gl, goo.gl/maps) that says nothing of its place until it's expanded. */
    fun isShortLink(url: String): Boolean {
        val host = url.toHttpUrlOrNull()?.host
        return host == "maps.app.goo.gl" || host == "goo.gl"
    }

    /**
     * Resolves Google Maps short links to their full versions: [shortUrl] itself when it isn't a short link
     * or leads nowhere, null when there was no answer (e.g. offline), so that it may work another time.
     * This is a blocking network call and should be called from a background thread.
     */
    private fun resolveShortLink(shortUrl: String): String? {
        if (!isShortLink(shortUrl)) return shortUrl

        return try {
            val request = Request.Builder().url(shortUrl).build()
            client.newCall(request).execute().use { response ->
                val location = response.header("Location")
                when {
                    response.isRedirect && location != null && location.startsWith("http") -> location
                    // Too many requests, or a problem of the server
                    response.code == 429 || response.code >= 500 -> null
                    else -> shortUrl
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * The full link a Google Maps short link redirects to, or [url] itself when it isn't a short link
     * or can't be expanded (e.g. offline).
     */
    suspend fun expandShortLink(url: String): String = expandShortLinkOrNull(url) ?: url

    /** Like [expandShortLink], but null when a short link can't be expanded now and may be another time. */
    suspend fun expandShortLinkOrNull(url: String): String? = withContext(Dispatchers.IO) { resolveShortLink(url) }

    /**
     * Like [getWazeUri], for a link and its [fullUrl] (see [expandShortLink]): the full link gives Waze
     * the destination when it contains coordinates, a route or the place's address, otherwise the original
     * link is used.
     */
    fun getWazeUri(url: String, fullUrl: String, title: String, firstStop: Boolean = false, navigate: Boolean = true): String =
        getWazeUri(linkForWaze(url, fullUrl), title, firstStop, navigate)

    private fun linkForWaze(url: String, fullUrl: String): String {
        val isUsable = fullUrl != url &&
            (extractRouteStop(fullUrl) != null || extractCoordinates(fullUrl) != null || extractPlaceText(fullUrl) != null)
        return if (isUsable) fullUrl else url
    }

    /** What to tell the user when Waze opens what [getWazeUri] gives for the same link; null if nothing. */
    fun getWazeWarning(url: String, fullUrl: String, title: String, firstStop: Boolean = false): WazeWarning? {
        val link = linkForWaze(url, fullUrl)
        // The text of a geo: link was typed by the user, who knows what's in it
        if (link.startsWith("geo:", ignoreCase = true)) return null
        val stop = extractRouteStop(link, firstStop)
        if (stop == null && (extractCoordinates(link) ?: extractCoordinatesFromTitle(title)) != null) return null
        val text = stop ?: extractPlaceText(link) ?: return WazeWarning.NO_DESTINATION
        // Google Maps writes "name, address", with commas in the address too
        return if (',' in text) null else WazeWarning.NAME_ONLY
    }

    /**
     * The destination of a Google Maps directions link or, with [firstStop], its first stop after the
     * start (the destination when there's none in between): its coordinates ("lat,lon") when they can
     * be identified with certainty, otherwise its name/address. Null if [url] isn't a directions link.
     */
    fun extractRouteStop(url: String, firstStop: Boolean = false): String? {
        DESTINATION_PARAM.find(url)?.let { match ->
            // maps/dir/?api=1 links list the stops in between in waypoints=A|B,
            // the old ones in daddr=A+to:B+to:Destination
            val destinations = decode(match.groupValues[1]).split("to:").map { it.trim() }
            val waypoint = WAYPOINTS_PARAM.find(url)?.let { decode(it.groupValues[1]).substringBefore('|').trim() }
            val stop = if (firstStop) waypoint?.ifEmpty { null } ?: destinations.first() else destinations.last()
            return coordinatesOnly(stop) ?: stop.ifEmpty { null }
        }

        val dirIndex = url.indexOf(DIRECTIONS_PATH)
        if (dirIndex == -1) return null

        // maps/dir/<start>/<stop>/.../<destination>/@<map center>/data=<route details>
        // (split before decoding: an address may contain an encoded "/")
        val stops = url.substring(dirIndex + DIRECTIONS_PATH.length)
            .substringBefore('?')
            .split('/')
            .takeWhile { !it.startsWith("@") && !it.startsWith("data=") }
            .map { decode(it).trim() }
        // An empty start is the user's location
        val namedStops = stops.filter { it.isNotEmpty() }
        if (namedStops.isEmpty()) return null
        val firstStopIndex = if (stops.first().isNotEmpty()) 1 else 0
        val index = if (firstStop) minOf(firstStopIndex, namedStops.lastIndex) else namedStops.lastIndex
        val stop = namedStops[index]
        coordinatesOnly(stop)?.let { return it }

        // The route details list one coordinate pair per named stop, in route order. Only when
        // every named stop has its pair is the pair at the stop's position surely its own.
        val routeDetails = decode(url.substringAfter("/data=", ""))
        val lons = GOOGLE_WAYPOINT_LON.findAll(routeDetails).toList()
        val lats = GOOGLE_WAYPOINT_LAT.findAll(routeDetails).toList()
        if (lons.isNotEmpty() && lons.size == lats.size && lons.size == namedStops.size) {
            return "${lats[index].groupValues[1]},${lons[index].groupValues[1]}"
        }
        return stop
    }

    /** Whether [url] is a route with at least one stop between its start and its destination. */
    fun hasStopsBeforeDestination(url: String): Boolean {
        val firstStop = extractRouteStop(url, firstStop = true) ?: return false
        return firstStop != extractRouteStop(url)
    }

    /** "lat,lon" if [text] consists of coordinates only (spaces removed), otherwise null. */
    private fun coordinatesOnly(text: String): String? =
        COORDS_ONLY.find(text)?.let { "${it.groupValues[1]},${it.groupValues[2]}" }

    /** Without the %20 and the like that links are written with. */
    fun decode(text: String): String = try {
        URLDecoder.decode(text, StandardCharsets.UTF_8.toString())
    } catch (_: Exception) {
        text
    }

    /**
     * Identifies if a given string contains a valid Google Maps link.
     */
    fun isGoogleMapsLink(text: String): Boolean {
        return (text.contains("google.") && (text.contains("/maps/") || text.contains("/maps?"))) ||
                text.contains("goo.gl")
    }

    /** A place or a route that opens in the navigators (the chooser), not in the browser. */
    fun isLocationLink(url: String): Boolean = url.startsWith("geo:") || isGoogleMapsLink(url)

    /**
     * A place typed for a shortcut: a geo: or Google Maps link, also inside some text (as Google Maps
     * shares it: the place's name, then the link), coordinates ("45.46, 9.19") or an address. Its name
     * is [name], or else the one found with the link, or else the text. Null for an empty text.
     */
    fun destinationFromText(text: String, name: String = ""): Destination? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        val link = TYPED_LINK.find(trimmed)?.value?.takeIf { isLocationLink(it) }
        val url = when {
            link != null -> link
            COORDS_ONLY.matches(trimmed) -> {
                val coords = trimmed.filterNot { it.isWhitespace() }
                "geo:$coords?q=$coords"
            }
            // %20 for spaces, as the Sender's "Send Address" (Uri.encode) does
            else -> "geo:0,0?q=" + URLEncoder.encode(trimmed, StandardCharsets.UTF_8.toString()).replace("+", "%20")
        }
        val foundName = when {
            link == null -> trimmed
            else -> trimmed.substringBefore(link).trim().ifEmpty { null } ?: extractPlaceName(link) ?: link
        }
        return Destination(name.trim().ifEmpty { foundName }, url)
    }

    /**
     * Identifies if a given string contains a valid map link.
     */
    fun isMapLink(text: String): Boolean {
        return isGoogleMapsLink(text) ||
               text.contains("osm.org") || text.contains("waze.com") ||
               text.contains("bing.com/maps") || text.contains("apple.com/maps")
    }

    /**
     * Extracts coordinates from a URL, using multiple strategies inspired by GeoShare.
     */
    fun extractCoordinates(url: String): String? {
        val decodedUrl = try {
            URLDecoder.decode(url, StandardCharsets.UTF_8.toString())
        } catch (_: Exception) {
            url
        }

        // 1. Google Precise Destination (!3d / !4d)
        val gLat = GOOGLE_PRECISE_LAT.find(decodedUrl)
        val gLon = GOOGLE_PRECISE_LON.find(decodedUrl)
        if (gLat != null && gLon != null) return "${gLat.groupValues[1]},${gLon.groupValues[1]}"

        // 2. Google Waypoints (!1d LON / !2d LAT - note the swap in Google's internal format).
        // Waypoints are listed in route order: the last one is the destination, the first the start.
        val wLon = GOOGLE_WAYPOINT_LON.findAll(decodedUrl).lastOrNull()
        val wLat = GOOGLE_WAYPOINT_LAT.findAll(decodedUrl).lastOrNull()
        if (wLat != null && wLon != null) return "${wLat.groupValues[1]},${wLon.groupValues[1]}"

        // 3. Common patterns: query=, ll=, @lat,lon, loc:
        LL_COORDS.find(decodedUrl)?.let { return "${it.groupValues[1]},${it.groupValues[2]}" }
        QUERY_COORDS.find(decodedUrl)?.let { return "${it.groupValues[1]},${it.groupValues[2]}" }
        AT_COORDS.find(decodedUrl)?.let { return "${it.groupValues[1]},${it.groupValues[2]}" }
        LOC_COORDS.find(decodedUrl)?.let { return "${it.groupValues[1]},${it.groupValues[2]}" }

        // 4. Generic fallback
        GENERIC_COORDS.find(decodedUrl)?.let { return "${it.groupValues[1]},${it.groupValues[2]}" }

        return null
    }

    /**
     * Extracts a place name from a Google Maps URL.
     */
    fun extractPlaceName(url: String): String? {
        val decodedUrl = try {
            URLDecoder.decode(url, StandardCharsets.UTF_8.toString())
        } catch (_: Exception) {
            url
        }
        return PLACE_NAME_REGEX.find(decodedUrl)?.groupValues?.get(1)?.replace('+', ' ')
    }

    /**
     * The name and address of the place in a Google Maps link, as one text to search for. Null for the
     * other links, and for a short link, which has to be expanded first (see [expandShortLink]).
     */
    fun extractPlaceText(url: String): String? {
        if (!isFullGoogleMapsLink(url)) return null
        // Found before decoding: an address may contain an encoded "/" or "&"
        val match = PLACE_TEXT_PATH.find(url) ?: PLACE_TEXT_PARAM.find(url) ?: return null
        return decode(match.groupValues[1]).trim().ifEmpty { null }
    }

    // maps.google.com?q=... has no "/maps" in it
    private fun isFullGoogleMapsLink(url: String): Boolean = isGoogleMapsLink(url) || url.contains("//maps.google.")

    /**
     * The address of the place in a link, to show next to its [title] (see [addressBesideTitle]). Null when
     * the link has none (see [extractNameAndAddress]) or the title is the address.
     */
    fun extractAddress(url: String, title: String): String? = extractNameAndAddress(url)?.let {
        // In a geo: link there's only the address, as it was typed
        if (url.startsWith("geo:", ignoreCase = true)) withoutTitle(it, title) else addressBesideTitle(it, title)
    }

    /**
     * The address of the place in a link, after the place's name if it has one. For a route, those of its
     * destination. Null when the link has only coordinates or a name, and for a short link, which has to be
     * expanded first (see [expandShortLink]).
     */
    fun extractNameAndAddress(url: String): String? {
        val text = placeText(url)
        if (text == null || COORDS_ONLY.matches(text) || DMS_REGEX.containsMatchIn(text)) return null
        // Google Maps writes "name, address": without a comma it's only a name. In a geo: link it was typed
        return if (url.startsWith("geo:", ignoreCase = true) || ',' in text) text else null
    }

    /**
     * What to call the place in a link: its name, without the address that Google Maps writes after it (see
     * [nameWithoutAddress]), or its coordinates when the link has nothing else. For a route, that of its
     * destination. Null when the link says nothing, and for a short link, which has to be expanded first
     * (see [expandShortLink]).
     */
    fun extractName(url: String): String? = placeText(url)?.let { if (COORDS_ONLY.matches(it)) it else nameWithoutAddress(it) }

    /** What a link says of its place, or of its destination: a name, an address, both, or coordinates. */
    private fun placeText(url: String): String? = when {
        url.startsWith("geo:", ignoreCase = true) ->
            PLACE_TEXT_PARAM.find(url)?.let { decode(it.groupValues[1]).trim().replace(GEO_LABEL, "").trim() }
        !isFullGoogleMapsLink(url) -> null
        // Without the route's details, which give the coordinates of the destination instead of its address
        else -> extractRouteStop(url.substringBefore("/data=")) ?: extractPlaceText(url)
    }?.ifEmpty { null }

    /**
     * The name in a [nameAndAddress] as Google Maps writes them: "name, address". When it's only an address,
     * its street, with the number: "Via Dante, 215".
     */
    fun nameWithoutAddress(nameAndAddress: String): String {
        val parts = nameAndAddress.split(',')
        val hasNumber = parts.size > 1 && HOUSE_NUMBER.matches(parts[1].trim())
        return parts.take(if (hasNumber) 2 else 1).joinToString(",").trim()
    }

    /**
     * The address in a [nameAndAddress] as Google Maps writes them, to show next to a [title]: without the
     * place's name, also when the title is another one, and without what the title says already. Null when
     * nothing else is left. Without a title it stays whole: the name isn't anywhere else.
     */
    fun addressBesideTitle(nameAndAddress: String, title: String): String? {
        val rest = withoutTitle(nameAndAddress, title)
        return if (rest != nameAndAddress || title.isBlank()) rest else withoutTitle(withoutName(nameAndAddress), title)
    }

    /** [text] without the [title] it starts with, null when nothing else is left. */
    private fun withoutTitle(text: String, title: String): String? {
        val name = title.trim()
        if (name.isEmpty() || !text.startsWith(name, ignoreCase = true)) return text
        val rest = text.substring(name.length).trim()
        return when {
            rest.isEmpty() -> null // The title is the address
            rest.startsWith(",") -> rest.drop(1).trim().ifEmpty { null }
            else -> text // The title is only the beginning of a longer name
        }
    }

    /**
     * The address in a [nameAndAddress] as Google Maps writes them: "name, address", or only the address.
     * Nothing in the text says which, so it's told from what a street looks like.
     */
    private fun withoutName(nameAndAddress: String): String {
        val parts = nameAndAddress.split(',').map { it.trim() }
        if (parts.size < 2) return nameAndAddress
        val (first, second) = parts
        fun startsWithNumber(part: String) = part.firstOrNull()?.isDigit() == true
        // "Via Dante, 215" (in two parts), "Bismarckstraße 91", "1600 Pennsylvania Avenue"
        val isStreetSecond = (parts.size > 2 && HOUSE_NUMBER.matches(parts[2])) || NUMBERED_STREET.matches(second) ||
            (startsWithNumber(second) && STREET.matches(second))
        val startsWithName = when {
            // "Via Dante, 215, 20863 Concorezzo MB"
            HOUSE_NUMBER.matches(second) -> false
            // "Bar Dante, Via Dante, 215", "Café Heinemann, Bismarckstraße 91"
            isStreetSecond -> true
            // "Columbiadamm 160, 12049 Berlin", "Piazza del Duomo, 20122 Milano MI", "Agrate Brianza, 20864 MB"
            else -> !startsWithNumber(first) && !NUMBERED_STREET.matches(first) && !STREET.matches(first) && !ONLY_POSTCODE.matches(second)
        }
        return if (startsWithName) nameAndAddress.substringAfter(',').trim() else nameAndAddress
    }

    /**
     * Whether a shared title is Google Maps' generic name for a dropped pin rather than a real place name.
     */
    fun isDroppedPinTitle(title: String): Boolean = DROPPED_PIN_TITLE.containsMatchIn(title)

    /**
     * Extracts DMS coordinates from a message title (e.g., from Google Maps share).
     */
    fun extractCoordinatesFromTitle(title: String): String? {
        val match = DMS_REGEX.find(title)
        if (match != null) {
            try {
                val lat = parseDmsToDecimal(match.groupValues[1], match.groupValues[2], match.groupValues[3], match.groupValues[4])
                val lon = parseDmsToDecimal(match.groupValues[5], match.groupValues[6], match.groupValues[7], match.groupValues[8])
                return "$lat,$lon"
            } catch (_: Exception) {}
        }
        return null
    }

    private fun parseDmsToDecimal(degrees: String, minutes: String, seconds: String, direction: String): Double {
        var decimal = degrees.toDouble() + (minutes.toDouble() / 60.0) + (seconds.toDouble() / 3600.0)
        if (direction == "S" || direction == "W") decimal *= -1.0
        return decimal
    }

    /**
     * Formats a Waze-specific URI: the place's coordinates, or else what to search for. For a route, Waze
     * can't take several stops: it navigates to the destination or, with [firstStop], to the first stop.
     * With [navigate] Waze starts navigating right away; otherwise it shows the place or the way to it, and
     * the user starts from there.
     */
    fun getWazeUri(url: String, title: String, firstStop: Boolean = false, navigate: Boolean = true): String {
        val navigateParam = if (navigate) "&navigate=yes" else ""
        // Routes: one stop only. The map center (@...) lies somewhere along the route and the shared
        // title may name another stop, so neither of them is used here.
        extractRouteStop(url, firstStop)?.let { stop ->
            return if (COORDS_ONLY.matches(stop)) {
                wazeUriForCoordinates(stop, navigate)
            } else {
                "waze://?q=${URLEncoder.encode(stop, StandardCharsets.UTF_8.toString())}$navigateParam"
            }
        }

        val coords = extractCoordinates(url) ?: extractCoordinatesFromTitle(title)
        return if (coords != null) {
            wazeUriForCoordinates(coords, navigate)
        } else {
            // The address in the link, not the whole link: Waze opens neither Google Maps links nor
            // geo: ones (e.g. the Sender's "Send Address") when it searches
            val query = if (url.startsWith("geo:", ignoreCase = true)) getTextToCopy(url) else extractPlaceText(url) ?: url
            "waze://?q=${URLEncoder.encode(query, StandardCharsets.UTF_8.toString())}$navigateParam"
        }
    }

    /**
     * Without the place's name: Waze never shows it. With the name in q=, it doesn't start navigating right
     * away, and without navigate=yes it searches for the name instead of going to the coordinates.
     * overview=yes asks for the preview of the route: with only the coordinates, Waze just moves the map there.
     */
    private fun wazeUriForCoordinates(coordinates: String, navigate: Boolean): String =
        "waze://?ll=$coordinates&navigate=yes" + if (navigate) "" else "&overview=yes"

    /** The text that Copy copies: the link, or just the address (or coordinates) of a geo: link. */
    fun getTextToCopy(url: String): String {
        val qIndex = url.indexOf("q=")
        return if (url.startsWith("geo:", ignoreCase = true) && qIndex != -1) decode(url.substring(qIndex + 2)) else url
    }

    /**
     * The text shared with an app that only takes shares (e.g. ScreenMate Dash), like Google Maps shares
     * a place: its name ([title]) on the first line, then the link, or the address of a geo: link.
     */
    fun getShareText(url: String, title: String): String {
        val text = getTextToCopy(url)
        return if (title.isBlank() || title == text) text else "$title\n$text"
    }

    /**
     * Formats a generic Maps URI for use with any map provider.
     */
    fun getGenericMapsUri(url: String): String {
        val isMap = isMapLink(url)
        return if (isMap && !url.startsWith("http") && !url.startsWith("geo:")) {
            val encodedUrl = URLEncoder.encode(url, StandardCharsets.UTF_8.toString())
            "geo:0,0?q=$encodedUrl"
        } else {
            url
        }
    }
}
