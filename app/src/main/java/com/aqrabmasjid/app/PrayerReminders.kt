package com.aqrabmasjid.app

/** Ayah of each prayer. The hadith list left the alert after the adhan on 25 Dec 2026: it now has the dua for entering the mosque. */
object PrayerReminders {
    /** Fixed ayah for each prayer, shown on the main screen. */
    fun ayah(p: Prayer): String = when (p) {
        Prayer.FAJR -> "﴿إِنَّ قُرْآنَ الْفَجْرِ كَانَ مَشْهُودًا﴾"
        Prayer.DHUHR -> "﴿رِجَالٌ لَا تُلْهِيهِمْ تِجَارَةٌ وَلَا بَيْعٌ عَنْ ذِكْرِ اللَّهِ وَإِقَامِ الصَّلَاةِ﴾"
        Prayer.ASR -> "﴿أَقِمِ الصَّلَاةَ لِدُلُوكِ الشَّمْسِ إِلَىٰ غَسَقِ اللَّيْلِ﴾"
        Prayer.MAGHRIB -> "﴿رَبِّ اجْعَلْنِي مُقِيمَ الصَّلَاةِ وَمِن ذُرِّيَّتِي﴾"
        Prayer.ISHA -> "﴿وَأَقِمِ الصَّلَاةَ طَرَفَيِ النَّهَارِ وَزُلَفًا مِّنَ اللَّيْلِ﴾"
    }
}
