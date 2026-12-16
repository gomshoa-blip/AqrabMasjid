package com.aqrabmasjid.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * Qibla with augmented reality: the camera shows what is in front of you,
 * and a Kaaba marker appears where the Qibla is. Off screen, an arrow shows which way to turn.
 * Without the camera it still works as a compass on a dark background.
 *
 * Location: only from the phone, or picked by the user on the map. Never a default city.
 * When something is wrong, a clear message tells the user what to do, with a button.
 */
class QiblaActivity : ComponentActivity(), SensorEventListener {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(Look.wrap(base))   // day / night choice
    }


    private lateinit var preview: PreviewView
    private lateinit var overlay: Overlay
    private lateinit var card: LinearLayout
    private lateinit var cardTitle: TextView
    private lateinit var cardBody: TextView
    private lateinit var cardBtn1: Button
    private lateinit var cardBtn2: Button
    private lateinit var sensors: SensorManager
    private val main = Handler(Looper.getMainLooper())

    private var qibla: Float? = null   // bearing from the user to the Kaaba (degrees from true north)
    private var heading = 0f           // where the camera points (degrees from true north)
    private var hasHeading = false
    private var smooth = Float.NaN
    private var wasAligned = false
    private var declination = 0f       // magnetic north -> true north
    private var locating = false
    private var cameraOn = false
    private var cameraAsked = false
    private var compassMode = 0        // 1 rotation vector, 2 geomagnetic rotation vector, 3 accelerometer + magnetic
    private var hasGyro = false        // turning sensor without north (used with GPS)
    private var magSeen = 0            // compass readings received
    private var magGood = 0            // compass readings that look real (not zero)

    // Without a compass: direction from GPS while walking or driving
    private var walk = false
    private var walkAnchor: Location? = null
    private var gyroAz = Float.NaN     // direction from the turning sensor (no north)
    private var gyroOff = Float.NaN    // GPS direction minus turning-sensor direction
    private lateinit var walkBtn: TextView

    // Messages, most important first
    private enum class Msg { NO_SENSOR, NO_LOCATION, NO_COMPASS, GPS_OFF, ALT, CAMERA_DENIED }
    private var shown: Msg? = null
    private val dismissed = mutableSetOf<Msg>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        L.init(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        sensors = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val d = resources.displayMetrics.density

        val root = FrameLayout(this)
        root.setBackgroundColor(Color.parseColor("#0B100D"))
        root.layoutDirection = if (L.rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        preview = PreviewView(this).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            // TextureView mode: works on more phones (some Honor / Huawei show black with SurfaceView)
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
        root.addView(preview, FrameLayout.LayoutParams(-1, -1))
        overlay = Overlay(this)
        root.addView(overlay, FrameLayout.LayoutParams(-1, -1))

        // Close button: top right in every language (tapping the screen no longer closes it by mistake)
        val close = pill("", 18f).apply { setCompoundDrawablesRelative(XIcon.get(context, android.graphics.Color.WHITE, (26 * d).toInt()), null, null, null) }
        close.setOnClickListener { finish() }
        root.addView(close, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.RIGHT).apply {
            setMargins((12 * d).toInt(), (24 * d).toInt(), (12 * d).toInt(), 0)
        })
        // Change location (map)
        val loc = pill(L.t("📍 تغيير الموقع", "📍 Change location"), 13f)
        loc.setOnClickListener { openMap() }
        root.addView(loc, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.LEFT).apply {
            setMargins((12 * d).toInt(), (24 * d).toInt(), (12 * d).toInt(), 0)
        })

        // Other ways, always visible: map, or walking / driving (GPS)
        val alt = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val mapBtn = pill(L.t("🗺️ على الخريطة", "🗺️ On the map"), 13f)
        mapBtn.setOnClickListener { openQiblaMap() }
        walkBtn = pill(L.t("🚶 بالمشي أو السيارة", "🚶 Walk or drive"), 13f)
        walkBtn.setOnClickListener { if (walk) stopWalk() else startWalk() }
        alt.addView(mapBtn)
        alt.addView(walkBtn, LinearLayout.LayoutParams(-2, -2).apply { marginStart = (8 * d).toInt() })
        root.addView(alt, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply { topMargin = (138 * d).toInt() })

        root.addView(buildCard(d), FrameLayout.LayoutParams(-1, -2, Gravity.CENTER).apply {
            setMargins((24 * d).toInt(), 0, (24 * d).toInt(), 0)
        })
        setContentView(root)
        Edge.fit(this)

        // A compass needs the magnetic sensor. Some screens (car screens like Axiom, some tablets)
        // have a rotation sensor without it: it turns, but does not know north. Do not trust it.
        val hasMagSensor = sensors.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD) != null
        compassMode = when {
            !hasMagSensor -> 0
            sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) != null -> 1
            sensors.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR) != null -> 2
            sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null -> 3
            else -> 0
        }
        hasGyro = sensors.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) != null

        Prefs.location(this)?.let { (lat, lng) -> setLocation(lat, lng) }

        // Ask for what we need, once
        val need = mutableListOf<String>()
        if (!granted(Manifest.permission.CAMERA)) need.add(Manifest.permission.CAMERA)
        if (!LocationHelper.hasPermission(this)) {
            need.add(Manifest.permission.ACCESS_FINE_LOCATION); need.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        if (need.isNotEmpty()) requestPermissions(need.toTypedArray(), 7)
        else { cameraAsked = true; startCamera(); locate() }
    }

    // The newer permission API needs a Fragment library upgrade (release lint check), so keep the classic one
    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 9) { if (granted(Manifest.permission.ACCESS_FINE_LOCATION)) startWalk() else show(Msg.GPS_OFF); return }
        cameraAsked = true
        if (granted(Manifest.permission.CAMERA)) startCamera() else show(Msg.CAMERA_DENIED)
        locate()
    }

    override fun onResume() {
        super.onResume()
        // Coming back from the map or from Settings
        Prefs.location(this)?.let { (lat, lng) -> setLocation(lat, lng) }
        if (cameraAsked && !cameraOn && granted(Manifest.permission.CAMERA)) { startCamera(); hide(Msg.CAMERA_DENIED) }
        if (walk) startWalk() else startCompass()
    }

    override fun onPause() {
        super.onPause()
        sensors.unregisterListener(this)
        stopGps()
        main.removeCallbacksAndMessages(null)
    }

    private fun granted(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    // ----- Location -----
    private fun setLocation(lat: Double, lng: Double) {
        qibla = bearingToKaaba(lat, lng)
        // The compass points to magnetic north, the Qibla bearing is from true north
        declination = android.hardware.GeomagneticField(lat.toFloat(), lng.toFloat(), 0f, System.currentTimeMillis()).declination
        hide(Msg.NO_LOCATION)
        overlay.invalidate()
    }

    private fun locate() {
        if (!LocationHelper.hasPermission(this)) {
            if (qibla == null) show(Msg.NO_LOCATION)
            return
        }
        locating = true
        overlay.invalidate()
        LocationHelper.get(this) { loc ->
            locating = false
            if (isFinishing) return@get
            if (loc != null) setLocation(loc.first, loc.second)
            else if (qibla == null) show(Msg.NO_LOCATION)
            overlay.invalidate()
        }
    }

    private fun openMap() = startActivity(MapPickActivity.intent(this))

    private fun openQiblaMap() = startActivity(QiblaMapActivity.intent(this))

    // ----- Camera (CameraX) -----
    private fun startCamera() {
        if (cameraOn || !granted(Manifest.permission.CAMERA)) return
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val provider = future.get()
                val pv = Preview.Builder().build()
                pv.setSurfaceProvider(preview.surfaceProvider)
                provider.unbindAll()
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, pv)
                cameraOn = true
                overlay.noCamera = false
                preview.post { overlay.fov = visibleFov() }
            } catch (_: Exception) {
                cameraOn = false
                overlay.noCamera = true
            }
            overlay.invalidate()
        }, ContextCompat.getMainExecutor(this))
    }

    /** How many degrees of the world fit across the screen (phone upright, preview cropped to fill). */
    private fun visibleFov(): Float {
        try {
            val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
            for (id in cm.cameraIdList) {
                val ch = cm.getCameraCharacteristics(id)
                if (ch.get(CameraCharacteristics.LENS_FACING) != CameraCharacteristics.LENS_FACING_BACK) continue
                val size = ch.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE) ?: break
                val f = ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: break
                // Upright phone: screen width follows the short side of the sensor
                val half = atan(minOf(size.width, size.height) / (2f * f))
                // The 4:3 picture is cropped to fill a tall screen
                val r = overlay.width.toFloat() / overlay.height.coerceAtLeast(1)
                val crop = if (r < 0.75f) r / 0.75f else 1f
                val deg = Math.toDegrees(2.0 * atan(tan(half.toDouble()) * crop)).toFloat()
                return deg.takeIf { it in 15f..100f } ?: 45f
            }
        } catch (_: Exception) {}
        return 45f
    }

    // ----- Compass -----
    private val rot = FloatArray(9)
    private val remap = FloatArray(9)
    private val ori = FloatArray(3)
    private val grav = FloatArray(3)
    private val mag = FloatArray(3)
    private var hasGrav = false
    private var hasMag = false

    private fun startCompass() {
        sensors.unregisterListener(this)
        hasHeading = false
        magSeen = 0; magGood = 0
        when (compassMode) {
            0 -> { show(Msg.NO_SENSOR); return }
            1 -> sensors.registerListener(this, sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR), SensorManager.SENSOR_DELAY_GAME)
            2 -> sensors.registerListener(this, sensors.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR), SensorManager.SENSOR_DELAY_GAME)
            3 -> {
                sensors.registerListener(this, sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER), SensorManager.SENSOR_DELAY_GAME)
                sensors.registerListener(this, sensors.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD), SensorManager.SENSOR_DELAY_GAME)
            }
        }
        // Also watch the magnetic sensor itself, to find a dead one (sends nothing, or only zeros)
        if (compassMode == 1 || compassMode == 2)
            sensors.registerListener(this, sensors.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD), SensorManager.SENSOR_DELAY_UI)
        // Check after 5 seconds and tell the user what to do
        main.removeCallbacksAndMessages(null)
        main.postDelayed({
            if (walk) return@postDelayed
            when {
                magSeen > 0 && magGood == 0 -> { sensors.unregisterListener(this); hasHeading = false; overlay.invalidate(); show(Msg.NO_SENSOR) }
                !hasHeading -> show(Msg.NO_COMPASS)
            }
        }, 5000)
    }

    // ----- Walking or driving: direction from GPS -----
    private var lm: LocationManager? = null
    private val gpsListener = object : LocationListener {
        override fun onLocationChanged(loc: Location) = onGps(loc)
        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) { if (walk) show(Msg.GPS_OFF) }
    }

    private fun startWalk() {
        if (!granted(Manifest.permission.ACCESS_FINE_LOCATION)) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 9)
            return
        }
        val m = lm ?: (getSystemService(Context.LOCATION_SERVICE) as LocationManager).also { lm = it }
        if (!m.isProviderEnabled(LocationManager.GPS_PROVIDER)) { show(Msg.GPS_OFF); return }
        walk = true
        walkBtn.text = if (compassMode != 0) L.t("🧭 رجوع للبوصلة", "🧭 Back to compass") else L.t("🚶 بالمشي أو السيارة ✓", "🚶 Walk or drive ✓")
        main.removeCallbacksAndMessages(null)
        sensors.unregisterListener(this)
        hasHeading = false; smooth = Float.NaN; walkAnchor = null; gyroAz = Float.NaN; gyroOff = Float.NaN
        listOf(Msg.NO_SENSOR, Msg.NO_COMPASS, Msg.ALT, Msg.GPS_OFF).forEach { hide(it) }
        if (hasGyro) sensors.registerListener(this, sensors.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR), SensorManager.SENSOR_DELAY_GAME)
        try {
            m.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, gpsListener, Looper.getMainLooper())
        } catch (_: SecurityException) { show(Msg.GPS_OFF) }
        overlay.invalidate()
    }

    private fun stopGps() { try { lm?.removeUpdates(gpsListener) } catch (_: Exception) {} }

    private fun stopWalk() {
        walk = false
        stopGps()
        walkBtn.text = L.t("🚶 بالمشي أو السيارة", "🚶 Walk or drive")
        startCompass()
        overlay.invalidate()
    }

    private fun onGps(loc: Location) {
        if (!walk) return
        qibla = bearingToKaaba(loc.latitude, loc.longitude)
        var course = Float.NaN
        val a = walkAnchor
        when {
            // Driving or fast walking: the GPS gives the direction of travel
            loc.hasBearing() && loc.hasSpeed() && loc.speed > 1.2f -> course = loc.bearing
            a == null || (loc.accuracy < 30f && a.accuracy >= 30f) -> walkAnchor = loc
            // Walking: direction between two points at least 12 m apart
            loc.accuracy <= 30f && a.distanceTo(loc) >= 12f -> { course = a.bearingTo(loc); walkAnchor = loc }
        }
        if (course.isNaN()) { overlay.invalidate(); return }
        course = (course + 360f) % 360f
        // The turning sensor keeps the direction after the user stops and turns
        if (!gyroAz.isNaN()) gyroOff = course - gyroAz
        smooth = course
        setHeading(course)
    }

    private fun setHeading(h: Float) {
        heading = h
        if (!hasHeading) { hasHeading = true; hide(Msg.NO_COMPASS) }
        val q = qibla ?: run { overlay.invalidate(); return }
        val diff = ((q - heading + 540f) % 360f) - 180f   // -180..180, + means turn right
        overlay.diff = diff
        overlay.invalidate()
        val aligned = abs(diff) < 4f
        if (aligned && !wasAligned) buzz()
        wasAligned = aligned
    }

    override fun onSensorChanged(e: SensorEvent) {
        if (e.sensor.type == Sensor.TYPE_GAME_ROTATION_VECTOR) {
            // Walking / driving mode: turning sensor plus the GPS direction
            SensorManager.getRotationMatrixFromVector(rot, e.values)
            gyroAz = headingOf(rot)
            if (!walk || gyroOff.isNaN()) return
            val az = (gyroAz + gyroOff + 720f) % 360f
            smooth = if (smooth.isNaN()) az else {
                val dd = ((az - smooth + 540f) % 360f) - 180f
                (smooth + dd * 0.2f + 360f) % 360f
            }
            setHeading(smooth)
            return
        }
        if (walk) return
        when (e.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR, Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR ->
                SensorManager.getRotationMatrixFromVector(rot, e.values)
            Sensor.TYPE_ACCELEROMETER -> {
                for (i in 0..2) grav[i] = if (hasGrav) grav[i] * 0.8f + e.values[i] * 0.2f else e.values[i]
                hasGrav = true
                if (!hasMag || !SensorManager.getRotationMatrix(rot, null, grav, mag)) return
            }
            Sensor.TYPE_MAGNETIC_FIELD -> {
                magSeen++
                if (abs(e.values[0]) + abs(e.values[1]) + abs(e.values[2]) > 5f) magGood++
                System.arraycopy(e.values, 0, mag, 0, 3); hasMag = true
                return
            }
            else -> return
        }
        // Works flat, tilted or upright (old upright-only remap was wrong when the phone lies flat)
        var az = headingOf(rot) + declination
        az = (az + 720f) % 360f
        // Smooth the reading so the marker does not shake
        smooth = if (smooth.isNaN()) az else {
            val dd = ((az - smooth + 540f) % 360f) - 180f
            (smooth + dd * 0.15f + 360f) % 360f
        }
        setHeading(smooth)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        overlay.lowAccuracy = accuracy <= SensorManager.SENSOR_STATUS_ACCURACY_LOW
    }

    private fun buzz() {
        try {
            val v = getSystemService(Vibrator::class.java) ?: return
            if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(60, VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (_: Exception) {}
    }

    // Direction the phone points to, from north. Uses the top edge (Y) when flat and the
    // camera (-Z) when upright; Y - Z covers every tilt with no jump.
    private fun headingOf(r: FloatArray): Float {
        val east = r[1] - r[2]
        val north = r[4] - r[5]
        return ((Math.toDegrees(atan2(east.toDouble(), north.toDouble())) + 360.0) % 360.0).toFloat()
    }

    private fun bearingToKaaba(lat: Double, lng: Double): Float {
        val kLat = Math.toRadians(21.422487); val kLng = Math.toRadians(39.826206)
        val p = Math.toRadians(lat); val dL = kLng - Math.toRadians(lng)
        val y = sin(dL); val x = cos(p) * tan(kLat) - sin(p) * cos(dL)
        return ((Math.toDegrees(atan2(y, x)) + 360.0) % 360.0).toFloat()
    }

    // ----- Clear messages -----
    private fun show(m: Msg) {
        if (m in dismissed) return
        val cur = shown
        if (cur != null && cur.ordinal < m.ordinal) return   // a more important message is open
        shown = m
        val qText = qibla?.let { L.t("اتجاه القبلة ${it.toInt()}° من الشمال.", "The Qibla is ${it.toInt()}° from north.") } ?: ""
        when (m) {
            Msg.NO_SENSOR, Msg.ALT -> set(
                if (m == Msg.ALT) L.t("طرق أخرى لمعرفة القبلة", "Other ways to find the Qibla")
                else L.t("جهازك بدون بوصلة", "This device has no compass"),
                (if (m == Msg.ALT) "" else L.t("مثل بعض شاشات السيارة والأجهزة اللوحية. ", "Like some car screens and tablets. ")) +
                    L.t("اختر طريقة أخرى:\n🚶 امشِ أو سُق للأمام، ونعرف اتجاهك من GPS.\n🗺️ أو شاهد خط القبلة على الخريطة. $qText",
                        "Choose another way:\n🚶 Walk or drive forward, and GPS finds your direction.\n🗺️ Or see the Qibla line on the map. $qText"),
                L.t("🚶 بالمشي أو السيارة", "🚶 Walk or drive") to { hide(m); startWalk() },
                L.t("🗺️ القبلة على الخريطة", "🗺️ Qibla on the map") to { hide(m); openQiblaMap() })
            Msg.GPS_OFF -> set(
                L.t("شغّل الموقع (GPS)", "Turn on location (GPS)"),
                L.t("نحتاج GPS لنعرف اتجاهك من حركتك.", "We need GPS to find your direction from your movement."),
                L.t("فتح الإعدادات", "Open Settings") to { hide(m); openLocationSettings() },
                L.t("🗺️ القبلة على الخريطة", "🗺️ Qibla on the map") to { hide(m); openQiblaMap() })
            Msg.NO_LOCATION -> set(
                L.t("لم نعرف موقعك", "We could not find your location"),
                L.t("نحتاج موقعك لنحدد اتجاه القبلة بدقة.\nتأكد أن الموقع (GPS) شغّال واضغط «حاول مرة ثانية»، أو حدد موقعك على الخريطة.",
                    "We need your location for an exact Qibla.\nTurn on location (GPS) and tap “Try again”, or choose your location on the map."),
                L.t("حاول مرة ثانية", "Try again") to { hide(m); retryLocation() },
                L.t("📍 حدد موقعك على الخريطة", "📍 Choose on the map") to { hide(m); openMap() })
            Msg.NO_COMPASS -> set(
                L.t("البوصلة لا تستجيب", "The compass is not responding"),
                L.t("حرّك الجوال على شكل رقم 8، وابتعد عن الحديد والمغناطيس.", "Move the phone in a figure 8, away from metal and magnets."),
                L.t("حاول مرة ثانية", "Try again") to { hide(m); startCompass() },
                L.t("طرق أخرى (خريطة أو مشي)", "Other ways (map or walk)") to { hide(m); show(Msg.ALT) })
            Msg.CAMERA_DENIED -> set(
                L.t("الكاميرا متوقفة", "The camera is off"),
                L.t("القبلة تعمل كبوصلة فقط.\nلتشغيل الكاميرا: الإعدادات ← الأذونات ← الكاميرا ← سماح.",
                    "The Qibla works as a compass only.\nTo turn on the camera: Settings ← Permissions ← Camera ← Allow."),
                L.t("فتح الإعدادات", "Open Settings") to { hide(m); openAppSettings() },
                L.t("متابعة بدون كاميرا", "Continue without camera") to { dismiss(m) })
        }
        card.visibility = View.VISIBLE
    }

    private fun set(title: String, body: String, b1: Pair<String, () -> Unit>, b2: Pair<String, () -> Unit>?) {
        cardTitle.text = title
        cardBody.text = body
        cardBtn1.text = b1.first; cardBtn1.setOnClickListener { b1.second() }
        if (b2 != null) { cardBtn2.text = b2.first; cardBtn2.setOnClickListener { b2.second() }; cardBtn2.visibility = View.VISIBLE }
        else cardBtn2.visibility = View.GONE
    }

    private fun hide(m: Msg) {
        if (shown == m) { shown = null; card.visibility = View.GONE }
    }

    private fun dismiss(m: Msg) { dismissed.add(m); hide(m) }

    private fun retryLocation() {
        if (LocationHelper.hasPermission(this)) locate()
        else requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 8)
    }

    private fun openLocationSettings() {
        try { startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) } catch (_: Exception) {}
    }

    private fun openAppSettings() {
        try { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) } catch (_: Exception) {}
    }

    // ----- Views -----
    private fun pill(text: String, size: Float): TextView {
        val d = resources.displayMetrics.density
        return TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            setPadding((14 * d).toInt(), (8 * d).toInt(), (14 * d).toInt(), (8 * d).toInt())
            background = GradientDrawable().apply { cornerRadius = 999f; setColor(Color.parseColor("#80000000")) }
        }
    }

    private fun buildCard(d: Float): View {
        card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding((20 * d).toInt(), (20 * d).toInt(), (20 * d).toInt(), (20 * d).toInt())
            background = GradientDrawable().apply {
                cornerRadius = 18 * d
                setColor(Color.parseColor("#F2122019"))
                setStroke((1 * d).toInt(), Color.parseColor("#80F6D46B"))
            }
            visibility = View.GONE
            isClickable = true   // taps on the card do not reach the screen behind
        }
        cardTitle = TextView(this).apply {
            textSize = 20f; setTextColor(Color.parseColor("#F6D46B")); setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER
        }
        cardBody = TextView(this).apply {
            textSize = 16f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; setLineSpacing(0f, 1.3f)
            setPadding(0, (8 * d).toInt(), 0, (14 * d).toInt())
        }
        cardBtn1 = button(d, gold = true)
        cardBtn2 = button(d, gold = false)
        card.addView(cardTitle)
        card.addView(cardBody)
        card.addView(cardBtn1, LinearLayout.LayoutParams(-1, (50 * d).toInt()))
        card.addView(cardBtn2, LinearLayout.LayoutParams(-1, (50 * d).toInt()).apply { topMargin = (8 * d).toInt() })
        return card
    }

    private fun button(d: Float, gold: Boolean) = Button(this).apply {
        isAllCaps = false
        textSize = 16f
        setTypeface(null, Typeface.BOLD)
        setTextColor(if (gold) Color.parseColor("#1B1606") else Color.WHITE)
        background = GradientDrawable().apply {
            cornerRadius = 12 * d
            setColor(Color.parseColor(if (gold) "#D9AE3A" else "#33FFFFFF"))
        }
        stateListAnimator = null
    }

    /** Draws the Kaaba marker (or a turn arrow), the angle, and short help text. */
    private inner class Overlay(c: Context) : View(c) {
        var diff = 0f
        var fov = 45f
        var noCamera = false
        var lowAccuracy = false
        private val d = resources.displayMetrics.density
        private val gold = Color.parseColor("#F6D46B")
        private val green = Color.parseColor("#2ECC8A")
        private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
        private val shade = Paint().apply { color = Color.parseColor("#66000000") }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            if (cameraOn) fov = visibleFov()
        }

        override fun onDraw(cv: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            val cx = w / 2; val cy = h * 0.45f
            val q = qibla
            val ready = q != null && hasHeading
            val aligned = ready && abs(diff) < 4f
            val col = if (aligned) green else gold

            // Top and bottom bars for readable text over the camera
            cv.drawRect(0f, 0f, w, 130 * d, shade)
            cv.drawRect(0f, h - 170 * d, w, h, shade)
            text.color = Color.WHITE
            text.textSize = 22 * d
            cv.drawText(L.t("القبلة", "Qibla"), cx, 92 * d, text)
            text.textSize = 14 * d
            cv.drawText(L.t("امسك الجوال واقفًا وأدر جسمك", "Hold the phone upright and turn"), cx, 118 * d, text)

            // Center guide line
            stroke.color = Color.parseColor("#99FFFFFF"); stroke.strokeWidth = 2 * d
            cv.drawLine(cx, cy - 120 * d, cx, cy + 120 * d, stroke)

            if (ready) {
                val half = fov / 2f
                if (abs(diff) < half) {
                    // Kaaba marker: placed where the Qibla is inside the camera view
                    val x = cx + (tan(Math.toRadians(diff.toDouble())) / tan(Math.toRadians(half.toDouble()))).toFloat() * (w / 2f)
                    drawKaaba(cv, x, cy, if (aligned) 64 * d else 52 * d, col)
                } else {
                    // Off screen: big arrow to the side you need to turn
                    drawArrow(cv, if (diff > 0) w - 60 * d else 60 * d, cy, diff > 0, gold)
                }
            }

            // Bottom: status and angle
            text.textSize = 26 * d
            text.color = col
            val msg = when {
                q == null && locating -> L.t("جاري تحديد موقعك…", "Finding your location…")
                q == null -> L.t("حدد موقعك أولًا", "Choose your location first")
                walk && !hasHeading -> L.t("امشِ للأمام 15 خطوة والجوال أمامك", "Walk forward 15 steps, phone in front")
                compassMode == 0 && !walk -> L.t("جهازك بدون بوصلة", "This device has no compass")
                !hasHeading -> L.t("جاري قراءة البوصلة…", "Reading the compass…")
                aligned -> L.t("أنت باتجاه القبلة ✓", "You are facing the Qibla ✓")
                diff > 0 -> L.t("استدر يمينًا", "Turn right") + if (walk) " ${abs(diff).toInt()}°" else ""
                else -> L.t("استدر يسارًا", "Turn left") + if (walk) " ${abs(diff).toInt()}°" else ""
            }
            cv.drawText(msg, cx, h - 110 * d, text)
            text.color = Color.WHITE
            text.textSize = 15 * d
            if (q != null) cv.drawText(L.t("اتجاه القبلة ${q.toInt()}° من الشمال", "Qibla ${q.toInt()}° from north"), cx, h - 76 * d, text)
            text.textSize = 13 * d
            val tip = when {
                walk && gyroOff.isNaN() && hasHeading -> L.t("من GPS: توقف ثم استدر بالدرجات المكتوبة", "From GPS: stop, then turn by the degrees shown")
                walk -> L.t("نعرف اتجاهك من حركتك (GPS)", "Your direction comes from your movement (GPS)")
                lowAccuracy && !walk -> L.t("حرّك الجوال على شكل 8 لمعايرة البوصلة", "Move the phone in a figure 8 to calibrate")
                noCamera -> L.t("الكاميرا غير متاحة — يعمل كبوصلة", "Camera off — working as a compass")
                else -> L.t("ابتعد عن المعادن والمغناطيس", "Keep away from metal and magnets")
            }
            if (lowAccuracy) text.color = gold
            cv.drawText(tip, cx, h - 46 * d, text)
        }

        private fun drawKaaba(cv: Canvas, x: Float, y: Float, s: Float, col: Int) {
            // Glow ring
            stroke.color = col; stroke.strokeWidth = 4 * d
            cv.drawCircle(x, y, s * 1.05f, stroke)
            // Kaaba: black cube with gold band
            fill.color = Color.parseColor("#111111")
            cv.drawRoundRect(x - s * 0.55f, y - s * 0.55f, x + s * 0.55f, y + s * 0.55f, 6 * d, 6 * d, fill)
            fill.color = Color.parseColor("#D4AF37")
            cv.drawRect(x - s * 0.55f, y - s * 0.28f, x + s * 0.55f, y - s * 0.16f, fill)
            cv.drawRect(x - s * 0.12f, y + s * 0.05f, x + s * 0.1f, y + s * 0.55f, fill)
        }

        private fun drawArrow(cv: Canvas, x: Float, y: Float, right: Boolean, col: Int) {
            val s = 46 * d
            val p = Path()
            if (right) { p.moveTo(x + s * 0.6f, y); p.lineTo(x - s * 0.4f, y - s * 0.7f); p.lineTo(x - s * 0.4f, y + s * 0.7f) }
            else { p.moveTo(x - s * 0.6f, y); p.lineTo(x + s * 0.4f, y - s * 0.7f); p.lineTo(x + s * 0.4f, y + s * 0.7f) }
            p.close()
            fill.color = col
            cv.drawPath(p, fill)
        }
    }
}
