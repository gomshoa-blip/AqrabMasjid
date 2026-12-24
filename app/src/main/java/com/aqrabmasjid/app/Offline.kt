package com.aqrabmasjid.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.ServiceWorkerClient
import android.webkit.ServiceWorkerController
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * The app without internet.
 * 1) Our web pages (mushaf, adhkar counter, rewards…): a copy is inside the app (assets/site, made from site/ at build).
 *    Used only when there is no internet or the site does not answer, so online users always see the newest page.
 * 2) Mushaf page fonts (about 38 MB): each one is kept on the phone the first time it is used; the user can also
 *    download them all (asked on the main screen, or «التحميلات» in the mushaf).
 */
object Offline {
    private val host = Uri.parse(Config.SITE_URL).host
    private const val CDN = "https://cdn.jsdelivr.net/npm/quran-qcf4@1.1.0/fonts-woff2/"
    private const val CDN2 = "https://unpkg.com/quran-qcf4@1.1.0/fonts-woff2/"
    private val FONT = Regex("^QCF4_[A-Za-z0-9_]{1,30}\\.woff2$")
    val fontNames: List<String> = (1..47).map { "QCF4_Hafs_" + it.toString().padStart(2, '0') + "_W.woff2" } + "QCF4_QBSML.woff2"

    fun own(u: Uri?): Boolean = u?.host != null && u.host == host

    fun online(c: Context): Boolean = try {
        val cm = c.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    } catch (_: Exception) { true }

    /** The site did not answer: use the copy inside the app for one minute. */
    @Volatile private var savedUntil = 0L
    fun useSaved() { savedUntil = System.currentTimeMillis() + 60_000 }
    private fun needSaved(c: Context) = System.currentTimeMillis() < savedUntil || !online(c)

    /** Answer for a page request, or null to get it from the internet. Runs in the background. */
    fun intercept(c: Context, req: WebResourceRequest): WebResourceResponse? {
        if (req.method != "GET") return null
        val url = req.url.toString()
        if (url.startsWith(CDN) || url.startsWith(CDN2)) {
            val f = font(c, url.substringAfterLast('/')) ?: return null
            return try { answer("font/woff2", null, FileInputStream(f)) } catch (_: Exception) { null }
        }
        if (!own(req.url) || !needSaved(c)) return null
        val path = (req.url.path ?: "/").trimStart('/')
        if (path.contains("..")) return null
        val page = path.isEmpty() || path.endsWith("/")
        val name = if (page) path + "index.html" else path
        val data = asset(c, name) ?: (if (page) asset(c, "offline/index.html") else null) ?: return null
        val mime = when (name.substringAfterLast('.')) {
            "html" -> "text/html"; "js" -> "application/javascript"; "json", "webmanifest" -> "application/json"
            "png" -> "image/png"; "woff2" -> "font/woff2"; "svg" -> "image/svg+xml"; else -> "application/octet-stream"
        }
        val text = mime.startsWith("text") || mime.contains("javascript") || mime.contains("json")
        return answer(mime, if (text) "utf-8" else null, ByteArrayInputStream(data))
    }

    private fun answer(mime: String, enc: String?, s: java.io.InputStream) = WebResourceResponse(mime, enc, 200, "OK",
        mapOf("Access-Control-Allow-Origin" to "*", "Cache-Control" to "no-store", "X-Saved-Copy" to "1"), s)

    private fun asset(c: Context, name: String): ByteArray? =
        try { c.assets.open("site/$name").use { it.readBytes() } } catch (_: Exception) { null }

    /** Requests of the site's service worker also pass here (they do not reach the WebView client). */
    private var swReady = false
    fun serviceWorker(c: Context) {
        if (swReady) return
        swReady = true
        val app = c.applicationContext
        try {
            ServiceWorkerController.getInstance().setServiceWorkerClient(object : ServiceWorkerClient() {
                override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? = intercept(app, request)
            })
        } catch (_: Throwable) {}
    }

    // ---------- Mushaf fonts on the phone ----------
    private fun dir(c: Context) = File(c.noBackupFilesDir, "quran_fonts")
    private fun saved(c: Context, name: String) = File(dir(c), name).takeIf { it.isFile && it.length() > 1000 }
    fun have(c: Context) = fontNames.count { saved(c, it) != null }

    /** The font file: from the phone, or downloaded now and kept. Null = not possible. */
    private fun font(c: Context, name: String): File? {
        if (!FONT.matches(name)) return null
        saved(c, name)?.let { return it }
        if (!online(c)) return null
        synchronized(("font:$name").intern()) {
            saved(c, name)?.let { return it }
            dir(c).mkdirs()
            val tmp = File(dir(c), "$name.part")
            for (base in listOf(CDN, CDN2)) {
                try {
                    val con = URL(base + name).openConnection() as HttpURLConnection
                    con.connectTimeout = 10_000; con.readTimeout = 20_000
                    try {
                        if (con.responseCode != 200) continue
                        con.inputStream.use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
                    } finally { con.disconnect() }
                    // A real, complete woff2 file: its header holds its own length
                    val h = ByteArray(12)
                    java.io.DataInputStream(FileInputStream(tmp)).use { it.readFully(h) }
                    val len = java.nio.ByteBuffer.wrap(h).getInt(8).toLong()
                    val out = File(dir(c), name)
                    if (String(h, 0, 4, Charsets.US_ASCII) == "wOF2" && len == tmp.length() && tmp.renameTo(out)) return out
                } catch (_: Exception) {}
                tmp.delete()
            }
            return null
        }
    }

    @Volatile var busy = false; private set
    @Volatile private var stop = false
    @Volatile var failed = 0; private set
    private fun sp(c: Context) = c.getSharedPreferences("offline", Context.MODE_PRIVATE)

    /** Download the whole mushaf. It goes on when the screen changes. */
    @Synchronized fun start(ctx: Context, done: ((Boolean) -> Unit)? = null) {
        if (busy) return
        val c = ctx.applicationContext
        busy = true; stop = false; failed = 0
        sp(c).edit().putBoolean("want", true).apply()
        Thread {
            for (n in fontNames) {
                if (stop || failed >= 4) break
                if (font(c, n) == null) failed++
            }
            busy = false
            val all = have(c) >= fontNames.size
            if (!stop) Handler(Looper.getMainLooper()).post { done?.invoke(all) }
        }.start()
    }
    fun stop(c: Context) { stop = true; sp(c).edit().putBoolean("want", false).apply() }
    fun remove(c: Context) { stop(c); dir(c).listFiles()?.forEach { it.delete() } }

    // ---------- The question on the Quran screen ----------
    /** title, text, download, later, started, done, not complete */
    private val T: Map<String, List<String>> = mapOf(
        "ar" to listOf("القرآن بدون إنترنت", "أوقات الصلاة والقبلة والأذكار تعمل بدون إنترنت. هل تريد تحميل المصحف أيضًا لتقرأه بدون إنترنت؟ الحجم تقريبًا 38 ميجابايت، والأفضل على واي فاي.", "حمّل الآن", "لاحقًا", "جاري تحميل المصحف", "اكتمل تحميل المصحف", "لم يكتمل تحميل المصحف. سنكمله عند فتح التطبيق مرة أخرى."),
        "en" to listOf("Quran without internet", "Prayer times, Qibla and adhkar work without internet. Do you also want to download the mushaf, to read it without internet? About 38 MB, better on Wi-Fi.", "Download now", "Later", "Downloading the mushaf", "The mushaf is saved", "Mushaf download not complete. We will finish it next time you open the app."),
        "ur" to listOf("انٹرنیٹ کے بغیر قرآن", "نماز کے اوقات، قبلہ اور اذکار انٹرنیٹ کے بغیر چلتے ہیں۔ کیا آپ مصحف بھی ڈاؤن لوڈ کرنا چاہتے ہیں؟ تقریباً 38 ایم بی، وائی فائی بہتر ہے۔", "ابھی ڈاؤن لوڈ کریں", "بعد میں", "مصحف ڈاؤن لوڈ ہو رہا ہے", "مصحف محفوظ ہو گیا", "ڈاؤن لوڈ مکمل نہیں ہوا۔ دوبارہ کوشش کریں۔"),
        "id" to listOf("Al-Qur'an tanpa internet", "Waktu salat, kiblat, dan zikir bisa dipakai tanpa internet. Mau mengunduh mushaf juga? Sekitar 38 MB, sebaiknya lewat Wi-Fi.", "Unduh sekarang", "Nanti", "Mengunduh mushaf", "Mushaf tersimpan", "Unduhan belum selesai. Coba lagi."),
        "bn" to listOf("ইন্টারনেট ছাড়া কুরআন", "নামাজের সময়, কিবলা ও জিকির ইন্টারনেট ছাড়াই চলে। মুসহাফও ডাউনলোড করতে চান? প্রায় 38 এমবি, ওয়াই-ফাই ভালো।", "এখন ডাউনলোড", "পরে", "মুসহাফ ডাউনলোড হচ্ছে", "মুসহাফ সংরক্ষিত হয়েছে", "ডাউনলোড শেষ হয়নি। আবার চেষ্টা করুন।"),
        "tr" to listOf("İnternetsiz Kur'an", "Namaz vakitleri, kıble ve zikirler internetsiz çalışır. Mushafı da indirmek ister misiniz? Yaklaşık 38 MB, Wi-Fi önerilir.", "Şimdi indir", "Sonra", "Mushaf indiriliyor", "Mushaf kaydedildi", "İndirme tamamlanmadı. Tekrar deneyin."),
        "fr" to listOf("Coran sans internet", "Les horaires, la Qibla et les adhkar fonctionnent sans internet. Voulez-vous aussi télécharger le mushaf ? Environ 38 Mo, de préférence en Wi-Fi.", "Télécharger", "Plus tard", "Téléchargement du mushaf", "Mushaf enregistré", "Téléchargement incomplet. Réessayez."),
        "it" to listOf("Corano senza internet", "Orari, Qibla e adhkar funzionano senza internet. Vuoi scaricare anche il mushaf? Circa 38 MB, meglio con il Wi-Fi.", "Scarica ora", "Più tardi", "Download del mushaf", "Mushaf salvato", "Download non completato. Riprova."),
        "es" to listOf("Corán sin internet", "Los horarios, la Qibla y los adhkar funcionan sin internet. ¿Quieres descargar también el mushaf? Unos 38 MB, mejor con Wi-Fi.", "Descargar ahora", "Más tarde", "Descargando el mushaf", "Mushaf guardado", "Descarga incompleta. Inténtalo de nuevo."),
        "ru" to listOf("Коран без интернета", "Время намаза, кибла и азкары работают без интернета. Скачать также мусхаф? Около 38 МБ, лучше по Wi-Fi.", "Скачать", "Позже", "Загрузка мусхафа", "Мусхаф сохранён", "Загрузка не завершена. Повторите."),
        "sw" to listOf("Qur'ani bila intaneti", "Nyakati za swala, Kibla na adhkari hufanya kazi bila intaneti. Je, unataka kupakua msahafu pia? Takriban MB 38, ni bora kwa Wi-Fi.", "Pakua sasa", "Baadaye", "Msahafu unapakuliwa", "Msahafu umehifadhiwa", "Upakuaji haujakamilika. Jaribu tena."),
        "fa" to listOf("قرآن بدون اینترنت", "اوقات نماز، قبله و اذکار بدون اینترنت کار می‌کنند. آیا می‌خواهید مصحف را هم دانلود کنید؟ حدود 38 مگابایت، با وای‌فای بهتر است.", "دانلود", "بعداً", "در حال دانلود مصحف", "مصحف ذخیره شد", "دانلود کامل نشد. دوباره امتحان کنید."),
        "ms" to listOf("Al-Quran tanpa internet", "Waktu solat, kiblat dan zikir berfungsi tanpa internet. Mahu muat turun mushaf juga? Kira-kira 38 MB, lebih baik guna Wi-Fi.", "Muat turun", "Kemudian", "Memuat turun mushaf", "Mushaf disimpan", "Muat turun tidak lengkap. Cuba lagi."),
        "ha" to listOf("Alƙur'ani ba tare da intanet ba", "Lokutan salla, Alƙibla da zikiri suna aiki ba tare da intanet ba. Kana so ka sauke mushafi ma? Kusan MB 38, Wi-Fi ya fi.", "Sauke yanzu", "Daga baya", "Ana sauke mushafi", "An ajiye mushafi", "Saukewa bai cika ba. Sake gwadawa."),
        "fil" to listOf("Quran kahit walang internet", "Gumagana ang oras ng dasal, Qibla at dhikr kahit walang internet. Gusto mo bang i-download din ang mushaf? Mga 38 MB, mas mainam sa Wi-Fi.", "I-download", "Mamaya", "Dina-download ang mushaf", "Na-save ang mushaf", "Hindi natapos ang download. Subukan muli.")
    )
    private var asked = false   // once per app start

    /** The Quran screen is open and calm. «Later» = ask again after 3 days, 3 times at most. Never while driving. */
    fun ask(a: Activity) {
        if (asked || busy || !online(a) || LocationHelper.heading() != null) return
        asked = true
        if (have(a) >= fontNames.size) return
        val t = T[L.lang] ?: T.getValue("en")
        val app = a.applicationContext
        val end = { ok: Boolean -> Toast.makeText(app, if (ok) t[5] else t[6], Toast.LENGTH_LONG).show() }
        val p = sp(a)
        if (p.getBoolean("want", false)) { start(app) { if (it) end(true) }; return }   // the download was cut: finish it
        val n = p.getInt("n", 0)
        if (n >= 3 || System.currentTimeMillis() - p.getLong("t", 0L) < 3 * 86_400_000L) return
        AlertDialog.Builder(a).setTitle(t[0]).setMessage(t[1])
            .setPositiveButton(t[2]) { _, _ -> Toast.makeText(app, t[4], Toast.LENGTH_SHORT).show(); start(app, end); Ga.ev(app, "main", "offline_quran", "yes") }
            .setNegativeButton(t[3]) { d, _ -> d.cancel() }
            .setOnCancelListener { p.edit().putInt("n", n + 1).putLong("t", System.currentTimeMillis()).apply() }
            .show()
    }
}

/** The mushaf page («التحميلات») asks the phone to save or delete the mushaf fonts. */
class OfflineBridge(private val c: Context) {
    @JavascriptInterface fun status(): String =
        "{\"have\":${Offline.have(c)},\"total\":${Offline.fontNames.size},\"busy\":${Offline.busy},\"failed\":${Offline.failed}}"
    @JavascriptInterface fun start() = Offline.start(c)
    @JavascriptInterface fun stop() = Offline.stop(c)
    @JavascriptInterface fun remove() = Offline.remove(c)
}

/** WebView client for our site pages: with no internet, or when the site does not answer in 12 seconds, opens the copy inside the app. */
open class OfflineClient(private val c: Context) : WebViewClient() {
    private val h = Handler(Looper.getMainLooper())
    private var lastTry = 0L
    init { Offline.serviceWorker(c) }

    fun open(web: WebView, url: String) {
        h.removeCallbacksAndMessages(null)
        h.postDelayed({ saved(web, url) }, 12_000)
        web.loadUrl(url)
    }

    private fun saved(web: WebView, url: String) {
        val now = System.currentTimeMillis()
        if (now - lastTry < 5000 || (c as? Activity)?.isDestroyed == true) return
        lastTry = now
        h.removeCallbacksAndMessages(null)
        Offline.useSaved()
        h.post { try { web.stopLoading(); web.loadUrl(url) } catch (_: Exception) {} }
    }

    override fun shouldInterceptRequest(view: WebView, req: WebResourceRequest): WebResourceResponse? = Offline.intercept(c, req)

    override fun onPageCommitVisible(view: WebView, url: String?) { h.removeCallbacksAndMessages(null) }

    override fun onReceivedError(view: WebView, req: WebResourceRequest, error: WebResourceError) {
        if (req.isForMainFrame && Offline.own(req.url)) saved(view, req.url.toString())
    }
}

/** Open one of our site pages (see [OfflineClient]). */
fun WebView.openSite(url: String) {
    val k = webViewClient
    if (k is OfflineClient) k.open(this, url) else loadUrl(url)
}
