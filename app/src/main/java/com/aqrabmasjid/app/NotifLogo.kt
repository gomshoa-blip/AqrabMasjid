package com.aqrabmasjid.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory

/** App logo as a picture for notifications, so watches (e.g. Huawei) show the logo clearly. */
object NotifLogo {
    private var bmp: Bitmap? = null
    fun get(c: Context): Bitmap? = bmp ?: try {
        BitmapFactory.decodeResource(c.resources, R.drawable.notif_logo).also { bmp = it }
    } catch (_: Exception) { null }
}
