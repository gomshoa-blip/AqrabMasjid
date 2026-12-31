package com.aqrabmasjid.app

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

/** Posters to print and hang at mosques (site /posters/). Pictures go to the share sheet, PDF files to the printer. */
class PostersActivity : Activity() {
    override fun attachBaseContext(base: Context) { super.attachBaseContext(Look.wrap(base)) }
    private lateinit var web: WebView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        L.init(this)
        web = WebView(this)
        web.setBackgroundColor(Color.parseColor("#0B100D"))
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.addJavascriptInterface(Bridge(), "AqrabPosters")
        web.webViewClient = object : OfflineClient(this@PostersActivity) {
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                val u = req.url
                if (u.path == "/close") { if (view.canGoBack()) view.goBack() else finish(); return true }
                if (u.host == Uri.parse(Config.SITE_URL).host && u.path?.startsWith("/posters") == true) return false
                try { startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (_: Exception) {}
                return true
            }
        }
        setContentView(web)
        onBack { back() }
        Edge.fit(this)
        web.openSite(Config.SITE_URL + "/posters/?app=1&lang=" + (if (L.en) "en" else "ar"))
    }

    inner class Bridge {
        @JavascriptInterface
        fun send(b64: String, name: String, mime: String) {
            val f = try {
                File(File(cacheDir, "share").apply { mkdirs() }, File(name).name).apply { writeBytes(Base64.decode(b64, Base64.DEFAULT)) }
            } catch (_: Exception) { return }
            runOnUiThread { if (!isFinishing) { if (mime != "application/pdf" || !print(f)) share(f, mime) } }
        }
    }

    private fun share(f: File, mime: String) {
        try {
            val i = Intent(Intent.ACTION_SEND).setType(mime)
                .putExtra(Intent.EXTRA_STREAM, FileProvider.getUriForFile(this, "$packageName.files", f))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(i, L.t("مشاركة", "Share")))
        } catch (_: Exception) {}
    }

    /** Android's print screen (it can also save as PDF). False = this phone can not print. */
    private fun print(f: File): Boolean = try {
        val ad = object : PrintDocumentAdapter() {
            override fun onLayout(old: PrintAttributes?, new: PrintAttributes?, c: CancellationSignal?, cb: LayoutResultCallback, x: Bundle?) {
                if (c?.isCanceled == true) cb.onLayoutCancelled()
                else cb.onLayoutFinished(PrintDocumentInfo.Builder(f.name).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(), old != new)
            }
            override fun onWrite(p: Array<out PageRange>?, out: ParcelFileDescriptor, c: CancellationSignal?, cb: WriteResultCallback) {
                try {
                    f.inputStream().use { i -> FileOutputStream(out.fileDescriptor).use { o -> i.copyTo(o) } }
                    cb.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                } catch (e: Exception) { cb.onWriteFailed(e.message) }
            }
        }
        (getSystemService(Context.PRINT_SERVICE) as PrintManager)
            .print(f.name, ad, PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build()); true
    } catch (_: Exception) { false }

    private fun back() { if (web.canGoBack()) web.goBack() else finish() }
    @Deprecated("Android 15 and older; Android 16 uses onBack") override fun onBackPressed() = back()
    override fun onDestroy() { web.destroy(); super.onDestroy() }
}
