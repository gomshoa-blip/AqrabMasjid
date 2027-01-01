package com.aqrabmasjid.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class Mosque(
    val name: String, val lat: Double, val lng: Double, val distKm: Double,
    /** Women's prayer area / parking: true, false, or null (not known). From our reviewed list. */
    val women: Boolean? = null, val parking: Boolean? = null,
    /** null = mosque, "jami", "women" (women's prayer room), "room" (prayer room in a mall / hospital / station). */
    val kind: String? = null, val stroller: Boolean? = null,
    /** Area of a big mosque (minLat, minLng, maxLat, maxLng), so distance is to its edge, not its pin. */
    val bb: DoubleArray? = null
) {
    /** You are standing in it (distance to its area is about 0). */
    val inside get() = distKm < MosqueRepo.INSIDE_KM
    /** Very close (in or next to it): maps would only take you around it. */
    val near get() = distKm < MosqueRepo.NEAR_KM
    /** Close enough to walk. */
    val walkable get() = distKm <= MosqueRepo.WALK_KM
    val walkMin get() = maxOf(1, Math.round(distKm * 1000 / 80).toInt())

    /** Short line like "🕌 جامع · 🅿️ مواقف", or "" if nothing is known. */
    fun extras(): String = listOfNotNull(
        when (kind) {
            "jami" -> L.t("🕌 جامع", "🕌 Jami")
            "women" -> L.t("👩 مصلى نساء فقط", "👩 Women's prayer room")
            "room" -> L.t("🛍️ مصلى", "🛍️ Prayer room")
            else -> null
        },
        if (women == true && kind != "women") L.t("👩 مصلى نساء", "👩 Women's area") else null,
        if (parking == true) L.t("🅿️ مواقف", "🅿️ Parking") else null,
        if (stroller == true) L.t("♿ مدخل للعربات", "♿ Stroller entrance") else null
    ).joinToString(" · ")
}

/**
 * Finds mosques from OpenStreetMap by place type (not only by name),
 * so a place shows even if it is named مصلى or دار عبادة.
 * Also adds your own list (Config.CUSTOM_MOSQUES_URL).
 */
object MosqueRepo {
    const val INSIDE_KM = 0.03
    /** Closer than this: no directions, just «أنت قريب من المسجد». */
    const val NEAR_KM = 0.15
    const val WALK_KM = 0.4
    /** Distance to the mosque area (0 inside it). */
    fun edgeKm(lat: Double, lng: Double, m: Mosque): Double {
        val b = m.bb ?: return distanceKm(lat, lng, m.lat, m.lng)
        return distanceKm(lat, lng, lat.coerceIn(b[0], b[2]), lng.coerceIn(b[1], b[3]))
    }
    /** Inside / walkable mosques first by distance; the rest by driving time. */
    fun <R> rank(minutes: (R) -> Int?): Comparator<Pair<Mosque, R>> = Comparator { x, y ->
        val wx = x.first.walkable; val wy = y.first.walkable
        when {
            wx != wy -> if (wx) -1 else 1
            wx -> x.first.distKm.compareTo(y.first.distKm)
            else -> compareValuesBy(x, y, { minutes(it.second) ?: Int.MAX_VALUE }, { it.first.distKm })
        }
    }
    // Kind of place from its name and map tags (same rules as the site map)
    private val RX_WOMEN = Regex("نساء|نسائي|للسيدات|سيدات|women|ladies|female|wanita|kadın", RegexOption.IGNORE_CASE)
    private val RX_ROOM = Regex("مصلى|مصلي|مصلّى|prayer\\s*room|musall?a|surau|mescit|namazgah", RegexOption.IGNORE_CASE)
    private val RX_JAMI = Regex("جامع|jami|jame|cami\\b|grand mosque|friday", RegexOption.IGNORE_CASE)

    // Backup search has no religion tag: keep only names that look Muslim
    private val RX_MUSLIM = Regex("مسجد|جامع|مصل|masjid|masjed|mosque|musall?a|jami|jame|cami|mescit|surau|islam|moschee|mosquée|mezquita", RegexOption.IGNORE_CASE)
    private val RX_OTHER = Regex("church|chapel|cathedral|kingdom hall|jehovah|temple|synagogue|gurdwara|mandir|buddh|hindu|parish|kirche|église|iglesia|كنيسة|معبد|كاتدرائية", RegexOption.IGNORE_CASE)
    fun isMuslimName(name: String) = RX_MUSLIM.containsMatchIn(name) && !RX_OTHER.containsMatchIn(name)

    fun kindOf(name: String, tags: JSONObject?): String? {
        fun t(k: String) = tags?.optString(k).orEmpty()
        if (RX_WOMEN.containsMatchIn(name) || t("female") == "yes" || t("women") == "yes" || t("gender") == "female") return "women"
        val pow = t("place_of_worship") + " " + t("place_of_worship:type")
        if (Regex("prayer_room|musalla|prayer room", RegexOption.IGNORE_CASE).containsMatchIn(pow) ||
            (RX_ROOM.containsMatchIn(name) && !name.contains("مسجد") && !name.contains("جامع"))) return "room"
        if (t("indoor") == "room" || t("level").isNotEmpty() || t("shop").isNotEmpty() || t("healthcare").isNotEmpty() ||
            t("building") in setOf("hospital", "clinic", "retail", "commercial", "mall")) return "room"
        if (RX_JAMI.containsMatchIn(name) || t("mosque") == "jami" || t("mosque:type") == "jami" || t("friday_prayer") == "yes") return "jami"
        return null
    }

    /** Kind from our reviewed list ("type" field in mosques.json). */
    private fun kindOfType(type: String, name: String): String? = when {
        type.contains("نساء") || type.contains("women", true) -> "women"
        type.contains("مصلى") || type.contains("room", true) -> "room"
        type.contains("جامع") || type.contains("jami", true) -> "jami"
        type.isBlank() -> kindOf(name, null)
        else -> null
    }

    // Several threads, so a slow request never blocks the next search
    private val exec = Executors.newCachedThreadPool()
    private val main = Handler(Looper.getMainLooper())

    @Volatile private var cache: Triple<Double, Double, List<Mosque>>? = null

    // Mosques found before, kept on the phone (up to 400), for when the free servers do not answer
    private const val SAVED_FILE = "mosques_seen.json"
    private val savedLock = Any()

    private fun saved(c: Context, add: List<Mosque>) = synchronized(savedLock) {
        try {
            val f = java.io.File(c.filesDir, SAVED_FILE)
            val all = LinkedHashMap<String, JSONObject>()
            if (f.exists()) JSONArray(f.readText()).let { a ->
                for (i in 0 until a.length()) a.getJSONObject(i).let { all["%.4f,%.4f".format(java.util.Locale.US, it.getDouble("lat"), it.getDouble("lng"))] = it }
            }
            add.forEach { m ->
                val k = "%.4f,%.4f".format(java.util.Locale.US, m.lat, m.lng)
                all.remove(k)
                all[k] = JSONObject().put("name", m.name).put("lat", m.lat).put("lng", m.lng).put("kind", m.kind ?: JSONObject.NULL)
            }
            val out = JSONArray()
            all.values.toList().takeLast(400).forEach { out.put(it) }
            f.writeText(out.toString())
        } catch (_: Exception) {
        }
    }

    private fun savedNear(c: Context, lat: Double, lng: Double): List<Mosque> = synchronized(savedLock) {
        val f = java.io.File(c.filesDir, SAVED_FILE)
        if (!f.exists()) return emptyList()
        val a = JSONArray(f.readText())
        (0 until a.length()).map { a.getJSONObject(it) }.map { o ->
            val la = o.getDouble("lat"); val lo = o.getDouble("lng")
            Mosque(o.optString("name", "مسجد"), la, lo, distanceKm(lat, lng, la, lo),
                kind = if (o.isNull("kind")) null else o.optString("kind"))
        }.filter { it.distKm <= 5 }.sortedBy { it.distKm }.take(10)
    }

    /** Callback runs on the main thread. Null list = network error. */
    fun nearby(c: Context, lat: Double, lng: Double, cb: (List<Mosque>?) -> Unit) {
        val cached = cache
        if (cached != null && distanceKm(lat, lng, cached.first, cached.second) < 0.3) {
            cb(cached.third.map { it.copy(distKm = edgeKm(lat, lng, it)) }.sortedBy { it.distKm })
            return
        }
        val app = c.applicationContext
        exec.execute {
            // Whole search must finish in about 20 seconds
            val deadline = System.currentTimeMillis() + SEARCH_BUDGET_MS
            var osm: List<Mosque>? = null
            try {
                osm = queryOsm(lat, lng, 3000, deadline)
                if (osm.size < 3 && System.currentTimeMillis() < deadline - 4000) {
                    osm = queryOsm(lat, lng, 10000, deadline)
                }
            } catch (_: Exception) {
            }
            // Backup: if the map servers failed or found nothing, use other search services
            if (osm.isNullOrEmpty() && System.currentTimeMillis() < deadline) {
                try {
                    val fb = queryFallback(lat, lng, deadline)
                    if (fb.isNotEmpty()) osm = fb
                } catch (_: Exception) {
                }
            }
            val custom = try { queryCustom(lat, lng) } catch (_: Exception) { emptyList() }

            var result: List<Mosque>? =
                if (osm == null && custom.isEmpty()) null
                else dedupe((osm ?: emptyList()) + custom).sortedBy { it.distKm }.take(10)

            if (!result.isNullOrEmpty()) {
                cache = Triple(lat, lng, result)
                Prefs.saveNearest(app, result[0])
                saved(app, result)
            } else {
                // Free map servers down or slow: show mosques found here before (mosques do not move)
                val old = try { savedNear(app, lat, lng) } catch (_: Exception) { emptyList() }
                if (old.isNotEmpty()) result = old
            }
            main.post { cb(result) }
        }
    }

    private const val SEARCH_BUDGET_MS = 28_000L

    /**
     * Same method as the website (it works for thousands of users):
     * ask all map servers at the same time and take the first good answer.
     * Search by place type only, so مصلى and دار عبادة still show.
     */
    private fun queryOsm(lat: Double, lng: Double, radius: Int, deadline: Long): List<Mosque> {
        val a = "(around:$radius,$lat,$lng)"
        val q = "[out:json][timeout:12];(" +
            "node[\"amenity\"=\"place_of_worship\"][\"religion\"=\"muslim\"]$a;" +
            "way[\"amenity\"=\"place_of_worship\"][\"religion\"=\"muslim\"]$a;" +
            "way[\"building\"=\"mosque\"]$a;" +
            "relation[\"amenity\"=\"place_of_worship\"][\"religion\"=\"muslim\"]$a;" +
            ");out bb 80;"
        val query = "?data=" + URLEncoder.encode(q, "UTF-8")
        val left = (deadline - System.currentTimeMillis()).coerceAtLeast(3000L)
        val timeout = minOf(left, 12_000L).toInt()

        val pool = Executors.newFixedThreadPool(Config.OVERPASS_URLS.size)
        val done = java.util.concurrent.ExecutorCompletionService<List<Mosque>>(pool)
        try {
            for (url in Config.OVERPASS_URLS) {
                done.submit { parseOsm(JSONObject(get(url + query, timeout)), lat, lng) }
            }
            var lastError: Exception? = null
            var gotEmpty = false
            repeat(Config.OVERPASS_URLS.size) {
                val f = done.poll(timeout + 1000L, java.util.concurrent.TimeUnit.MILLISECONDS)
                    ?: return if (gotEmpty) emptyList() else throw (lastError ?: Exception("timeout"))
                try {
                    val list = f.get()
                    // A server sometimes answers with nothing: wait for the others first
                    if (list.isNotEmpty()) return list
                    gotEmpty = true
                } catch (e: Exception) {
                    lastError = e
                }
            }
            if (gotEmpty) return emptyList()
            throw lastError ?: Exception("no server")
        } finally {
            pool.shutdownNow()
        }
    }

    /**
     * Backup search when Overpass is down or slow: Photon and Nominatim
     * (both OpenStreetMap). Asked at the same time; results merged.
     */
    private fun queryFallback(lat: Double, lng: Double, deadline: Long): List<Mosque> {
        val left = (deadline - System.currentTimeMillis()).coerceAtLeast(3000L)
        val timeout = minOf(left, 8_000L).toInt()
        val d = 0.08 // about 8 km box
        val urls = listOf(
            "https://photon.komoot.io/api/?q=" + URLEncoder.encode("مسجد", "UTF-8") +
                "&lat=$lat&lon=$lng&limit=30&osm_tag=amenity:place_of_worship",
            "https://photon.komoot.io/api/?q=" + URLEncoder.encode("جامع", "UTF-8") +
                "&lat=$lat&lon=$lng&limit=30&osm_tag=amenity:place_of_worship",
            "https://nominatim.openstreetmap.org/search?format=jsonv2&limit=40&bounded=1&q=" +
                URLEncoder.encode("مسجد", "UTF-8") +
                "&viewbox=${lng - d},${lat + d},${lng + d},${lat - d}"
        )
        val pool = Executors.newFixedThreadPool(urls.size)
        try {
            val futures = urls.map { u ->
                pool.submit<List<Mosque>> {
                    val text = get(u, timeout)
                    if (u.contains("photon")) parsePhoton(JSONObject(text), lat, lng)
                    else parseNominatim(JSONArray(text), lat, lng)
                }
            }
            val all = ArrayList<Mosque>()
            for (f in futures) {
                try {
                    all += f.get(timeout + 1000L, java.util.concurrent.TimeUnit.MILLISECONDS)
                } catch (_: Exception) {
                }
            }
            return all.filter { it.distKm <= 10.0 }
        } finally {
            pool.shutdownNow()
        }
    }

    private fun parsePhoton(root: JSONObject, lat: Double, lng: Double): List<Mosque> {
        val out = ArrayList<Mosque>()
        val fs = root.optJSONArray("features") ?: return out
        for (i in 0 until fs.length()) {
            val f = fs.getJSONObject(i)
            val c = f.optJSONObject("geometry")?.optJSONArray("coordinates") ?: continue
            val lo = c.optDouble(0)
            val la = c.optDouble(1)
            if (la.isNaN() || lo.isNaN()) continue
            val name = f.optJSONObject("properties")?.optString("name")?.takeIf { it.isNotBlank() } ?: continue
            if (!isMuslimName(name)) continue
            out += Mosque(name, la, lo, distanceKm(lat, lng, la, lo))
        }
        return out
    }

    private fun parseNominatim(arr: JSONArray, lat: Double, lng: Double): List<Mosque> {
        val out = ArrayList<Mosque>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val la = o.optString("lat").toDoubleOrNull() ?: continue
            val lo = o.optString("lon").toDoubleOrNull() ?: continue
            val name = o.optString("name").takeIf { it.isNotBlank() }
                ?: o.optString("display_name").substringBefore(",").takeIf { it.isNotBlank() }
                ?: continue
            if (!isMuslimName(name)) continue
            out += Mosque(name, la, lo, distanceKm(lat, lng, la, lo))
        }
        return out
    }

    private fun parseOsm(root: JSONObject, lat: Double, lng: Double): List<Mosque> {
        val out = ArrayList<Mosque>()
        val els = root.optJSONArray("elements") ?: return out
        for (i in 0 until els.length()) {
            val e = els.getJSONObject(i)
            val b = e.optJSONObject("bounds")
            val bb = b?.let { doubleArrayOf(it.optDouble("minlat"), it.optDouble("minlon"), it.optDouble("maxlat"), it.optDouble("maxlon")) }
                ?.takeIf { a -> a.none { it.isNaN() } }
            val la = if (e.has("lat")) e.optDouble("lat") else bb?.let { (it[0] + it[2]) / 2 } ?: Double.NaN
            val lo = if (e.has("lon")) e.optDouble("lon") else bb?.let { (it[1] + it[3]) / 2 } ?: Double.NaN
            if (la.isNaN() || lo.isNaN()) continue
            val tags = e.optJSONObject("tags")
            val name = tags?.optString("name:ar")?.takeIf { it.isNotBlank() }
                ?: tags?.optString("name")?.takeIf { it.isNotBlank() }
                ?: "مسجد"
            val tg = tags
            val m0 = Mosque(name, la, lo, 0.0, bb = bb)
            out += m0.copy(distKm = edgeKm(lat, lng, m0), kind = kindOf(name, tg),
                women = if (tg?.optString("female") == "yes") true else null,
                stroller = if (tg?.optString("wheelchair") == "yes") true else null)
        }
        return out
    }

    /** Places we added ourselves (not the open data), for the counter below. */
    @Volatile private var ownSpots: List<Pair<Double, Double>> = emptyList()

    /** Counter: the user goes to a mosque we added. Only the number is kept, never which mosque. */
    fun countGo(c: android.content.Context, lat: Double, lng: Double) {
        if (ownSpots.any { distanceKm(lat, lng, it.first, it.second) < 0.08 }) Ga.ev(c, "own", "mosque", "go")
    }

    private fun queryCustom(lat: Double, lng: Double): List<Mosque> {
        val text = get(Config.CUSTOM_MOSQUES_URL)
        val arr = JSONArray(text)
        val out = ArrayList<Mosque>()
        val own = ArrayList<Pair<Double, Double>>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val la = o.getDouble("lat")
            val lo = o.getDouble("lng")
            if (o.optString("src") != "open") own += la to lo
            val d = distanceKm(lat, lng, la, lo)
            val name = o.optString("name").takeIf { !o.isNull("name") && it.isNotBlank() } ?: "مسجد"
            fun flag(k: String): Boolean? = if (o.has(k) && !o.isNull(k)) o.optBoolean(k) else null
            if (d <= 15) out += Mosque(name, la, lo, d, flag("women"), flag("parking"),
                kindOfType(o.optString("type"), name), flag("stroller"))
        }
        ownSpots = own
        return out
    }

    /** Name without مسجد / جامع and spelling differences, to find the same mosque in two lists. */
    private fun sameName(n: String): String = n.replace(Regex("[أإآ]"), "ا").replace('ة', 'ه').replace('ى', 'ي')
        .replace(Regex("مسجد|جامع|الشيخ|\\bال|\\s"), "")

    /** Same place listed twice (within ~40 m -> keep one, prefer a real name, keep women/parking info. */
    private fun dedupe(list: List<Mosque>): List<Mosque> {
        val out = ArrayList<Mosque>()
        for (m in list.sortedBy { if (it.name == "مسجد") 1 else 0 }) {
            val key = sameName(m.name)
            val i = out.indexOfFirst {
                val d = distanceKm(it.lat, it.lng, m.lat, m.lng)
                d < 0.04 || (d < 0.25 && key.isNotEmpty() && key == sameName(it.name))
            }
            if (i < 0) out += m
            else out[i] = out[i].copy(women = out[i].women ?: m.women, parking = out[i].parking ?: m.parking,
                kind = out[i].kind ?: m.kind, stroller = out[i].stroller ?: m.stroller)
        }
        return out
    }

    private fun get(url: String, timeoutMs: Int = 6000): String {
        val con = URL(url).openConnection() as HttpURLConnection
        con.connectTimeout = minOf(timeoutMs, 6000)
        con.readTimeout = timeoutMs
        con.setRequestProperty("User-Agent", "AqrabMasjid-Android/1.0")
        try {
            if (con.responseCode != 200) throw Exception("HTTP ${con.responseCode}")
            return con.inputStream.bufferedReader().readText()
        } finally {
            con.disconnect()
        }
    }

    fun distanceKm(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2) * sin(dLng / 2)
        return r * 2 * atan2(sqrt(a), sqrt(1 - a))
    }

    fun fmtDistance(km: Double): String =
        if (km < 1) L.t("${(km * 1000).toInt()} م", "${(km * 1000).toInt()} m")
        else String.format(java.util.Locale.US, L.t("%.1f كم", "%.1f km"), km)
}
