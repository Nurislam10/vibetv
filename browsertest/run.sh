#!/bin/bash
# Drives the browser with remote keys in the emulator, with a screenshot after each part.
mkdir -p shots; cd shots
adb shell wm size; adb shell wm density
A=com.gathin.tvhome
key() { for k in "$@"; do adb shell input keyevent $k; sleep 0.5; done; }
shot() { sleep "${2:-1}"; adb exec-out screencap -p > "$1.png"; echo "== $1 $(adb shell dumpsys activity activities | grep -m1 mResumedActivity)"; }
typed() { adb shell input text "$1"; sleep 1; key ENTER; }
openurl() { adb shell am force-stop $A; adb shell rm -f /data/data/$A/shared_prefs/browser.xml; sleep 1; adb shell am start -W -n $A/.BrowserActivity | grep Status; sleep 2; key DPAD_CENTER; typed "$1"; sleep "${2:-4}"; }
adb root; adb wait-for-device; sleep 2
H=$(openssl x509 -subject_hash_old -noout -in ../ca.pem)
adb push ../ca.pem /data/local/tmp/$H.0
adb shell "mkdir -p /data/local/tmp/c; cp /system/etc/security/cacerts/* /data/local/tmp/c/; cp /data/local/tmp/$H.0 /data/local/tmp/c/; mount -t tmpfs tmpfs /system/etc/security/cacerts; cp /data/local/tmp/c/* /system/etc/security/cacerts/; chmod 644 /system/etc/security/cacerts/*; chcon u:object_r:system_file:s0 /system/etc/security/cacerts /system/etc/security/cacerts/*"
adb install -r ../app.apk || exit 1
adb shell dumpsys package com.google.android.webview | grep -m1 versionName
adb logcat -c; (adb logcat -v time AndroidRuntime:E ActivityManager:I ActivityTaskManager:I DEBUG:V libc:F chromium:V cr_*:V WebViewFactory:V TvHome.Browser:V TvHome.Film:V ExoPlayerImpl:V ExoPlayerImplInternal:V *:S > logcat.txt 2>&1 < /dev/null &)
adb shell pm disable-user com.google.android.apps.maps; adb shell pm disable-user com.google.android.gm
sleep 45   # Google services update themselves after the first start and close apps meanwhile
gone() { ! adb shell dumpsys activity activities | grep -m1 -E "topResumedActivity|mResumedActivity" | grep -q "$A"; }
scene() { for t in 1 2; do echo "-- $1 try $t"; "$1"; gone || return; echo "LOST $1"; done; }
B=10.0.2.2:8443
adb shell appops set $A SYSTEM_ALERT_WINDOW allow
slow() { for k in "$@"; do adb shell input keyevent $k; sleep 1.4; done; }
rec() { adb shell rm -f /sdcard/$1.mp4; adb shell screenrecord --size 1280x720 --bit-rate 10000000 --time-limit 178 /sdcard/$1.mp4 & R=$!; sleep 2; T0=$(date +%s); }
at() { echo "AT $(( $(date +%s) - T0 )) $1"; }
stop() { adb shell pkill -2 screenrecord; wait $R; sleep 2; adb pull /sdcard/$1.mp4 $1.mp4; gone && echo "LOST $1"; }
openurl $B 12; shot site; adb shell input keyevent --longpress DPAD_CENTER; sleep 1; key DPAD_RIGHT DPAD_RIGHT DPAD_RIGHT DPAD_CENTER; shot kept 1; sleep 3
fresh() { adb shell am force-stop $A; sleep 1; adb shell am start -W -n $A/.BrowserActivity; sleep 3; }
story() { adb shell am force-stop $A; adb shell am start -n $A/.MainActivity; sleep 4; adb shell am start -W -n $A/.BrowserActivity; sleep 3; rec story
  at start; slow DPAD_DOWN DPAD_DOWN; slow DPAD_CENTER; sleep 4; at site; slow DPAD_DOWN DPAD_RIGHT DPAD_RIGHT DPAD_LEFT DPAD_LEFT DPAD_LEFT DPAD_UP; slow DPAD_CENTER; sleep 3
  at film; shot s-film 0; slow DPAD_DOWN; shot s-aim 0; slow DPAD_CENTER; at plays; sleep 8; slow DPAD_RIGHT DPAD_RIGHT DPAD_RIGHT DPAD_RIGHT; sleep 7; at pause; slow DPAD_CENTER; sleep 1; slow DPAD_CENTER; sleep 5
  at back; slow BACK; slow BACK; slow BACK; sleep 2; at continue; shot s-cont 0; slow DPAD_CENTER; sleep 5; shot s-again 0; slow DPAD_CENTER; sleep 9; at end; stop story; shot story-end; }
ring() { adb shell am start -n $A/.MainActivity; sleep 3; adb shell am start -n $A/.EdgeLightActivity; sleep 3; rec ring; at menu; slow DPAD_DOWN; slow DPAD_UP; slow DPAD_CENTER; sleep 2; at on; slow DPAD_DOWN DPAD_DOWN DPAD_LEFT DPAD_LEFT DPAD_RIGHT DPAD_RIGHT; slow BACK; sleep 2
  adb shell am start -n $A/.BrowserActivity; sleep 3; at browser; slow DPAD_CENTER; sleep 5; slow DPAD_LEFT; slow DPAD_CENTER; sleep 12; at film; shot ring-film 0; sleep 2; stop ring; }
story; ring
for f in story ring; do echo "FILE $f"; ffprobe -v error -count_frames -select_streams v -show_entries stream=nb_read_frames:format=duration,size -of csv $f.mp4; done
true
