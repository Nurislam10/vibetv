# NEO Miracast adapter (experimental)

Target: NEO U751YAEL / MediaTek Android 11. The launcher does not open Kindlink's
Activity. A shell-owned helper accesses the TV's installed MediaTek WFD library.
No vendor binaries or decompiled source are redistributed in the launcher.

Build with `ANDROID_HOME=... JAVA_HOME=... sh helper/build.sh`. Push the resulting
DEX to `/data/local/tmp/neo-miracast.dex`, then start:

```
adb shell 'CLASSPATH=/data/local/tmp/neo-miracast.dex nohup app_process /system/bin NeoMiracast >/data/local/tmp/neo-miracast.log 2>&1 </dev/null &'
```

The control socket `neo.miracast.v1` accepts only the launcher's installed UID and
ADB shell UID 2000, verified through kernel peer credentials. It exposes only
START, STOP and STATUS. It has no network listener, shell execution or arbitrary
reflection endpoint. For diagnostics:

```
adb shell 'CLASSPATH=/data/local/tmp/neo-miracast.dex app_process /system/bin NeoMiracast STATUS'
```

Use AirPlay → Android / Windows to toggle reception. Incoming sessions open the
launcher's own hardware-video-plane Activity. Back stops reception.

Known limits: the helper must be started again through ADB after a full TV reboot.
RTSP control port defaults to 7236; GO peers are resolved from P2P neighbours.
Discovery, connection and the start of a video stream have been seen on this TV; sound has not been confirmed.
The TV has one radio, so the helper listens 0.8 s in every 3 s and ends each listen; otherwise Wi-Fi slows down.
Real Android/Windows discovery, video plane visibility, audio, disconnect/reconnect
and coexistence with AirPlay still require physical sender testing. Do not describe
this experimental build as a verified complete Miracast implementation.
