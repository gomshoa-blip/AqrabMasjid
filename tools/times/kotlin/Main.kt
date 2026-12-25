package com.aqrabmasjid.app

import android.content.Context
import java.io.File
import java.util.Locale

// Small stand-ins for the Android parts that PrayerCalc.kt uses
object L {
    const val icu = "en"; val locale: Locale = Locale.US
    fun t(ar: String, en: String) = en
    fun latin(s: String) = s
}
object Prefs {
    var cc: String? = null
    fun country(c: Context): String? = cc
    fun iqama(c: Context, p: Prayer) = -1
    fun calcMethod(c: Context): String? = null
    fun adj(c: Context, k: String) = 0
}

fun main() {
    val c = Context(); val sb = StringBuilder()
    val f = java.text.SimpleDateFormat("HH:mm")
    for (line in File("tools/times/places.txt").readLines().filter { it.isNotBlank() }) {
        val (cc, la, lo) = line.split(" "); Prefs.cc = cc
        for (m in 1..12) for (d in listOf(5, 20)) {
            val noon = java.util.GregorianCalendar(2027, m - 1, d, 12, 0).timeInMillis
            val t = PrayerCalc.day(c, la.toDouble(), lo.toDouble(), noon).list
            sb.append("$cc $la $lo ${"2027-%02d-%02d".format(m, d)} ${t.joinToString(" ") { f.format(java.util.Date(it.adhan)) }}\n")
        }
    }
    // Every Saudi city point, every day of the official tables (points written by site.js)
    Prefs.cc = "SA"
    val web = File("site/uq-fix-1.txt").readText().trim()   // the file the phones download; a broken one must be refused
    check(PrayerCalc.readFix(web) != null && PrayerCalc.readFix("<html>") == null && PrayerCalc.readFix(web.take(2000)) == null)
    PrayerCalc.useFix(web)
    val dayCount = File("/tmp/sa-days.txt").readLines().count { it.isNotBlank() }
    for (line in File("/tmp/sa-points.txt").readLines().filter { it.isNotBlank() }) {
        val (la, lo) = line.split(" ")
        val g = java.util.GregorianCalendar(2026, 0, 1, 12, 0); val ds = java.text.SimpleDateFormat("yyyy-MM-dd")
        repeat(dayCount) {
            val t = PrayerCalc.day(c, la.toDouble(), lo.toDouble(), g.timeInMillis).list
            sb.append("SA $la $lo ${ds.format(g.time)} ${t.joinToString(" ") { f.format(java.util.Date(it.adhan)) }}\n")
            g.add(java.util.Calendar.DATE, 1)
        }
    }
    File("/tmp/android.txt").writeText(sb.toString())
}
