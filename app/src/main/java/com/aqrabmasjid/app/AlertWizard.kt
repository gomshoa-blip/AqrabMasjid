package com.aqrabmasjid.app

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams as LP
import android.widget.ScrollView
import android.widget.TextView
import com.aqrabmasjid.app.Prefs.Sec

/**
 * «مساعد التنبيهات» (1 Jan 2027): one short question at a time instead of the long alerts page (same as the website).
 * First open: after the welcome card. Later: from the alerts page and from Settings. Nothing is saved until the last step.
 * [main] turns the main alerts switch on or off; [saved] draws the alerts page again; [end] runs when it closes (true = open all alert settings).
 */
class AlertWizard(private val a: Activity, private val first: Boolean, private val main: (Boolean) -> Unit,
                  private val saved: () -> Unit, private val end: (full: Boolean) -> Unit) {
    private val all = Prayer.values().toList()
    private val moreKinds = listOf(Sec.ADHAN, Sec.AFTER, Sec.IQAMA, Sec.OUT)
    private var step = 1
    private var on = true
    // Start from what the user has now
    private var min = all.firstOrNull { Prefs.alOn(a, Sec.PRE, it) }?.let { Prefs.alMin(a, Sec.PRE, it) } ?: 0
    private val prayers = all.filter { p -> Sec.values().any { Prefs.alOn(a, it, p) } }.ifEmpty { all }.toMutableSet()
    private val more = moreKinds.filter { s -> all.any { Prefs.alOn(a, s, it) } }.toMutableSet()

    private fun dp(v: Int) = (v * a.resources.displayMetrics.density).toInt()
    private val green = Color.parseColor("#0F6B4F"); private val dark = Color.parseColor("#0B3D2E"); private val gold = Color.parseColor("#C9A227")
    private val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(12), dp(16), dp(16)) }
    private val scroll = ScrollView(a).apply {
        background = shape(Color.parseColor("#FFF8E7"), 22); clipToOutline = true; addView(box)
        layoutDirection = if (L.rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR }
    private val dlg = Dialog(a)

    private fun shape(fill: Int, r: Int, line: Int = gold) = GradientDrawable().apply { setColor(fill); cornerRadius = dp(r).toFloat(); setStroke(dp(2), line) }
    private fun text(t: String, size: Float, c: Int = dark, bold: Boolean = true) = TextView(a).apply {
        text = t; textSize = size; setTextColor(c); if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD); setLineSpacing(0f, 1.15f) }

    fun show() {
        Ga.ev(a, "main", "alert_wizard", if (first) "first" else "open")
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE); dlg.setContentView(scroll); dlg.setCanceledOnTouchOutside(false)
        dlg.window?.apply { setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT)); setDimAmount(.72f)
            setLayout(minOf(a.resources.displayMetrics.widthPixels - dp(28), dp(460)), ViewGroup.LayoutParams.WRAP_CONTENT) }
        var full = false
        openFull = { full = true; dlg.dismiss() }
        dlg.setOnDismissListener { if (!a.isFinishing && !a.isDestroyed) end(full) }
        draw(); dlg.show()
    }
    private var openFull: () -> Unit = {}

    private fun go(n: Int) { step = n; draw(); scroll.scrollTo(0, 0) }

    private fun btn(t: String, sel: Boolean = false, main: Boolean = false, flat: Boolean = false, click: () -> Unit) =
        text(t, 17f, if (sel || main) Color.WHITE else dark).apply {
            gravity = Gravity.CENTER; minHeight = dp(54); setPadding(dp(10), dp(8), dp(10), dp(8)); isClickable = true; isFocusable = true; isSelected = sel
            background = if (sel || main) shape(green, 16, green) else shape(if (flat) Color.TRANSPARENT else Color.WHITE, 16)
            setOnClickListener { click() } }
    private fun add(v: View, bottom: Int = 10) = box.addView(v, LP(-1, -2).also { it.bottomMargin = dp(bottom) })
    private fun line(vs: List<View>) = add(LinearLayout(a).apply {
        vs.forEachIndexed { i, v -> addView(v, LP(0, -1, 1f).also { if (i > 0) it.marginStart = dp(8) }) } }, 8)
    private fun foot(t: String, back: Int, click: () -> Unit) = box.addView(LinearLayout(a).apply {
        addView(btn(t, main = true, click = click), LP(0, -2, 2f))
        if (back > 0) addView(btn(w(13), flat = true) { go(back) }, LP(0, -2, 1f).also { it.marginStart = dp(10) })
    }, LP(-1, -2).also { it.topMargin = dp(6) })

    private fun minT(m: Int) = if (L.lang == "ar" && m <= 10) "دقائق" else w(19)
    private fun kind(s: Sec) = w(20 + s.ordinal)

    private fun draw() {
        box.removeAllViews()
        box.addView(LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL
            addView(text(w(0), 15f, Color.parseColor("#5A4A1E")), LP(0, -2, 1f))
            addView(text("×", 28f).apply { gravity = Gravity.CENTER; isClickable = true; isFocusable = true
                contentDescription = L.t("إغلاق", "Close"); setOnClickListener { dlg.dismiss() } }, LP(dp(48), dp(48))) })
        if (step < 5) add(LinearLayout(a).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            for (i in 1..4) addView(View(a).apply { background = GradientDrawable().apply { cornerRadius = dp(5).toFloat(); setColor(if (i <= step) green else Color.parseColor("#E6DBB8")) } },
                LP(0, dp(5), 1f).also { if (i > 1) it.marginStart = dp(6) }) }, 14)
        val q = when (step) { 1 -> w(2); 2 -> w(6); 3 -> w(8); 4 -> w(11); else -> if (on) w(15) else w(16) }
        add(text(q, 22f).apply { if (android.os.Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true }, 14)
        when (step) {
            1 -> {
                add(btn(w(3), main = true) { on = true; prayers.addAll(all); more.addAll(moreKinds); if (min == 0) min = 10; save() })
                add(btn(w(4)) { on = true; go(2) })
                add(btn(w(5)) { on = false; save() }, 0)
            }
            2 -> {
                for (row in listOf(5, 10, 15, 20, 30, 40, 50, 60).chunked(4)) line(row.map { m ->
                    btn("", m == min) { min = m; go(3) }.apply { contentDescription = "$m ${minT(m)}"
                        text = android.text.SpannableString("$m\n${minT(m)}").apply {
                            setSpan(android.text.style.RelativeSizeSpan(1.25f), 0, "$m".length, 0); setSpan(android.text.style.RelativeSizeSpan(.75f), "$m".length, length, 0) }
                        setPadding(dp(2), dp(6), dp(2), dp(6)) } })
                add(btn(w(7), min == 0) { min = 0; go(3) }); foot(w(NEXT), 1) { go(3) }
            }
            3 -> { val every = prayers.size == all.size
                add(btn(w(9), every) { prayers.addAll(all); draw() }); add(text(w(10), 16f, bold = false))
                // «All» is on: the first tap picks this prayer alone; then each tap adds or removes one
                for (row in listOf(all.take(3), all.drop(3))) line(row.map { p -> btn(p.ar, !every && p in prayers) {
                    if (every) { prayers.clear(); prayers.add(p) } else { if (!prayers.remove(p)) prayers.add(p); if (prayers.isEmpty()) prayers.addAll(all) }
                    draw() } })
                foot(w(NEXT), 2) { go(4) }
            }
            4 -> {
                for (s in moreKinds) { val sel = s in more
                    add(btn((if (sel) "✓  " else "") + kind(s), sel) { if (!more.remove(s)) more.add(s); draw() }) }
                foot(w(DONE), 3) { if (min == 0 && more.isEmpty()) on = false; save() }
            }
            else -> {
                if (on) add(text((listOf(if (prayers.size == all.size) w(9) else all.filter { it in prayers }.joinToString(" · ") { it.ar }) +
                    (if (min > 0) listOf("${kind(Sec.PRE)}: $min ${minT(min)}") else emptyList()) + moreKinds.filter { it in more }.map { kind(it) }).joinToString("\n"), 16f).apply {
                    background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(Color.parseColor("#F0E6C8")) }
                    setLineSpacing(0f, 1.35f); setPadding(dp(14), dp(12), dp(14), dp(12)) }, 12)
                add(text(w(17), 16f, bold = false)); foot(w(DONE), 0) { dlg.dismiss() }
                if (!first && on) box.addView(btn(w(18)) { openFull() }, LP(-1, -2).also { it.topMargin = dp(10) })
            }
        }
    }

    private fun save() {
        if (on) {
            for (p in all) { Prefs.setAlOn(a, Sec.PRE, p, p in prayers && min > 0); if (min > 0) Prefs.setAlMin(a, Sec.PRE, p, min)
                for (s in moreKinds) Prefs.setAlOn(a, s, p, p in prayers && s in more) }
            // Some prayers only: the alerts page opens prayer by prayer
            a.getSharedPreferences("aqrab", Context.MODE_PRIVATE).edit().putBoolean("alAll", prayers.size == all.size).apply()
        }
        main(on)
        Alerts.scheduleNext(a); Alerts.refreshCountdown(a); Silent.schedule(a)
        Ga.ev(a, "main", "alert_wizard_done", if (!on) "off" else if (prayers.size == all.size) "all" else "some")
        saved(); go(5)
    }

    companion object {
        private const val NEXT = 12
        private const val DONE = 14
        /** Texts: name, line under it, the questions and buttons, then the 5 alert names in the order of [Sec]. */
        private val T: Map<String, List<String>> = mapOf(
        "ar" to listOf("مساعد التنبيهات", "أسئلة سريعة ترتّب تنبيهاتك", "نفعّل لك تنبيهات الصلاة؟", "نعم، فعّلها كلها", "أختار بنفسي", "لا، بدون تنبيهات", "كم دقيقة قبل الأذان؟", "بدون تنبيه قبل الأذان", "لأي صلاة؟", "كل الصلوات", "أو اختر صلاة أو أكثر", "متى ننبّهك أيضًا؟", "التالي", "رجوع", "تمام", "تنبيهاتك جاهزة", "التنبيهات متوقفة", "تقدر تغيّرها متى شئت من «مساعد التنبيهات» في الإعدادات.", "افتح كل إعدادات التنبيهات", "دقيقة", "قبل الأذان", "عند الأذان", "بعد الأذان", "عند الإقامة", "بعد الصلاة"),
        "en" to listOf("Alerts assistant", "Quick questions to set your alerts", "Turn on prayer alerts?", "Yes, turn on all", "Let me choose", "No alerts", "How many minutes before adhan?", "No alert before adhan", "For which prayers?", "All prayers", "Or pick one prayer or more", "When else should we alert you?", "Next", "Back", "Done", "Your alerts are ready", "Alerts are off", "You can change this any time from “Alerts assistant” in Settings.", "Open all alert settings", "min", "Before adhan", "At adhan", "After adhan", "At iqama", "After prayer"),
        "ur" to listOf("الرٹ مددگار", "الرٹ ترتیب دینے کے لیے چند آسان سوال", "نماز کے الرٹ آن کریں؟", "ہاں، سب آن کریں", "میں خود چنوں گا", "نہیں، کوئی الرٹ نہیں", "اذان سے کتنے منٹ پہلے؟", "اذان سے پہلے الرٹ نہیں", "کس نماز کے لیے؟", "تمام نمازیں", "یا ایک یا زیادہ نمازیں چنیں", "اور کب الرٹ دیں؟", "اگلا", "واپس", "ٹھیک ہے", "آپ کے الرٹ تیار ہیں", "الرٹ بند ہیں", "آپ اسے کبھی بھی ترتیبات میں «الرٹ مددگار» سے بدل سکتے ہیں۔", "الرٹ کی تمام ترتیبات کھولیں", "منٹ", "اذان سے پہلے", "اذان کے وقت", "اذان کے بعد", "اقامت کے وقت", "نماز کے بعد"),
        "id" to listOf("Asisten pengingat", "Pertanyaan singkat untuk mengatur pengingat", "Aktifkan pengingat salat?", "Ya, aktifkan semua", "Saya pilih sendiri", "Tanpa pengingat", "Berapa menit sebelum azan?", "Tanpa pengingat sebelum azan", "Untuk salat apa?", "Semua salat", "Atau pilih satu salat atau lebih", "Kapan lagi kami ingatkan?", "Lanjut", "Kembali", "Selesai", "Pengingat Anda siap", "Pengingat nonaktif", "Anda bisa mengubahnya kapan saja dari “Asisten pengingat” di Pengaturan.", "Buka semua pengaturan pengingat", "menit", "Sebelum azan", "Saat azan", "Setelah azan", "Saat iqamah", "Setelah salat"),
        "bn" to listOf("সতর্কতা সহায়ক", "সতর্কতা ঠিক করতে কয়েকটি সহজ প্রশ্ন", "নামাজের সতর্কতা চালু করবেন?", "হ্যাঁ, সব চালু করুন", "আমি নিজে বেছে নেব", "না, সতর্কতা ছাড়া", "আজানের কত মিনিট আগে?", "আজানের আগে সতর্কতা নয়", "কোন নামাজের জন্য?", "সব নামাজ", "অথবা এক বা একাধিক নামাজ বাছুন", "আর কখন সতর্ক করব?", "পরবর্তী", "পেছনে", "ঠিক আছে", "আপনার সতর্কতা প্রস্তুত", "সতর্কতা বন্ধ আছে", "সেটিংসের “সতর্কতা সহায়ক” থেকে যেকোনো সময় বদলাতে পারবেন।", "সতর্কতার সব সেটিংস খুলুন", "মিনিট", "আজানের আগে", "আজানের সময়", "আজানের পরে", "ইকামতের সময়", "নামাজের পরে"),
        "tr" to listOf("Uyarı yardımcısı", "Uyarılarınızı ayarlayan kısa sorular", "Namaz uyarıları açılsın mı?", "Evet, hepsini aç", "Kendim seçeyim", "Hayır, uyarı olmasın", "Ezandan kaç dakika önce?", "Ezandan önce uyarı yok", "Hangi namaz için?", "Tüm namazlar", "Veya bir ya da daha fazla namaz seçin", "Başka ne zaman uyaralım?", "İleri", "Geri", "Tamam", "Uyarılarınız hazır", "Uyarılar kapalı", "İstediğiniz zaman Ayarlar'daki “Uyarı yardımcısı”ndan değiştirebilirsiniz.", "Tüm uyarı ayarlarını aç", "dk", "Ezandan önce", "Ezan vaktinde", "Ezandan sonra", "Kamet vaktinde", "Namazdan sonra"),
        "fr" to listOf("Assistant d'alertes", "Quelques questions pour régler vos alertes", "Activer les alertes de prière ?", "Oui, tout activer", "Je choisis moi-même", "Non, aucune alerte", "Combien de minutes avant l'adhan ?", "Pas d'alerte avant l'adhan", "Pour quelles prières ?", "Toutes les prières", "Ou choisissez une ou plusieurs prières", "Quand d'autre vous alerter ?", "Suivant", "Retour", "Terminé", "Vos alertes sont prêtes", "Les alertes sont désactivées", "Modifiable à tout moment depuis « Assistant d'alertes » dans les Réglages.", "Ouvrir tous les réglages d'alertes", "min", "Avant l'adhan", "À l'adhan", "Après l'adhan", "À l'iqama", "Après la prière"),
        "it" to listOf("Assistente avvisi", "Domande rapide per impostare gli avvisi", "Attivare gli avvisi di preghiera?", "Sì, attiva tutto", "Scelgo io", "No, nessun avviso", "Quanti minuti prima dell'adhan?", "Nessun avviso prima dell'adhan", "Per quali preghiere?", "Tutte le preghiere", "Oppure scegli una o più preghiere", "Quando altro vuoi un avviso?", "Avanti", "Indietro", "Fatto", "I tuoi avvisi sono pronti", "Gli avvisi sono disattivati", "Puoi cambiarli quando vuoi da “Assistente avvisi” nelle Impostazioni.", "Apri tutte le impostazioni degli avvisi", "min", "Prima dell'adhan", "All'adhan", "Dopo l'adhan", "All'iqama", "Dopo la preghiera"),
        "es" to listOf("Asistente de avisos", "Preguntas rápidas para ajustar tus avisos", "¿Activar los avisos de oración?", "Sí, activar todos", "Elijo yo", "No, sin avisos", "¿Cuántos minutos antes del adhan?", "Sin aviso antes del adhan", "¿Para qué oraciones?", "Todas las oraciones", "O elige una oración o más", "¿Cuándo más te avisamos?", "Siguiente", "Atrás", "Listo", "Tus avisos están listos", "Los avisos están desactivados", "Puedes cambiarlo cuando quieras en “Asistente de avisos”, en Ajustes.", "Abrir todos los ajustes de avisos", "min", "Antes del adhan", "En el adhan", "Después del adhan", "En la iqama", "Después de la oración"),
        "ru" to listOf("Помощник уведомлений", "Короткие вопросы для настройки уведомлений", "Включить уведомления о намазе?", "Да, включить все", "Выберу сам", "Нет, без уведомлений", "За сколько минут до азана?", "Без уведомления до азана", "Для каких намазов?", "Все намазы", "Или выберите один или несколько намазов", "Когда ещё уведомлять?", "Далее", "Назад", "Готово", "Уведомления настроены", "Уведомления выключены", "Изменить можно в любое время: «Помощник уведомлений» в настройках.", "Открыть все настройки уведомлений", "мин", "До азана", "Во время азана", "После азана", "Во время икамы", "После молитвы"),
        "sw" to listOf("Msaidizi wa arifa", "Maswali mafupi ya kupanga arifa zako", "Uwashe arifa za swala?", "Ndiyo, washa zote", "Nitachagua mwenyewe", "Hapana, bila arifa", "Dakika ngapi kabla ya adhana?", "Bila arifa kabla ya adhana", "Kwa swala zipi?", "Swala zote", "Au chagua swala moja au zaidi", "Tukuarifu wakati gani pia?", "Endelea", "Rudi", "Sawa", "Arifa zako ziko tayari", "Arifa zimezimwa", "Unaweza kubadilisha wakati wowote kupitia “Msaidizi wa arifa” kwenye Mipangilio.", "Fungua mipangilio yote ya arifa", "dakika", "Kabla ya adhana", "Wakati wa adhana", "Baada ya adhana", "Wakati wa iqama", "Baada ya sala"),
        "fa" to listOf("دستیار هشدارها", "چند پرسش کوتاه برای تنظیم هشدارها", "هشدارهای نماز روشن شود؟", "بله، همه را روشن کن", "خودم انتخاب می‌کنم", "نه، بدون هشدار", "چند دقیقه پیش از اذان؟", "بدون هشدار پیش از اذان", "برای کدام نماز؟", "همهٔ نمازها", "یا یک یا چند نماز را انتخاب کنید", "دیگر چه زمانی هشدار بدهیم؟", "بعدی", "بازگشت", "تمام", "هشدارهای شما آماده است", "هشدارها خاموش است", "هر زمان خواستید از «دستیار هشدارها» در تنظیمات تغییرش دهید.", "باز کردن همهٔ تنظیمات هشدار", "دقیقه", "پیش از اذان", "هنگام اذان", "پس از اذان", "هنگام اقامه", "بعد از نماز"),
        "ms" to listOf("Pembantu peringatan", "Soalan ringkas untuk menetapkan peringatan", "Hidupkan peringatan solat?", "Ya, hidupkan semua", "Saya pilih sendiri", "Tanpa peringatan", "Berapa minit sebelum azan?", "Tiada peringatan sebelum azan", "Untuk solat yang mana?", "Semua solat", "Atau pilih satu solat atau lebih", "Bila lagi kami patut ingatkan?", "Seterusnya", "Kembali", "Selesai", "Peringatan anda sudah sedia", "Peringatan dimatikan", "Anda boleh mengubahnya bila-bila masa dari “Pembantu peringatan” dalam Tetapan.", "Buka semua tetapan peringatan", "minit", "Sebelum azan", "Ketika azan", "Selepas azan", "Ketika iqamah", "Selepas solat"),
        "ha" to listOf("Mataimakin faɗakarwa", "Gajerun tambayoyi don saita faɗakarwarka", "A kunna faɗakarwar salla?", "Eh, kunna duka", "Zan zaɓa da kaina", "A'a, ba faɗakarwa", "Minti nawa kafin kiran salla?", "Ba faɗakarwa kafin kiran salla", "Don wace salla?", "Duk salloli", "Ko zaɓi salla ɗaya ko fiye", "Yaushe kuma za mu faɗakar da kai?", "Gaba", "Baya", "An gama", "Faɗakarwarka ta shirya", "An kashe faɗakarwa", "Za ka iya canzawa a kowane lokaci daga “Mataimakin faɗakarwa” a Saituna.", "Buɗe duk saitunan faɗakarwa", "minti", "Kafin kiran sallah", "Lokacin kiran sallah", "Bayan kiran sallah", "Lokacin iqama", "Bayan sallah"),
        "fil" to listOf("Katulong sa alerto", "Mabilis na tanong para iayos ang mga alerto", "I-on ang mga alerto sa dasal?", "Oo, i-on lahat", "Ako ang pipili", "Walang alerto", "Ilang minuto bago ang adhan?", "Walang alerto bago ang adhan", "Para sa aling dasal?", "Lahat ng dasal", "O pumili ng isa o higit pang dasal", "Kailan pa kami mag-aalerto?", "Susunod", "Bumalik", "Tapos", "Handa na ang mga alerto mo", "Naka-off ang mga alerto", "Mababago mo ito anumang oras sa “Katulong sa alerto” sa Settings.", "Buksan ang lahat ng setting ng alerto", "min", "Bago ang adhan", "Sa oras ng adhan", "Pagkatapos ng adhan", "Sa oras ng iqama", "Pagkatapos ng dasal"),
        )
        private fun w(i: Int): String = (T[L.lang] ?: T.getValue("en"))[i]
        fun title() = w(0)
        fun sub() = w(1)
    }
}
