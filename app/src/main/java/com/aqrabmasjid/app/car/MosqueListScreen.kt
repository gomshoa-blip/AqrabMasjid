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
import androidx.car.app.model.CarLocation
import androidx.car.app.model.Distance
import androidx.car.app.model.DistanceSpan
import androidx.car.app.model.ItemList
import androidx.car.app.model.Metadata
import androidx.car.app.model.Place
import androidx.car.app.model.PlaceListMapTemplate
import androidx.car.app.model.PlaceMarker
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.core.graphics.drawable.IconCompat
import com.aqrabmasjid.app.L
import com.aqrabmasjid.app.LocationHelper
import com.aqrabmasjid.app.Mosque
import com.aqrabmasjid.app.GooglePlaces
import com.aqrabmasjid.app.Prefs
import com.aqrabmasjid.app.R

/** Main car screen (POI): nearest mosques on a map. Tap one to start navigation. */
class MosqueListScreen(carContext: CarContext, private val isRoot: Boolean = false) : Screen(carContext) {

    private var mosques: List<Mosque>? = null
    private var error: String? = null
    private var loading = true

    init {
        load()
    }

    /** Refresh button on the car screen (the list does not change by itself while driving). */
    private fun reload() {
        loading = true
        invalidate()
        load()
    }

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
        val b = PlaceListMapTemplate.Builder()
            .setTitle(L.t("أقرب المساجد", "Nearest mosques"))
            .setHeaderAction(if (isRoot) Action.APP_ICON else Action.BACK)
            .setActionStrip(
                ActionStrip.Builder()
                    // Android Auto allows only one button with text here, so the radio button is an icon
                    .addAction(
                        Action.Builder()
                            .setIcon(CarIcon.Builder(IconCompat.createWithResource(carContext, R.drawable.ic_radio)).build())
                            .setOnClickListener { openRadio() }
                            .build()
                    )
                    .addAction(
                        Action.Builder()
                            .setTitle(L.t("مواقيت الصلاة", "Prayer times"))
                            .setOnClickListener { screenManager.push(PrayerScreen(carContext)) }
                            .build()
                    )
                    .build()
            )

        if (LocationHelper.hasPermission(carContext)) b.setCurrentLocationEnabled(true)

        if (loading) {
            // Start on the last known place, not on the world map
            Prefs.location(carContext)?.let { (lat, lng) ->
                b.setAnchor(Place.Builder(CarLocation.create(lat, lng)).build())
            }
            return b.setLoading(true).build()
        }
        if (carContext.carAppApiLevel >= CarAppApiLevels.LEVEL_5) b.setOnContentRefreshListener { reload() }

        val list = ItemList.Builder()
        val m = mosques.orEmpty()
        val note = error ?: if (m.isEmpty()) L.t("لا توجد مساجد قريبة", "No mosques nearby") else null
        // The car map itself can not be touched (Android Auto rule) and our list misses some mosques:
        // Google Maps on the car screen has them all, and there the driver can pick on the map.
        list.addItem(
            Row.Builder()
                .setTitle(L.t("🔎 ابحث في خرائط Google", "🔎 Search in Google Maps"))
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
        m.take((placeLimit() - 2).coerceAtLeast(1)).forEach { mo ->
            val place = Place.Builder(CarLocation.create(mo.lat, mo.lng))
                .setMarker(PlaceMarker.Builder().build())
                .build()
            list.addItem(
                Row.Builder()
                    .setTitle(mo.name)
                    .addText(distanceText(mo))
                    .setMetadata(Metadata.Builder().setPlace(place).build())
                    .setOnClickListener { navigate(mo) }
                    .build()
            )
        }
        return b.setItemList(list.build()).build()
    }

    private fun openRadio() = screenManager.push(RadioScreen(carContext))

    /** Android Auto requires a DistanceSpan in every map-list row. */
    private fun distanceText(mo: Mosque): CharSequence {
        val extra = mo.extras().let { if (it.isEmpty()) "" else " · $it" }
        val km = mo.distKm.takeIf { it.isFinite() && it >= 0 } ?: 0.0
        val dist = if (km < 0.995) Distance.create(Math.round(km * 100) * 10.0, Distance.UNIT_METERS)  // 600 m, not 599.5 m
                   else Distance.create(km, Distance.UNIT_KILOMETERS)
        val text = SpannableString(" $extra")
        text.setSpan(DistanceSpan.create(dist), 0, 1, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
        return text
    }

    /** Some cars allow fewer places while driving. */
    private fun placeLimit(): Int {
        if (carContext.carAppApiLevel < CarAppApiLevels.LEVEL_2) return 6
        return carContext.getCarService(ConstraintManager::class.java)
            .getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_PLACE_LIST)
            .coerceAtMost(6)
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
