package com.aqrabmasjid.app

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** First-open guide: lights up one button at a time with one short line. Shown once; replay from Settings «شرح التطبيق». */
object Tour {
    class Texts(val steps: List<Pair<String, String>>, val btn: List<String>)
    /** One step: the view to light up (null = message in the middle), whether «كل الخدمات» must be open, and which text
     *  (-1 = language + Qibla together: they are in settings; -2 = the welcome card). */
    class Step(val view: () -> View?, val open: Boolean, val text: Int)

    private val T: Map<String, Texts> = mapOf(
        "ar" to Texts(listOf("اللغة" to "غيّر لغة التطبيق من هنا.", "القبلة" to "اعرف اتجاه القبلة.", "بطاقة الصلاة" to "الصلاة القادمة والوقت المتبقي على الأذان والإقامة.", "أقرب مسجد / جامع" to "اضغط لترى أقرب المساجد منك.", "الإذاعات" to "اضغط للتشغيل، واضغط مطولاً لإضافة المحطة للمفضلة.", "كل الخدمات" to "افتح باقي الخدمات من هنا.", "الباقيات الصالحات" to "عدّاد الأذكار، باللمس أو بالصوت.", "القرآن الكريم" to "المصحف والورد اليومي.", "أوقات الصلاة والتنبيهات" to "اضبط تنبيه كل صلاة.", "تشغيل وإيقاف التنبيهات" to "افتح هذا القسم وشغّل التنبيهات. اخترها لكل الصلوات مرة واحدة، أو لكل صلاة وحدها: قبل الأذان، عند الأذان، بعد الأذان، عند الإقامة. شغّل أو أطفئ أي تنبيه من المفتاح الذي بجانبه.", "تواصل معنا" to "أرسل ملاحظتك أو أضف مسجداً.", "أهلاً بك" to "اسمح بالموقع والتنبيهات لتصلك أوقات دقيقة وتنبيه الأذان."), listOf("التالي", "تخطي", "ابدأ", "شرح التطبيق")),
        "en" to Texts(listOf("Language" to "change the app language here.", "Qibla" to "find the Qibla direction.", "Prayer card" to "next prayer and time left to adhan and iqama.", "Nearest mosque" to "tap to see the mosques near you.", "Radio" to "tap to play. Long press to add a station to favorites.", "All services" to "open the other services here.", "Al-Baqiyat As-Salihat" to "dhikr counter, by touch or by voice.", "Holy Quran" to "the mushaf and your daily wird.", "Prayer times and alerts" to "set the alert for each prayer.", "Turn alerts on or off" to "open this section and turn alerts on. Choose them once for all prayers, or for each prayer: before adhan, at adhan, after adhan, at iqama. Use the switch next to each one to turn it on or off.", "Contact us" to "send a note or add a mosque.", "Welcome" to "allow location and notifications for exact times and adhan alerts."), listOf("Next", "Skip", "Start", "App guide")),
        "ur" to Texts(listOf("زبان" to "یہاں سے ایپ کی زبان بدلیں۔", "قبلہ" to "قبلے کی سمت معلوم کریں۔", "نماز کارڈ" to "اگلی نماز اور اذان و اقامت میں باقی وقت۔", "قریب ترین مسجد" to "اپنے قریب مساجد دیکھنے کے لیے دبائیں۔", "ریڈیو" to "چلانے کے لیے دبائیں۔ پسندیدہ میں شامل کرنے کے لیے دیر تک دبائیں۔", "تمام خدمات" to "باقی خدمات یہاں سے کھولیں۔", "الباقیات الصالحات" to "ذکر کاؤنٹر، چھو کر یا آواز سے۔", "قرآن کریم" to "مصحف اور روزانہ کا ورد۔", "نماز کے اوقات اور الرٹ" to "ہر نماز کا الرٹ سیٹ کریں۔", "الرٹ آن یا آف کریں" to "یہ حصہ کھولیں، پھر نماز کے الرٹ پر جائیں اور الرٹ آن کریں۔ ہر نماز کے 4 الرٹ ہیں: اذان سے پہلے، اذان کے وقت، اذان کے بعد، اقامت کے وقت۔ ہر الرٹ کو اس کے ساتھ والے بٹن سے آن یا آف کریں۔", "رابطہ کریں" to "اپنی رائے بھیجیں یا مسجد شامل کریں۔", "خوش آمدید" to "درست اوقات اور اذان کے الرٹ کے لیے مقام اور اطلاعات کی اجازت دیں۔"), listOf("اگلا", "چھوڑیں", "شروع کریں", "ایپ کی رہنمائی")),
        "id" to Texts(listOf("Bahasa" to "ganti bahasa aplikasi di sini.", "Kiblat" to "temukan arah kiblat.", "Kartu salat" to "salat berikutnya dan sisa waktu menuju azan dan iqamah.", "Masjid terdekat" to "ketuk untuk melihat masjid di dekat Anda.", "Radio" to "ketuk untuk memutar. Tekan lama untuk menambah ke favorit.", "Semua layanan" to "buka layanan lainnya di sini.", "Al-Baqiyat Ash-Shalihat" to "penghitung zikir, dengan sentuhan atau suara.", "Al-Qur'an" to "mushaf dan wirid harian.", "Waktu salat dan pengingat" to "atur pengingat untuk setiap salat.", "Nyalakan atau matikan pengingat" to "buka bagian ini, lalu pengingat salat, dan nyalakan pengingat. Setiap salat punya 4 pengingat: sebelum azan, saat azan, setelah azan, saat iqamah. Nyalakan atau matikan masing-masing dengan tombol di sampingnya.", "Hubungi kami" to "kirim catatan atau tambah masjid.", "Selamat datang" to "izinkan lokasi dan notifikasi untuk waktu tepat dan pengingat azan."), listOf("Lanjut", "Lewati", "Mulai", "Panduan aplikasi")),
        "bn" to Texts(listOf("ভাষা" to "এখানে অ্যাপের ভাষা বদলান।", "কিবলা" to "কিবলার দিক জানুন।", "নামাজ কার্ড" to "পরের নামাজ এবং আজান ও ইকামতের বাকি সময়।", "নিকটতম মসজিদ" to "কাছের মসজিদ দেখতে চাপুন।", "রেডিও" to "চালাতে চাপুন। প্রিয়তে যোগ করতে চেপে ধরুন।", "সব সেবা" to "বাকি সেবা এখান থেকে খুলুন।", "আল-বাকিয়াত আস-সালিহাত" to "জিকির গণনা, স্পর্শে বা কণ্ঠে।", "কুরআন" to "মুসহাফ ও দৈনিক ওয়ির্দ।", "নামাজের সময় ও সতর্কতা" to "প্রতিটি নামাজের সতর্কতা ঠিক করুন।", "সতর্কতা চালু বা বন্ধ করুন" to "এই অংশটি খুলুন, তারপর নামাজের সতর্কতায় গিয়ে সতর্কতা চালু করুন। প্রতিটি নামাজের 4টি সতর্কতা আছে: আজানের আগে, আজানের সময়, আজানের পরে, ইকামতের সময়। পাশের সুইচ দিয়ে প্রতিটি চালু বা বন্ধ করুন।", "যোগাযোগ" to "মতামত পাঠান বা মসজিদ যোগ করুন।", "স্বাগতম" to "সঠিক সময় ও আজানের সতর্কতার জন্য অবস্থান ও নোটিফিকেশনের অনুমতি দিন।"), listOf("পরবর্তী", "বাদ দিন", "শুরু করুন", "অ্যাপ নির্দেশিকা")),
        "tr" to Texts(listOf("Dil" to "uygulama dilini buradan değiştirin.", "Kıble" to "kıble yönünü bulun.", "Namaz kartı" to "sıradaki namaz ve ezan ile kameta kalan süre.", "En yakın cami" to "yakınınızdaki camileri görmek için dokunun.", "Radyo" to "çalmak için dokunun. Favorilere eklemek için basılı tutun.", "Tüm hizmetler" to "diğer hizmetleri buradan açın.", "El-Bâkiyâtü's-Sâlihât" to "zikir sayacı, dokunarak veya sesle.", "Kur'an-ı Kerim" to "mushaf ve günlük vird.", "Namaz vakitleri ve uyarılar" to "her namaz için uyarı ayarlayın.", "Uyarıları açma ve kapatma" to "bu bölümü açın, namaz uyarılarına girin ve uyarıları açın. Her namazın 4 uyarısı vardır: ezandan önce, ezan vaktinde, ezandan sonra, kamette. Her birini yanındaki düğmeden açıp kapatın.", "Bize ulaşın" to "not gönderin veya cami ekleyin.", "Hoş geldiniz" to "doğru vakitler ve ezan uyarısı için konum ve bildirim izni verin."), listOf("İleri", "Geç", "Başla", "Uygulama rehberi")),
        "fr" to Texts(listOf("Langue" to "changez la langue de l'application ici.", "Qibla" to "trouvez la direction de la Qibla.", "Carte de prière" to "prochaine prière et temps restant avant l'adhan et l'iqama.", "Mosquée la plus proche" to "touchez pour voir les mosquées près de vous.", "Radio" to "touchez pour écouter. Appui long pour ajouter aux favoris.", "Tous les services" to "ouvrez les autres services ici.", "Al-Baqiyat As-Salihat" to "compteur de dhikr, au toucher ou à la voix.", "Saint Coran" to "le mushaf et votre wird quotidien.", "Horaires et alertes" to "réglez l'alerte de chaque prière.", "Activer ou désactiver les alertes" to "ouvrez cette section, puis les alertes de prière, et activez les alertes. Chaque prière a 4 alertes : avant l'adhan, à l'adhan, après l'adhan, à l'iqama. Activez ou désactivez chacune avec le bouton à côté.", "Contact" to "envoyez un message ou ajoutez une mosquée.", "Bienvenue" to "autorisez la position et les notifications pour des horaires exacts et l'alerte de l'adhan."), listOf("Suivant", "Passer", "Commencer", "Guide de l'application")),
        "it" to Texts(listOf("Lingua" to "cambia qui la lingua dell'app.", "Qibla" to "trova la direzione della Qibla.", "Scheda preghiera" to "prossima preghiera e tempo rimasto all'adhan e all'iqama.", "Moschea più vicina" to "tocca per vedere le moschee vicine.", "Radio" to "tocca per ascoltare. Tieni premuto per aggiungere ai preferiti.", "Tutti i servizi" to "apri qui gli altri servizi.", "Al-Baqiyat As-Salihat" to "contatore di dhikr, al tocco o con la voce.", "Sacro Corano" to "il mushaf e il wird quotidiano.", "Orari e avvisi" to "imposta l'avviso per ogni preghiera.", "Attivare o disattivare gli avvisi" to "apri questa sezione, poi gli avvisi di preghiera, e attiva gli avvisi. Ogni preghiera ha 4 avvisi: prima dell'adhan, all'adhan, dopo l'adhan, all'iqama. Attiva o disattiva ognuno con il pulsante accanto.", "Contattaci" to "invia una nota o aggiungi una moschea.", "Benvenuto" to "consenti posizione e notifiche per orari esatti e avvisi dell'adhan."), listOf("Avanti", "Salta", "Inizia", "Guida dell'app")),
        "es" to Texts(listOf("Idioma" to "cambia aquí el idioma de la app.", "Qibla" to "encuentra la dirección de la Qibla.", "Tarjeta de oración" to "próxima oración y tiempo que falta para el adhan y la iqama.", "Mezquita más cercana" to "toca para ver las mezquitas cerca de ti.", "Radio" to "toca para escuchar. Mantén pulsado para añadir a favoritos.", "Todos los servicios" to "abre aquí los demás servicios.", "Al-Baqiyat As-Salihat" to "contador de dhikr, al tocar o con la voz.", "Sagrado Corán" to "el mushaf y tu wird diario.", "Horarios y avisos" to "ajusta el aviso de cada oración.", "Activar o desactivar los avisos" to "abre esta sección, luego los avisos de oración, y activa los avisos. Cada oración tiene 4 avisos: antes del adhan, en el adhan, después del adhan, en la iqama. Activa o desactiva cada uno con el botón de al lado.", "Contáctanos" to "envía una nota o añade una mezquita.", "Bienvenido" to "permite ubicación y notificaciones para horarios exactos y avisos del adhan."), listOf("Siguiente", "Omitir", "Empezar", "Guía de la app")),
        "ru" to Texts(listOf("Язык" to "смените язык приложения здесь.", "Кибла" to "узнайте направление киблы.", "Карточка намаза" to "следующий намаз и время до азана и икамы.", "Ближайшая мечеть" to "нажмите, чтобы увидеть мечети рядом.", "Радио" to "нажмите, чтобы слушать. Удерживайте, чтобы добавить в избранное.", "Все услуги" to "откройте другие разделы здесь.", "Аль-Бакият ас-Салихат" to "счётчик зикра, касанием или голосом.", "Священный Коран" to "мусхаф и ежедневный вирд.", "Время намаза и уведомления" to "настройте уведомление для каждого намаза.", "Включить или выключить уведомления" to "откройте этот раздел, затем уведомления о намазе, и включите их. У каждого намаза 4 уведомления: до азана, во время азана, после азана, во время икамы. Включайте и выключайте каждое переключателем рядом.", "Связаться с нами" to "отправьте отзыв или добавьте мечеть.", "Добро пожаловать" to "разрешите геолокацию и уведомления для точного времени и азана."), listOf("Далее", "Пропустить", "Начать", "Обзор приложения")),
        "sw" to Texts(listOf("Lugha" to "badilisha lugha ya programu hapa.", "Kibla" to "jua mwelekeo wa Kibla.", "Kadi ya swala" to "swala ijayo na muda uliobaki hadi adhana na iqama.", "Msikiti wa karibu" to "gusa kuona misikiti iliyo karibu nawe.", "Redio" to "gusa kusikiliza. Bonyeza kwa muda kuongeza kwenye vipendwa.", "Huduma zote" to "fungua huduma nyingine hapa.", "Al-Baqiyat As-Salihat" to "kihesabu cha dhikri, kwa kugusa au kwa sauti.", "Qur'ani Tukufu" to "msahafu na wirdi ya kila siku.", "Nyakati za swala na arifa" to "weka arifa kwa kila swala.", "Washa au zima arifa" to "fungua sehemu hii, kisha arifa za swala, na uwashe arifa. Kila swala ina arifa 4: kabla ya adhana, wakati wa adhana, baada ya adhana, wakati wa iqama. Washa au zima kila moja kwa kitufe kilicho pembeni yake.", "Wasiliana nasi" to "tuma maoni au ongeza msikiti.", "Karibu" to "ruhusu mahali na arifa kwa nyakati sahihi na arifa ya adhana."), listOf("Ifuatayo", "Ruka", "Anza", "Mwongozo wa programu")),
        "fa" to Texts(listOf("زبان" to "زبان برنامه را از اینجا تغییر دهید.", "قبله" to "جهت قبله را پیدا کنید.", "کارت نماز" to "نماز بعدی و زمان باقی‌مانده تا اذان و اقامه.", "نزدیک‌ترین مسجد" to "برای دیدن مساجد نزدیک بزنید.", "رادیو" to "برای پخش بزنید. برای افزودن به علاقه‌مندی‌ها نگه دارید.", "همه خدمات" to "خدمات دیگر را از اینجا باز کنید.", "الباقیات الصالحات" to "شمارنده ذکر، با لمس یا صدا.", "قرآن کریم" to "مصحف و ورد روزانه.", "اوقات نماز و هشدارها" to "هشدار هر نماز را تنظیم کنید.", "روشن و خاموش کردن هشدارها" to "این بخش را باز کنید، سپس به هشدارهای نماز بروید و هشدارها را روشن کنید. هر نماز 4 هشدار دارد: قبل از اذان، هنگام اذان، بعد از اذان، هنگام اقامه. هر کدام را با کلید کنارش روشن یا خاموش کنید.", "تماس با ما" to "نظر بفرستید یا مسجد اضافه کنید.", "خوش آمدید" to "برای اوقات دقیق و هشدار اذان، اجازه موقعیت و اعلان را بدهید."), listOf("بعدی", "رد شدن", "شروع", "راهنمای برنامه")),
        "ms" to Texts(listOf("Bahasa" to "tukar bahasa aplikasi di sini.", "Kiblat" to "cari arah kiblat.", "Kad solat" to "solat seterusnya dan baki masa ke azan dan iqamah.", "Masjid terdekat" to "ketik untuk melihat masjid berhampiran.", "Radio" to "ketik untuk memainkan. Tekan lama untuk tambah ke kegemaran.", "Semua perkhidmatan" to "buka perkhidmatan lain di sini.", "Al-Baqiyat As-Salihat" to "pembilang zikir, dengan sentuhan atau suara.", "Al-Quran" to "mushaf dan wirid harian.", "Waktu solat dan peringatan" to "tetapkan peringatan setiap solat.", "Hidupkan atau matikan peringatan" to "buka bahagian ini, kemudian peringatan solat, dan hidupkan peringatan. Setiap solat ada 4 peringatan: sebelum azan, ketika azan, selepas azan, ketika iqamah. Hidupkan atau matikan setiap satu dengan butang di sebelahnya.", "Hubungi kami" to "hantar nota atau tambah masjid.", "Selamat datang" to "benarkan lokasi dan pemberitahuan untuk waktu tepat dan peringatan azan."), listOf("Seterusnya", "Langkau", "Mula", "Panduan aplikasi")),
        "ha" to Texts(listOf("Harshe" to "canza harshen manhaja a nan.", "Alƙibla" to "nemo hanyar Alƙibla.", "Katin salla" to "salla mai zuwa da lokacin da ya rage zuwa kiran salla da iƙama.", "Masallaci mafi kusa" to "taɓa don ganin masallatai kusa da kai.", "Rediyo" to "taɓa don kunnawa. Danna ka riƙe don ƙara cikin waɗanda aka fi so.", "Duk ayyuka" to "buɗe sauran ayyuka a nan.", "Al-Baqiyat As-Salihat" to "ma'aunin zikiri, da taɓawa ko da murya.", "Alƙur'ani Mai Girma" to "mushafi da wirdi na kullum.", "Lokutan salla da faɗakarwa" to "saita faɗakarwa ga kowace salla.", "Kunna ko kashe faɗakarwa" to "buɗe wannan sashe, sannan faɗakarwar salla, ka kunna faɗakarwa. Kowace salla tana da faɗakarwa 4: kafin kiran salla, lokacin kiran salla, bayan kiran salla, lokacin iƙama. Kunna ko kashe kowace da maɓallin da ke gefenta.", "Tuntuɓe mu" to "aika saƙo ko ƙara masallaci.", "Barka da zuwa" to "ba da izinin wuri da sanarwa don lokuta daidai da faɗakarwar kiran salla."), listOf("Na gaba", "Tsallake", "Fara", "Jagorar manhaja")),
        "fil" to Texts(listOf("Wika" to "palitan dito ang wika ng app.", "Qibla" to "alamin ang direksyon ng Qibla.", "Prayer card" to "susunod na dasal at natitirang oras bago ang adhan at iqama.", "Pinakamalapit na masjid" to "i-tap para makita ang mga masjid na malapit sa iyo.", "Radyo" to "i-tap para tumugtog. Pindutin nang matagal para idagdag sa paborito.", "Lahat ng serbisyo" to "buksan dito ang iba pang serbisyo.", "Al-Baqiyat As-Salihat" to "bilangan ng dhikr, sa pagpindot o sa boses.", "Banal na Quran" to "ang mushaf at ang araw-araw na wird.", "Oras ng dasal at alerto" to "itakda ang alerto ng bawat dasal.", "I-on o i-off ang mga alerto" to "buksan ang seksyong ito, pagkatapos ang mga alerto sa dasal, at i-on ang mga alerto. May 4 na alerto ang bawat dasal: bago ang adhan, sa adhan, pagkatapos ng adhan, sa iqama. I-on o i-off ang bawat isa gamit ang switch sa tabi nito.", "Makipag-ugnayan" to "magpadala ng mensahe o magdagdag ng masjid.", "Maligayang pagdating" to "payagan ang lokasyon at notipikasyon para sa eksaktong oras at alerto ng adhan."), listOf("Susunod", "Laktawan", "Simulan", "Gabay sa app"))
    )
    /** Welcome card, before the guide: the app is a waqf (text -2, no number). */
    private val WEL: Map<String, Pair<String, String>> = mapOf(
        "ar" to ("السلام عليكم ورحمة الله" to "هذا التطبيق وقف عنّا وعنك وعن كل من شارك في نشره. لا تنسونا ووالدينا من دعائكم."),
        "en" to ("Assalamu alaikum" to "This app is a waqf (ongoing charity) on behalf of us, you, and everyone who helps share it. Please remember us and our parents in your duas."),
        "ur" to ("السلام علیکم" to "یہ ایپ ہماری، آپ کی اور اسے پھیلانے میں حصہ لینے والے ہر شخص کی طرف سے وقف ہے۔ ہمیں اور ہمارے والدین کو اپنی دعاؤں میں یاد رکھیں۔"),
        "id" to ("Assalamu'alaikum" to "Aplikasi ini adalah wakaf atas nama kami, Anda, dan semua yang ikut menyebarkannya. Jangan lupakan kami dan orang tua kami dalam doa Anda."),
        "bn" to ("আসসালামু আলাইকুম" to "এই অ্যাপটি আমাদের, আপনার এবং এটি প্রচারে অংশ নেওয়া সবার পক্ষ থেকে ওয়াকফ। আপনার দোয়ায় আমাদের ও আমাদের বাবা-মাকে মনে রাখবেন।"),
        "tr" to ("Selamün aleyküm" to "Bu uygulama bizim, sizin ve yayılmasına katkıda bulunan herkes adına bir vakıftır. Bizi ve anne babamızı dualarınızda unutmayın."),
        "fr" to ("Assalamou alaykoum" to "Cette application est un waqf (aumône continue) en notre nom, au vôtre et au nom de tous ceux qui la partagent. Ne nous oubliez pas, ainsi que nos parents, dans vos invocations."),
        "it" to ("Assalamu alaikum" to "Questa app è un waqf (carità continua) a nome nostro, tuo e di tutti coloro che la condividono. Ricorda noi e i nostri genitori nelle tue preghiere."),
        "es" to ("Assalamu alaikum" to "Esta app es un waqf (caridad continua) en nuestro nombre, en el tuyo y en el de todos los que la comparten. Recuérdanos a nosotros y a nuestros padres en tus súplicas."),
        "ru" to ("Ассаляму алейкум" to "Это приложение — вакф (непрерывная милостыня) от нас, от вас и от всех, кто помогает его распространять. Не забывайте нас и наших родителей в своих дуа."),
        "sw" to ("Assalamu alaikum" to "Programu hii ni waqfu kwa niaba yetu, yako na ya kila aliyeshiriki kuisambaza. Msitusahau sisi na wazazi wetu katika dua zenu."),
        "fa" to ("السلام علیکم" to "این برنامه وقفی است از طرف ما، شما و همهٔ کسانی که در نشر آن سهیم‌اند. ما و پدر و مادرمان را از دعای خود فراموش نکنید."),
        "ms" to ("Assalamualaikum" to "Aplikasi ini ialah wakaf bagi pihak kami, anda dan semua yang turut menyebarkannya. Jangan lupakan kami dan ibu bapa kami dalam doa anda."),
        "ha" to ("Assalamu alaikum" to "Wannan manhaja waƙafi ce a madadinmu, da kai, da duk wanda ya taimaka wajen yaɗa ta. Kada ku manta da mu da iyayenmu a cikin addu'o'inku."),
        "fil" to ("Assalamu alaikum" to "Ang app na ito ay waqf (patuloy na kawanggawa) sa ngalan namin, ninyo, at ng lahat ng tumutulong na ipamahagi ito. Isama ninyo kami at ang aming mga magulang sa inyong mga dua."),
    )
    fun tx(): Texts = T[L.lang] ?: T.getValue("en")
    fun replayLabel(): String = tx().btn[3]
    fun done(c: Context) = c.getSharedPreferences("ui", Context.MODE_PRIVATE).getBoolean("tourDone", false)
    private fun setDone(c: Context) = c.getSharedPreferences("ui", Context.MODE_PRIVATE).edit().putBoolean("tourDone", true).apply()

    private var ov: Overlay? = null
    val showing: Boolean get() = ov?.isAttachedToWindow == true

    fun start(a: Activity, steps: List<Step>, scroll: ScrollView, setOpen: (Boolean) -> Unit,
              mid: ((() -> Unit) -> Unit)? = null, onEnd: (finished: Boolean) -> Unit) {
        if (ov?.isAttachedToWindow == true) return
        val root = a.findViewById<FrameLayout>(android.R.id.content)
        val o = Overlay(a, steps, scroll, setOpen, mid) { fin -> setDone(a); root.removeView(ov); ov = null; setOpen(false); scroll.smoothScrollTo(0, 0); onEnd(fin) }
        ov = o
        root.addView(o, FrameLayout.LayoutParams(-1, -1))
        o.show(0)
    }

    private class Overlay(val a: Activity, val steps: List<Step>, val scroll: ScrollView, val setOpen: (Boolean) -> Unit,
                          /** First open: runs once after the welcome card (the alerts questions), then the guide goes on. */
                          var mid: ((() -> Unit) -> Unit)?, val end: (Boolean) -> Unit) : FrameLayout(a) {
        private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
        private val hole = RectF()
        private var hasHole = false
        private val dim = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(185, 0, 0, 0) }
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(3).toFloat(); color = Color.parseColor("#E5B321") }
        private val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(14), dp(16), dp(10)); elevation = dp(8).toFloat()
            background = GradientDrawable().apply { setColor(Color.parseColor("#FFF8E7")); cornerRadius = dp(18).toFloat(); setStroke(dp(2), Color.parseColor("#C9A227")) }
            layoutDirection = if (L.rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        }
        private val title = TextView(a).apply { textSize = 19f; setTypeface(typeface, Typeface.BOLD); setTextColor(Color.parseColor("#0B3D2E")) }
        private val body = TextView(a).apply { textSize = 16f; setTextColor(Color.parseColor("#0B3D2E")); setLineSpacing(0f, 1.25f); setPadding(0, dp(6), 0, dp(10)) }
        private val next = TextView(a).apply { textSize = 16f; setTypeface(typeface, Typeface.BOLD); setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setPadding(dp(22), dp(10), dp(22), dp(10)); isClickable = true
            background = GradientDrawable().apply { setColor(Color.parseColor("#0F6B4F")); cornerRadius = dp(30).toFloat(); setStroke(dp(2), Color.parseColor("#C9A227")) } }
        private val num = TextView(a).apply { textSize = 14f; setTextColor(Color.parseColor("#5B6B63")); gravity = Gravity.CENTER; textDirection = View.TEXT_DIRECTION_LTR }
        private val skip = TextView(a).apply { textSize = 16f; setTextColor(Color.parseColor("#0B3D2E")); paintFlags = paintFlags or Paint.UNDERLINE_TEXT_FLAG
            setPadding(dp(12), dp(10), dp(12), dp(10)); isClickable = true }
        private var i = 0
        private var target: View? = null

        init {
            setWillNotDraw(false); isClickable = true; elevation = dp(30).toFloat()
            box.addView(title); box.addView(body)
            box.addView(LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(next); addView(num, LinearLayout.LayoutParams(0, -2, 1f)); addView(skip) })
            addView(box, LayoutParams(-1, -2).also { it.leftMargin = dp(14); it.rightMargin = dp(14) })
            next.setOnClickListener { val m = mid
                if (i >= steps.size - 1) end(true)
                else if (i == 0 && m != null) { mid = null; visibility = View.INVISIBLE; m { visibility = View.VISIBLE; show(1) } }
                else show(i + 1) }
            skip.setOnClickListener { val m = if (i == 0) mid else null; end(false); m?.invoke {} }   // guide skipped: the alerts question still comes
        }
        override fun onTouchEvent(e: MotionEvent?) = true   // block taps on the screen under the guide

        fun show(k: Int) {
            i = k
            val s = steps[k]
            setOpen(s.open)
            post {
                val v = s.view()
                if (v != null && (v.visibility != View.VISIBLE || !v.isShown)) { if (k < steps.size - 1) show(k + 1) else end(true); return@post }
                target = v
                val t = tx()
                if (s.text == -2) { val w = WEL[L.lang] ?: WEL.getValue("en"); title.text = w.first; body.text = w.second
                    Ga.ev(a, "welcome", "waqf", "shown") }   // counts the waqf card, same name as the website
                else if (s.text < 0) { title.text = t.steps[0].first + " · " + t.steps[1].first; body.text = t.steps[0].second + " " + t.steps[1].second }
                else { title.text = t.steps[s.text].first; body.text = t.steps[s.text].second }
                val last = k == steps.size - 1
                next.text = if (last) t.btn[2] else t.btn[0]
                skip.text = t.btn[1]; skip.visibility = if (last) View.INVISIBLE else View.VISIBLE
                num.text = if (k == 0) "" else "$k / ${steps.size - 1}"
                if (v != null) box.post {
                    val r = IntArray(2); v.getLocationInWindow(r); val me = IntArray(2); getLocationInWindow(me)
                    val y = r[1] - me[1]
                    // Long text on a small screen: move the button higher so the box fits under it
                    val need = box.height + dp(40)
                    val at = minOf(height / 3, maxOf(dp(20), height - v.height - need))
                    if (y < dp(60) || y + v.height > height - maxOf(dp(220), need)) scroll.smoothScrollBy(0, y - at)
                }
                place(); postDelayed({ place() }, 350); postDelayed({ place() }, 700)
            }
        }

        private fun place() {
            val v = target
            val pad = dp(6)
            if (v == null) { hasHole = false
                box.post { box.y = ((height - box.height) / 2f).coerceAtLeast(dp(20).toFloat()) }; invalidate(); return }
            val r = IntArray(2); v.getLocationInWindow(r); val me = IntArray(2); getLocationInWindow(me)
            hole.set((r[0] - me[0] - pad).toFloat(), (r[1] - me[1] - pad).toFloat(),
                (r[0] - me[0] + v.width + pad).toFloat(), (r[1] - me[1] + v.height + pad).toFloat())
            hasHole = true
            box.post {
                val below = hole.bottom + dp(14)
                box.y = if (below + box.height < height - dp(10)) below else (hole.top - dp(14) - box.height).coerceAtLeast(dp(10).toFloat())
            }
            invalidate()
        }

        override fun onDraw(c: Canvas) {
            val p = Path().apply { fillType = Path.FillType.EVEN_ODD; addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
                if (hasHole) addRoundRect(hole, dp(16).toFloat(), dp(16).toFloat(), Path.Direction.CW) }
            c.drawPath(p, dim)
            if (hasHole) c.drawRoundRect(hole, dp(16).toFloat(), dp(16).toFloat(), ring)
        }
    }
}
