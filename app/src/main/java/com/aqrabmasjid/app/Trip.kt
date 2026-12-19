package com.aqrabmasjid.app

import android.content.Context
import android.net.Uri

/**
 * «رحلتي»: the place the user is driving to (home, work or any place).
 * Google Maps does not let other apps add a stop to a running trip,
 * so when the user picks a mosque we open ONE new trip: mosque first, then this place.
 * After the prayer Google Maps goes on to the place by itself.
 */
object Trip {
    data class Place(val name: String, val lat: Double, val lng: Double)

    private const val KEEP_MS = 6 * 60 * 60 * 1000L   // a trip is forgotten after 6 hours
    private fun p(c: Context) = c.getSharedPreferences("aqrab_trip", Context.MODE_PRIVATE)

    private fun read(c: Context, k: String): Place? {
        val s = p(c)
        if (!s.contains(k + "_lat")) return null
        return Place(s.getString(k + "_name", "") ?: "",
            s.getFloat(k + "_lat", 0f).toDouble().let { s.getString(k + "_latS", null)?.toDoubleOrNull() ?: it },
            s.getFloat(k + "_lng", 0f).toDouble().let { s.getString(k + "_lngS", null)?.toDoubleOrNull() ?: it })
    }

    private fun write(c: Context, k: String, pl: Place) {
        p(c).edit().putString(k + "_name", pl.name)
            .putFloat(k + "_lat", pl.lat.toFloat()).putFloat(k + "_lng", pl.lng.toFloat())
            .putString(k + "_latS", pl.lat.toString()).putString(k + "_lngS", pl.lng.toString()).apply()
    }

    fun home(c: Context) = read(c, "home")
    fun work(c: Context) = read(c, "work")
    fun saveHome(c: Context, pl: Place) = write(c, "home", pl)
    fun saveWork(c: Context, pl: Place) = write(c, "work", pl)

    /** The trip now, or null (none, too old, or we already reached it). */
    fun current(c: Context): Place? {
        val t = p(c).getLong("trip_t", 0L)
        if (t == 0L || System.currentTimeMillis() - t > KEEP_MS) return null
        val pl = read(c, "trip") ?: return null
        Prefs.location(c)?.let { (lat, lng) -> if (km(lat, lng, pl.lat, pl.lng) < 0.3) { clear(c); return null } }
        return pl
    }

    fun start(c: Context, pl: Place) {
        write(c, "trip", pl)
        p(c).edit().putLong("trip_t", System.currentTimeMillis()).apply()
    }

    fun clear(c: Context) = p(c).edit().putLong("trip_t", 0L).apply()

    /** Phone: Google Maps driving to the place. */
    fun placeUri(pl: Place): Uri =
        Uri.parse("https://www.google.com/maps/dir/?api=1&destination=${pl.lat},${pl.lng}&travelmode=driving&dir_action=navigate")

    /** Phone: to the mosque; with a trip, mosque is a stop and the trip's place stays the end. */
    fun mosqueUri(c: Context, lat: Double, lng: Double): Uri {
        val t = current(c) ?: return Uri.parse("https://www.google.com/maps/dir/?api=1&destination=$lat,$lng")
        return Uri.parse("https://www.google.com/maps/dir/?api=1&destination=${t.lat},${t.lng}" +
            "&waypoints=$lat,$lng&travelmode=driving&dir_action=navigate")
    }

    fun km(a1: Double, o1: Double, a2: Double, o2: Double): Double {
        val r = 6371.0
        val da = Math.toRadians(a2 - a1); val dob = Math.toRadians(o2 - o1)
        val h = Math.sin(da / 2).let { it * it } +
            Math.cos(Math.toRadians(a1)) * Math.cos(Math.toRadians(a2)) * Math.sin(dob / 2).let { it * it }
        return 2 * r * Math.asin(Math.sqrt(h))
    }
}
