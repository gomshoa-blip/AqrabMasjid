package com.aqrabmasjid.app.car
import androidx.car.app.HandshakeInfo
import androidx.car.app.model.*
import androidx.car.app.testing.TestCarContext
import androidx.test.core.app.ApplicationProvider
import com.aqrabmasjid.app.Mosque
import com.aqrabmasjid.app.Prefs
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class CarScreensTest {
    private fun ctx(level: Int) = TestCarContext.createCarContext(ApplicationProvider.getApplicationContext()).apply {
        val cm = org.mockito.Mockito.mock(androidx.car.app.constraints.ConstraintManager::class.java)
        org.mockito.Mockito.`when`(cm.getContentLimit(org.mockito.Mockito.anyInt())).thenReturn(6)
        overrideCarService(androidx.car.app.constraints.ConstraintManager::class.java, cm)
        updateHandshakeInfo(HandshakeInfo("host", level))
    }
    private fun set(o: Any, f: String, v: Any?) = o.javaClass.getDeclaredField(f).apply { isAccessible = true }.set(o, v)

    @Test fun mosques() {
        for (level in 1..7) for (perm in listOf(false, true)) {
            val c = ctx(level)
            if (perm) Shadows.shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>())
                .grantPermissions(android.Manifest.permission.ACCESS_FINE_LOCATION)
            Prefs.saveLocation(c, 24.62, 46.55)
            val s = MosqueListScreen(c, true)
            set(s, "loading", true)
            val load = s.onGetTemplate() as PlaceListMapTemplate
            assertTrue(load.isLoading); assertNotNull(load.anchor)
            set(s, "loading", false)
            set(s, "mosques", (1..8).map { Mosque("مسجد", 24.62 + it / 100.0, 46.55, if (it == 1) 0.5995 else it.toDouble(), kind = "jami") })
            val t = s.onGetTemplate() as PlaceListMapTemplate
            println("level $level perm $perm rows " + t.itemList!!.items.map { (it as Row).title.toString() + "|" + it.texts })
            assertNull(t.anchor)
            set(s, "mosques", null); set(s, "error", "x"); s.onGetTemplate()
        }
    }
    @Test fun radio() {
        for (level in 1..7) {
            val t = RadioScreen(ctx(level)).onGetTemplate() as ListTemplate
            println("level $level radio " + t.singleList!!.items.map { (it as Row).title.toString() + "|" + it.texts })
        }
    }
    @Test fun names() {
        var out: List<Mosque>? = null
        CarNames.addStreets(ApplicationProvider.getApplicationContext(), listOf(Mosque("مسجد", 1.0, 1.0, 1.0), Mosque("جامع", 1.0, 1.0, 1.0))) { out = it }
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(5))
        assertEquals(2, out!!.size); println(out!!.map { it.name })
    }
}
