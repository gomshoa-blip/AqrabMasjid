package com.aqrabmasjid.app

import android.app.Activity
import android.os.Build
import android.window.OnBackInvokedDispatcher

/** Android 16 does not call onBackPressed any more: the back button must be asked for like this. Older phones ignore it. */
fun Activity.onBack(run: () -> Unit) {
    if (Build.VERSION.SDK_INT >= 33)
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { run() }
}
