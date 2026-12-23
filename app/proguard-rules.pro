# Our web pages call these functions by name
-keepclassmembers class * { @android.webkit.JavascriptInterface <methods>; }
# Saved settings and alarms use enum names (prayers, alert tones)
-keepclassmembers enum com.aqrabmasjid.app.** { *; }
-keepclassmembers enum com.batoulapps.adhan.** { *; }
# Readable line numbers in crash reports
-keepattributes SourceFile,LineNumberTable
