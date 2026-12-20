package com.aqrabmasjid.app

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon

/** App-icon long-press menu, in the app language (not the phone language): 4 items only. */
object AppShortcuts {
    fun update(c: Context) {
        try {
            val sm = c.getSystemService(ShortcutManager::class.java) ?: return
            val items = listOf(
                "next" to L.t("الصلاة القادمة", "Next prayer"),
                "mosque" to L.t("أقرب مسجد", "Nearest mosque"),
                "radio" to L.t("تشغيل الإذاعة", "Play radio"),
                "baqiyat" to L.t("الباقيات الصالحات", "Al-Baqiyat As-Salihat")
            )
            val list = items.mapIndexed { i, (id, label) ->
                ShortcutInfo.Builder(c, id)
                    .setShortLabel(label).setLongLabel(label)
                    .setIcon(Icon.createWithResource(c, R.mipmap.ic_launcher))
                    .setRank(i)
                    .setIntent(Intent(Intent.ACTION_VIEW).setClassName(c.packageName, "com.aqrabmasjid.app.VoiceActivity").putExtra("f", id))
                    .build()
            }
            sm.removeAllDynamicShortcuts()
            sm.dynamicShortcuts = list
        } catch (_: Exception) { }
    }
}
