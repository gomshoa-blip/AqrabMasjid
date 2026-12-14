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
import com.aqrabmasjid.app.L
import com.aqrabmasjid.app.LocationHelper
import com.aqrabmasjid.app.Mosque
import com.aqrabmasjid.app.MosqueRepo

/** Main car screen (POI): nearest mosques on a map. Tap one to start navigation. */
class MosqueListScreen(carContext: CarContext, private val isRoot: Boolean = false) : Screen(carContext) {

    private var mosques: List<Mosque>? = null
    private var error: String? = null
    private var loading = true

    init {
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
            MosqueRepo.nearby(carContext, loc.first, loc.second) { list ->
                loading = false
                mosques = list
                error = if (list == null) L.t("تعذر الاتصال بالإنترنت", "No internet connection") else null
                invalidate()
            }
        }
    }

    override fun onGetTemplate(): Template {
        val b = PlaceListMapTemplate.Builder()
            .setTitle(L.t("أقرب المساجد", "Nearest mosques"))
            .setHeaderAction(if (isRoot) Action.APP_ICON else Action.BACK)
            .setActionStrip(
                ActionStrip.Builder()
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
        val m = mosques
        if (m.isNullOrEmpty()) {
            list.setNoItemsMessage(error ?: L.t("لا توجد مساجد قريبة", "No mosques nearby"))
        } else {
            m.take(placeLimit()).forEach { mo ->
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
        }

        return b.setItemList(list.build())
            .setCurrentLocationEnabled(LocationHelper.hasPermission(carContext))
            .build()
    }

    /** Android Auto requires a DistanceSpan in every map-list row. */
    private fun distanceText(mo: Mosque): CharSequence {
        val extra = mo.extras().let { if (it.isEmpty()) "" else " · $it" }
        val km = mo.distKm.takeIf { it.isFinite() && it >= 0 } ?: 0.0
        val dist = if (km < 1.0) Distance.create(km * 1000, Distance.UNIT_METERS)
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
        val uri = Uri.parse("geo:${m.lat},${m.lng}?q=${m.lat},${m.lng}(${Uri.encode(m.name)})")
        try {
            carContext.startCarApp(Intent(CarContext.ACTION_NAVIGATE, uri))
        } catch (e: Exception) {
            CarToast.makeText(carContext, L.t("لا يوجد تطبيق ملاحة", "No navigation app"), CarToast.LENGTH_LONG).show()
        }
    }
}
