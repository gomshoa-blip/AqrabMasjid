package com.aqrabmasjid.app.car

import android.content.Intent
import android.net.Uri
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
import com.aqrabmasjid.app.L
import com.aqrabmasjid.app.LocationHelper
import com.aqrabmasjid.app.Mosque
import com.aqrabmasjid.app.GooglePlaces
import com.aqrabmasjid.app.R

/**
 * Main car screen (POI): nearest mosques as a list only. Tap one to open it in Google Maps.
 * No map here on purpose: the Android Auto map can not be touched, and that misled drivers.
 */
class MosqueListScreen(carContext: CarContext, private val isRoot: Boolean = false) : Screen(carContext) {

    private var mosques: List<Mosque>? = null
    private var error: String? = null
    private var loading = true
    private var refreshesLeft = 2

    init {
        load()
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
        LocationHelper.get(carContext) { loc ->
            if (loc == null) {
                loading = false
                error = L.t("لا يوجد موقع. افتح التطبيق في الجوال واسمح بالموقع", "No location. Open the app on your phone and allow location")
                invalidate()
                return@get
            }
            GooglePlaces.nearby(carContext, loc.first, loc.second) { list ->
                // Mosques with no name on the map: show their street, so the rows are not all «مسجد»
                CarNames.addStreets(carContext, list.orEmpty()) { named ->
                    loading = false
                    mosques = named
                    error = if (list == null) L.t("تعذر الاتصال بالإنترنت", "No internet connection") else null
                    invalidate()
                }
            }
        }
    }

    override fun onGetTemplate(): Template {
        val canRefresh = !loading && (refreshesLeft > 0 || freeRefresh())
        val b = ListTemplate.Builder()
            .setTitle(L.t("أقرب المساجد", "Nearest mosques"))
            .setHeaderAction(if (isRoot) Action.APP_ICON else Action.BACK)
            .setActionStrip(
                ActionStrip.Builder()
                    // Android Auto allows only one button with text here, so refresh is an icon
                    .apply {
                        if (canRefresh) addAction(
                            Action.Builder()
                                .setIcon(CarIcon.Builder(IconCompat.createWithResource(carContext, R.drawable.ic_refresh)).build())
                                .setOnClickListener { reload() }
                                .build()
                        )
                    }
                    .addAction(
                        Action.Builder()
                            .setTitle(L.t("مواقيت الصلاة", "Prayer times"))
                            .setOnClickListener { screenManager.push(PrayerScreen(carContext)) }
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
        list.addItem(
            Row.Builder()
                .setTitle(L.t("الإذاعات", "Radio"))
                .setBrowsable(true)
                .setOnClickListener { openRadio() }
                .build()
        )
        m.take((rowLimit() - 2).coerceAtLeast(1)).forEach { mo ->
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

    private fun openRadio() = screenManager.push(RadioScreen(carContext))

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
        startMaps(Uri.parse("geo:${m.lat},${m.lng}?q=${m.lat},${m.lng}(${Uri.encode(m.name)})"))
    }

    /** Google Maps on the car screen, searching «مسجد» around the car (always in Arabic, like the phone). */
    private fun searchMaps() = startMaps(Uri.parse("geo:0,0?q=" + Uri.encode("مسجد")))

    private fun startMaps(uri: Uri) {
        try {
            carContext.startCarApp(Intent(CarContext.ACTION_NAVIGATE, uri))
        } catch (e: Exception) {
            CarToast.makeText(carContext, L.t("لا يوجد تطبيق ملاحة", "No navigation app"), CarToast.LENGTH_LONG).show()
        }
    }
}
