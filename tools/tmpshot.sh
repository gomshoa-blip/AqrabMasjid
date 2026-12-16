P=com.aqrabmasjid.app; mkdir -p shots
adb root; sleep 5; adb shell wm size 1080x2340; adb shell wm density 440
adb install -r -g app/build/outputs/apk/debug/*.apk
adb shell mkdir -p /data/data/$P/shared_prefs
cat > p.xml <<X
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map><string name="lat">24.7136</string><string name="lng">46.6753</string><string name="radio_sel">sunnah</string><string name="lang">ar</string></map>
X
adb push p.xml /data/data/$P/shared_prefs/aqrab.xml
U=$(adb shell stat -c %u /data/data/$P | tr -d '\r'); adb shell chown -R $U:$U /data/data/$P/shared_prefs; adb shell restorecon -R /data/data/$P
adb shell setprop persist.sys.timezone Asia/Riyadh; adb shell date 121618102026.00
shot() { adb shell am force-stop x; adb shell am start -S -n $P/.WidgetShot; sleep 12; adb exec-out screencap -p > shots/$1.png; }
shot off
S="adb shell am start-foreground-service -n $P/.RadioService -a $P.RADIO_WIDGET"
adb shell date 121617202026.00 ; $S; sleep 15
adb shell am start --activity-clear-task -n $P/.WidgetShot; sleep 8; adb exec-out screencap -p > shots/playing.png
adb shell dumpsys activity services $P > shots/svc_on.txt; $S; sleep 4
adb shell dumpsys activity services $P > shots/svc_off.txt
adb shell am force-stop $P; sleep 1
adb shell dumpsys appwidget | grep -A8 RadioWidget > shots/prov.txt
adb logcat -d -b crash > shots/crash.txt; true
