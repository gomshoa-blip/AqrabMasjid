package com.aqrabmasjid.app.car

import android.content.Context
import android.location.Geocoder
import android.os.Handler
import android.os.Looper
import com.aqrabmasjid.app.L
import com.aqrabmasjid.app.Mosque
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** Many mosques have no name on the map: show «مسجد – <street>» on the car screen. */
object CarNames {
    private const val NO_NAME = "مسجد"
    private const val WAIT_MS = 4000L
    private val pool = Executors.newFixedThreadPool(4)
    private val main = Handler(Looper.getMainLooper())
    private val known = ConcurrentHashMap<String, String>()

    private fun key(m: Mosque) = "${L.lang}:${m.lat},${m.lng}"

    /** Calls [cb] once on the main thread, after 4 seconds at most (then without the missing streets). */
    fun addStreets(c: Context, list: List<Mosque>, cb: (List<Mosque>) -> Unit) {
        val todo = list.take(6).filter { it.name == NO_NAME && !known.containsKey(key(it)) }
        var done = false
        fun finish() {
            if (done) return
            done = true
            cb(list.map { m ->
                if (m.name != NO_NAME) m
                else known[key(m)]?.let { m.copy(name = L.t(NO_NAME, "Mosque") + " – " + it) } ?: m
            })
        }
        if (todo.isEmpty() || !Geocoder.isPresent()) { finish(); return }
        val left = AtomicInteger(todo.size)
        todo.forEach { m ->
            pool.execute {
                try {
                    @Suppress("DEPRECATION")
                    val a = Geocoder(c, L.locale).getFromLocation(m.lat, m.lng, 1)?.firstOrNull()
                    (clean(a?.thoroughfare) ?: clean(a?.subLocality))?.let { known[key(m)] = it }
                } catch (_: Exception) {
                }
                if (left.decrementAndGet() == 0) main.post { finish() }
            }
        }
        main.postDelayed({ finish() }, WAIT_MS)
    }

    /** No "Unnamed Road" and no plus codes (JJ5Q+8F). */
    private fun clean(s: String?): String? =
        s?.trim()?.takeIf { it.isNotEmpty() && '+' !in it && !it.contains("unnamed", true) && !it.contains("بدون اسم") }
}
