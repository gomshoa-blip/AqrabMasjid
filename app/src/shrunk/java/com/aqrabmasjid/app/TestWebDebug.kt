package com.aqrabmasjid.app

import android.content.ContentProvider
import android.content.ContentValues
import android.net.Uri
import android.webkit.WebView

/** Only in the "shrunk" emulator test build, never in the Google Play build. */
class TestWebDebug : ContentProvider() {
    override fun onCreate(): Boolean { WebView.setWebContentsDebuggingEnabled(true); return true }
    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = null
    override fun getType(u: Uri): String? = null
    override fun insert(u: Uri, v: ContentValues?): Uri? = null
    override fun delete(u: Uri, s: String?, a: Array<String>?) = 0
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
}
