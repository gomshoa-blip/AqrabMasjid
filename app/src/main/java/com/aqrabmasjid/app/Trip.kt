package com.aqrabmasjid.app

import android.content.Context
import android.net.Uri

/** Google Maps link to a mosque (plain directions, no extra stops). */
object Trip {
    fun mosqueUri(@Suppress("UNUSED_PARAMETER") c: Context, lat: Double, lng: Double): Uri =
        Uri.parse("https://www.google.com/maps/dir/?api=1&destination=$lat,$lng")
}
