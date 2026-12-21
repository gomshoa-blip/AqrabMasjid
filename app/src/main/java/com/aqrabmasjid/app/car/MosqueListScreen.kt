package com.aqrabmasjid.app.car

import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.SpannableString
import android.text.Spanned
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.constraints.ConstraintManager
import androidx.car.app.versioning.CarAppApiLevels
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarIcon
import androidx.car.app.model.Distance
import androidx.car.app.model.DistanceSpan
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.aqrabmasjid.app.L
import com.aqrabmasjid.app.LocationHelper
import com.aqrabmasjid.app.Mosque
import com.aqrabmasjid.app.MosqueRepo
import com.aqrabmasjid.app.GooglePlaces
import com.aqrabmasjid.app.R

/**
 * Main car screen (POI): nearest mosques as a list only. Tap one to open it in Google Maps.
 * Only mosques here: Google Play does not allow prayer times or radio inside a POI car app.
 * The radio is its own media app in the car (RadioCarService).
 * No map here on purpose: the Android Auto map can not be touched, and that misled drivers.
 */
class MosqueListScreen(carContext: CarContext, private val isRoot: Boolean = false) : Screen(carContext) {

    private var mosques: List<Mosque>? = null
    private var error: String? = null
    private var loading = true
    private var refreshesLeft = 2
    private var lastAt: Pair<Double, Double>? = null    // where the list was made
    private var retried = false
    private var loadId = 0                              // only the newest search may change the screen
    private var ahead = false                           // driving: the list shows only mosques ahead on the road
    private val handler = Handler(Looper.getMainLooper())

    /** The list updates by itself: every 45 s, if the car moved 700 m or more, look again (only in cars that allow it). */
    private val watch = object : Runnable {
        override fun run() {
            handler.postDelayed(this, 45_000)
            if (loading || !freeRefresh()) return
            LocationHelper.get(carContext) { loc ->
                val old = lastAt
                if (loc != null && (old == null || MosqueRepo.distanceKm(old.first, old.second, loc.first, loc.second) >= 0.7)) {
                    loading = true; invalidate(); load()
                }
            }
        }
    }

    init {
        load()
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) { handler.postDelayed(watch, 45_000) }
            override fun onStop(owner: LifecycleOwner) { handler.removeCallbacks(watch) }
        })
    }

    /** Refresh button on the car screen (the list does not change by itself while driving). */
    private fun reload() {
        if (!freeRefresh()) refreshesLeft--
        loading = true
        invalidate()
        load()
    }

    /** Newer cars do not count refreshes. Older ones close an app that shows over 5 screens in a row. */
    private fun freeRefresh(): Boolean =
        carContext.carAppApiLevel >= CarAppApiLevels.LEVEL_6 &&
            carContext.getCarService(ConstraintManager::class.java).isAppDrivenRefreshEnabled

    private fun load() {
        loading = true
        val id = ++loadId
        // Never spin for ever: after 20 s show the old list (or the Google Maps row) with a note
        handler.postDelayed({
            if (id == loadId && loading) {
                // The search goes on: if it answers late, the list still shows
                loading = false
                error = L.t("البحث أخذ وقتًا طويلًا، قد تكون الشبكة ضعيفة – اضغط تحديث أو اختر من خرائط Google",
                            "Search took too long, the signal may be weak – tap refresh or choose in Google Maps")
                invalidate()
            }
        }, 20_000)
        LocationHelper.get(carContext) { loc ->
            if (id != loadId) return@get
            if (loc == null) {
                loading = false
                error = L.t("لا يوجد موقع. افتح التطبيق في الجوال واسمح بالموقع", "No location. Open the app on your phone and allow location")
                invalidate()
                return@get
            }
            // Driving: look around a point ahead on the road, not around the car (the car has passed the ones behind)
            val head = LocationHelper.heading()?.toDouble()
            val at = if (head != null) Ahead.point(loc.first, loc.second, head, Ahead.LOOK_KM) else loc
            GooglePlaces.nearby(carContext, at.first, at.second) { found ->
                if (id != loadId) return@nearby
                val picked = found?.let { Ahead.filter(it, loc.first, loc.second, head) }
                val list = picked?.first
                // Mosques with no name on the map: show their street, so the rows are not all «مسجد»
                // Weak signal for a moment, or the free map is slow: try once more by itself
                if (list.isNullOrEmpty() && !retried) {
                    retried = true
                    handler.postDelayed({ if (id == loadId) load() }, 3000)
                    return@nearby
                }
                retried = false
                CarNames.addStreets(carContext, list.orEmpty()) { named ->
                    if (id != loadId) return@addStreets
                    loading = false
                    if (named.isNotEmpty() || mosques == null) { mosques = named; ahead = picked?.second == true }   // keep the old list if this try found nothing
                    if (list != null) lastAt = loc
                    error = if (list == null) L.t("لم نجد المساجد الآن، قد تكون الشبكة ضعيفة – اضغط تحديث", "Could not get mosques now, the signal may be weak – tap refresh") else null
                    invalidate()
                }
            }
        }
    }

    override fun onGetTemplate(): Template {
        val canRefresh = !loading && (refreshesLeft > 0 || freeRefresh())
        val b = ListTemplate.Builder()
            .setTitle(if (ahead) L.t("مساجد أمامك", "Mosques ahead") else L.t("أقرب المساجد", "Nearest mosques"))
            .setHeaderAction(if (isRoot) Action.APP_ICON else Action.BACK)
        // An empty action strip crashes, so it is added only with the refresh button
        if (canRefresh) b.setActionStrip(
            ActionStrip.Builder()
                .addAction(
                    Action.Builder()
                        .setIcon(CarIcon.Builder(IconCompat.createWithResource(carContext, R.drawable.ic_refresh)).build())
                        .setOnClickListener { reload() }
                        .build()
                )
                .build()
        )

        if (loading) return b.setLoading(true).build()

        val list = ItemList.Builder()
        val m = mosques.orEmpty()
        val note = error ?: if (m.isEmpty()) L.t("لا توجد مساجد قريبة", "No mosques nearby") else null
        // Our list misses some mosques. Google Maps has them all, and there the driver can touch the map.
        list.addItem(
            Row.Builder()
                .setTitle(L.t("اختر من خرائط Google", "Choose in Google Maps"))
                .apply { note?.let { addText(it) } }
                .setBrowsable(true)
                .setOnClickListener { searchMaps() }
                .build()
        )
        m.take((rowLimit() - 1).coerceAtLeast(1)).forEach { mo ->
            list.addItem(
                Row.Builder()
                    .setTitle(mo.name)
                    .addText(distanceText(mo))
                    .setBrowsable(true)
                    .setOnClickListener { navigate(mo) }
                    .build()
            )
        }
        return b.setSingleList(list.build()).build()
    }

    /** DistanceSpan: the car shows the distance in its own units. */
    private fun distanceText(mo: Mosque): CharSequence {
        val extra = mo.extras().let { if (it.isEmpty()) "" else " · $it" }
        val km = mo.distKm.takeIf { it.isFinite() && it >= 0 } ?: 0.0
        val dist = if (km < 0.995) Distance.create(Math.round(km * 100) * 10.0, Distance.UNIT_METERS)  // 600 m, not 599.5 m
                   else Distance.create(km, Distance.UNIT_KILOMETERS)
        val text = SpannableString(" $extra")
        text.setSpan(DistanceSpan.create(dist), 0, 1, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
        return text
    }

    /** Some cars allow fewer rows while driving. */
    private fun rowLimit(): Int {
        if (carContext.carAppApiLevel < CarAppApiLevels.LEVEL_2) return 6
        return carContext.getCarService(ConstraintManager::class.java)
            .getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST)
            .coerceAtMost(12)
    }

    private fun navigate(m: Mosque) {
        com.aqrabmasjid.app.Ga.ev(carContext, "car", "mosque", "go")
        startMaps(Uri.parse("geo:${m.lat},${m.lng}?q=${m.lat},${m.lng}(${Uri.encode(m.name)})"))
    }

    /** Google Maps on the car screen, searching «مسجد» around the car (always in Arabic, like the phone). */
    private fun searchMaps() = com.aqrabmasjid.app.Ga.ev(carContext, "car", "maps", "search").let { startMaps(Uri.parse("geo:0,0?q=" + Uri.encode("مسجد"))) }

    private fun startMaps(uri: Uri) {
        try {
            carContext.startCarApp(Intent(CarContext.ACTION_NAVIGATE, uri))
        } catch (e: Exception) {
            CarToast.makeText(carContext, L.t("لا يوجد تطبيق ملاحة", "No navigation app"), CarToast.LENGTH_LONG).show()
        }
    }
}

/**
 * Mosques ahead on the road, for a driver at prayer time.
 * The phone does not know the route, so «ahead» = in the driving direction (±60°).
 * A mosque very close (200 m) stays, even a little to the side.
 */
object Ahead {
    /** How far ahead the search looks (km). */
    const val LOOK_KM = 2.5
    private const val CONE = 60.0
    private const val CLOSE_KM = 0.2

    /** The point [km] ahead of (lat, lng) in direction [bearing] (degrees). */
    fun point(lat: Double, lng: Double, bearing: Double, km: Double): Pair<Double, Double> {
        val r = km / 6371.0
        val b = Math.toRadians(bearing)
        val la = Math.toRadians(lat); val lo = Math.toRadians(lng)
        val la2 = Math.asin(Math.sin(la) * Math.cos(r) + Math.cos(la) * Math.sin(r) * Math.cos(b))
        val lo2 = lo + Math.atan2(Math.sin(b) * Math.sin(r) * Math.cos(la), Math.cos(r) - Math.sin(la) * Math.sin(la2))
        return Math.toDegrees(la2) to Math.toDegrees(lo2)
    }

    /** Direction from the car to the mosque (degrees, 0 = north). */
    private fun bearing(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val p1 = Math.toRadians(lat1); val p2 = Math.toRadians(lat2); val dl = Math.toRadians(lng2 - lng1)
        val y = Math.sin(dl) * Math.cos(p2)
        val x = Math.cos(p1) * Math.sin(p2) - Math.sin(p1) * Math.cos(p2) * Math.cos(dl)
        return (Math.toDegrees(Math.atan2(y, x)) + 360) % 360
    }

    /**
     * Distance again from the car (the search was around the point ahead), nearest first.
     * Driving: only the ones ahead (true). If none is ahead, the nearest ones (false), better than an empty list.
     */
    fun filter(list: List<Mosque>, lat: Double, lng: Double, heading: Double?): Pair<List<Mosque>, Boolean> {
        val all = list.map { it.copy(distKm = MosqueRepo.distanceKm(lat, lng, it.lat, it.lng)) }.sortedBy { it.distKm }
        if (heading == null) return all to false
        val front = all.filter { m ->
            if (m.distKm <= CLOSE_KM) return@filter true
            val d = Math.abs(((bearing(lat, lng, m.lat, m.lng) - heading + 540) % 360) - 180)
            d <= CONE
        }
        return if (front.isEmpty()) all to false else front to true
    }
}
