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
import com.aqrabmasjid.app.RouteInfo
import com.aqrabmasjid.app.RouteTimes

/**
 * Main car screen (POI): nearest mosques as a list only. Tap one to open it in Google Maps.
 * Only mosques here: Google Play does not allow prayer times or radio inside a POI car app.
 * The radio is its own media app in the car (RadioCarService).
 * No map here on purpose: the Android Auto map can not be touched, and that misled drivers.
 */
class MosqueListScreen(carContext: CarContext, private val isRoot: Boolean = false) : Screen(carContext) {

    private var mosques: List<Mosque>? = null
    private var routes: Map<Pair<Double, Double>, RouteInfo> = emptyMap()   // driving time of each mosque in the list
    private var error: String? = null
    private var loading = true
    private var refreshesLeft = 2
    private var lastAt: Pair<Double, Double>? = null    // where the list was made
    private var retried = false
    private var loadId = 0                              // only the newest search may change the screen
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
            GooglePlaces.nearby(carContext, loc.first, loc.second) { list ->
                if (id != loadId) return@nearby
                // Mosques with no name on the map: show their street, so the rows are not all «مسجد»
                // Weak signal for a moment, or the free map is slow: try once more by itself
                if (list.isNullOrEmpty() && !retried) {
                    retried = true
                    handler.postDelayed({ if (id == loadId) load() }, 3000)
                    return@nearby
                }
                retried = false
                // Fastest drive first, not the shortest straight line (a mosque across the highway can be 5 km away)
                RouteTimes.sortForCar(loc.first, loc.second, LocationHelper.heading(), list.orEmpty()) { ranked ->
                if (id != loadId) return@sortForCar
                CarNames.addStreets(carContext, ranked.map { it.first }) { named ->
                    if (id != loadId) return@addStreets
                    loading = false
                    if (named.isNotEmpty() || mosques == null) {   // keep the old list if this try found nothing
                        mosques = named
                        routes = ranked.mapNotNull { (m, r) -> r?.let { (m.lat to m.lng) to it } }.toMap()
                    }
                    if (list != null) lastAt = loc
                    error = if (list == null) L.t("لم نجد المساجد الآن، قد تكون الشبكة ضعيفة – اضغط تحديث", "Could not get mosques now, the signal may be weak – tap refresh") else null
                    invalidate()
                }
                }
            }
        }
    }

    override fun onGetTemplate(): Template {
        val canRefresh = !loading && (refreshesLeft > 0 || freeRefresh())
        val b = ListTemplate.Builder()
            .setTitle(L.t("أقرب المساجد", "Nearest mosques"))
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
        val r = routes[mo.lat to mo.lng]
        val time = r?.minutes?.let { L.t("$it ${if (it in 3..10) "دقائق" else "دقيقة"} · ", "$it min · ") } ?: ""
        val side = when (r?.ahead) {
            true -> " · " + L.t("أمامك", "Ahead")
            false -> " · " + L.t("خلفك", "Behind")
            null -> ""
        }
        val extra = side + mo.extras().let { if (it.isEmpty()) "" else " · $it" }
        val km = (r?.roadKm ?: mo.distKm).takeIf { it.isFinite() && it >= 0 } ?: 0.0
        val dist = if (km < 0.995) Distance.create(Math.round(km * 100) * 10.0, Distance.UNIT_METERS)  // 600 m, not 599.5 m
                   else Distance.create(km, Distance.UNIT_KILOMETERS)
        val text = SpannableString("$time $extra")
        text.setSpan(DistanceSpan.create(dist), time.length, time.length + 1, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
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
        com.aqrabmasjid.app.MosqueRepo.countGo(carContext, m.lat, m.lng)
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
