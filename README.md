# VibeTV

Android TV launcher with built-in screen sharing: **AirPlay** for iPhone, iPad and Mac, and **Miracast**
for Android and Windows. Made for a NEO U751YAEL (Android 11, MediaTek), where it has been tested.
It is based on [CleanYourTV](https://github.com/Gathin23/cleanyourtv) and
[android-airplay-server](https://github.com/jqssun/android-airplay-server).

## Version 5.20

- **Жарық жиек** ("edge light"), a button in Home's top row: a lit ring around the whole screen, over every app, so that
  the TV lights a dark room by itself, like the Mac's Edge Light (`EdgeLight`, `EdgeLightActivity`). Its shape follows Apple's (`EdgeRing`): an even
  tube with gradually bending corners, a white core and faintly coloured borders.
- Its menu sets the strength (20 to 100 %), the tint (five, from very warm to cold white) and the width (thin, medium,
  thick). It also has the TV's own backlight, which the frame cannot outshine.
- It stays on, also after a restart of the TV, until it is switched off there. It takes no keys, and lies over the edge
  of apps and films. Home, the browser with its films, the dashboards, the timer and a screen shared
  with AirPlay are made smaller instead, to fit inside it (`LightRoom`).
- Not checked on the TV yet. Android's own settings hide every window over them, and so the light;
  another built-in app of a TV may do the same.

## Version 5.19

- A film whose page openly names its address (a plain `<video src>` over https, 10 minutes or longer) plays in the
  launcher's own player (`FilmPlayer`, media3), on a video surface as in the film apps, not in the 1080p interface layer.
- Everything else stays in the page's player: films fed by the page's script (YouTube and many film sites), protected
  films, films with subtitles switched on, and any film the own player cannot open. Down goes to the page's player too,
  for the site's buttons. The own player sends no cookies.

## Version 5.18

- **Браузер**: a tile on Home in rest mode, made for the remote (`BrowserActivity`, `PointerView`, `browser.js`).
- A press of an arrow takes the pointer to the next link or button that way and frames it; with none there, the page
  scrolls. A held arrow moves the pointer freely. It also works inside frames from other sites, where film players live.
- Holding OK, or Up at the top of a page, opens the bar: address, reload, full screen, bookmark, text size (100 to 175 %).
- Films: when a pressed film starts, it takes the whole screen. There OK pauses and plays, Left and Right wind by 10 s
  (faster while held), Up shows the time, Down gives the pointer back for the site's own buttons, and Back leaves full
  screen. The start page offers to go on with the last film longer than 10 minutes from where it stopped.
- Advert windows are closed. Adverts inside a page or a film are not removed.
- The address field also searches (Google), and a phone can send a link or words through a QR code (`PairingServer`).
- Only `https` pages open; an `http` address is tried as `https`. Pages never get the camera or the microphone.
  Protected films may ask for the TV's media key.
- The page is closed, and its memory freed, on the start page and with the Home key. Cookies are shared with **Дашборд**:
  signing in to a site in the browser signs the dashboards in to it as well.

## Version 5.17

- **Тегіс көрсету** ("show smoothly") in the AirPlay settings, on at first: pictures are shown 0.15 s later, at the pace the
  sender made them, so a shorter network pause does not show (`PlayoutClock`, `FrameQueue`). The owner's Mac pauses for about
  0.1 s twice a second, most likely because its Wi-Fi leaves the channel. Switch it off when the mouse must follow at once.
- 5.17.1: the receiver could crash when a sender disconnected (seen once, on 5.16.0; it was back after 4 s). The native
  library frees a session that its video thread still uses for a moment, and releasing the codec in that moment made it long.
  The codec is now released afterwards. The library itself is unchanged, so a very small chance remains.
- The sound is asked to wait as long. Whether it matches the picture on the TV has not been checked yet.

## Version 5.16

- While an AirPlay screen is shown, its corner tells what really arrives, renewed every second:
  `23,4 Мбит/с · 58 кадр/с · 3840×2160 HEVC` (`StreamSpeed`). A still picture sends almost nothing, so the readout then
  says that it is still. `40/58 кадр/с` means the TV showed 40 of 58 pictures.
- OK over the shared screen opens the settings: the readout on or off, the resolution (4K, 1440p, 1080p, 720p) and the
  frame rate (60, 30). They are also in Home's AirPlay menu, under **AirPlay сапасы** (`Quality`, `QualityPanel`).
- AirPlay tells a sender the size and frame rate only while it connects, so **Қолдану** ("apply") ends the sharing and
  the sender has to choose the TV again.
- There is no bitrate setting: AirPlay has no field for it, and the Mac or iPhone picks it from the size and frame rate.
  The settings show the current and the highest rate instead. Not checked on the TV yet.

## Version 5.15

- Two modes, switched by anybody with the button in Home's top row. **Демалыс** (rest) is Home as it was. **Жұмыс**
  (work) is the same Home with the launcher's own tools as its tiles, instead of the apps (`WorkTools`).
  The mode is kept when the TV restarts.
- **Дашборд**: a list of web pages; the chosen one takes the whole screen. There Left and Right go to the next one,
  Up and Down scroll, and OK or Back return to the list. Holding OK on one in the list changes or removes it. The page
  loads again every 30 minutes, or every 30 s after an error.
- **Таймер**: 1 to 60 minutes, with pause and more time. It runs on after leaving it and opens by itself, with a sound,
  when the time is up. It does not wake a TV that is off, and a restart of the TV ends it.
- **Экран көрсету** opens the AirPlay / Android / Windows menu, and **Сағат** the full-screen clock. When a shared
  screen ends, the TV returns to the tool that was open before.
- A dashboard is any `https` page that opens without signing in. It is added by scanning a QR code with a phone on the
  same Wi-Fi and pasting the link there. That form (`PairingServer`) runs only while the code is on the screen, at a random
  path, and the page is kept only after **Сақтау** ("save") is pressed on the TV.
- The list starts empty and stays on the TV: this repository is public, so it holds no one's links.
- The remote's own app buttons (YouTube and so on) are handled by the TV and still work in work mode.
- 5.14, which opened a dashboard in Home's place, was replaced the same day. The 5.15.0 screens, the timer's end among them, were checked on the TV on 2026-12-27.
- 5.15.1: tidier dashboard cards and icons, the clock's date in Kazakh, and the sharing menu no longer covers the title,
  and the timer has a plain background.
- 5.15.2: the large gradients (Home's glow, the work tiles, the dashboard list, the clock) no longer show stripes. They
  are painted in their final colours and rounded with a fine noise (`SmoothGradient`). Themes with a wallpaper, the
  sky, the cinematic shelf or the horizon glow keep the old painting. Not checked on the TV yet.

## Version 5.13

- The TV's Bluetooth speaker comes back by itself after it lost power. Android connects a paired speaker only when
  Bluetooth comes on, at each wake of the TV, so before this the TV had to be switched off and on.
- Any speaker that was connected once is remembered while it stays paired; unpairing it in the TV's settings ends
  that. Tries run every 10 s for 2 minutes, every 30 s up to 10 minutes, then every 2 minutes while the TV is on.
  Devices that say they are headphones are left alone, as is the speaker while another audio device is connected.
- The launcher does this itself (`SpeakerReconnect`), not the helper: this TV's Bluetooth asks for `BLUETOOTH_ADMIN`,
  which an app gets at install and the shell user lacks. It is off from Android 12 on.
  Checked on the TV on 2026-12-27: unplugged and plugged in again, the speaker was back on the first try, 17 s after the loss.
- 5.13.1: Android tells players to pause when the speaker is lost, though the sound moves to the TV's own speakers. The
  launcher now tells what paused at that moment to play on, 2.5 s later, unless the TV is being switched off or
  something else is playing. The TV's own volume is kept apart from the speaker's.
  Checked on the TV on 2026-12-27 with Kinopoisk: the film played on after 2.5 s and kept playing when the speaker came
  back. Other players are not tested.

## Version 5.10.6

- Miracast: a sender can connect again after it disconnects. Before, the helper went straight back to the old,
  already dead Wi-Fi Direct link, waited there for up to two minutes, and then stopped the next good session.
  It now drops the old link, stays visible to senders, and never lets a waiting connection block its commands.
  Checked with unit tests that replay the TV's log; reconnecting is not confirmed on the TV yet.
- Miracast: senders see the TV as **314 TV**, as its own screen says. Android 11 ignored the old
  `wifi_p2p_device_name` setting, so Windows saw the model name.
- Miracast: while a screen is shown, the TV leaves the router and comes back by itself afterwards, so it has no
  internet, AirPlay or network ADB meanwhile. Its one radio could not serve the router on 5 GHz and the sender on
  2.4 GHz without losing packets, which broke up the sound. Not confirmed on the TV yet.

## Version 5.12

- While a screen is shared, Home shows **Экранға оралу** ("back to the screen") left of the AirPlay button. Back
  from an AirPlay picture leaves the sharing on, and this button opens the picture again. It does the same for
  Android / Windows after the Home key; there, Back still ends the sharing.
- The AirPlay picture keeps decoding while Home is open, also when the sender turns its screen meanwhile.
  Not tested on the TV yet.

- 5.12.1: the Settings button is gone from Home's top row, as the remote opens the TV's settings itself. The menu
  that holding OK on it opened (Launcher settings, reorder and so on) now opens by holding OK on **AirPlay**.
  A theme with `top_menu` or `launcher_settings_button` keeps its button.
- 5.12.2: when another app's film takes the TV's video decoder while AirPlay is shared in the background, the picture
  cannot resume, so the sharing ends and the sender has to connect again. An open AirPlay picture is never dropped.
- The app tiles have a built-in default order (`assets/default_order.txt`), read from the TV on 2026-12-27. It is used
  while no order is saved: after the launcher's data is cleared or on a new install. An order set on the TV still wins.

## Version 5.11

- Home has a brightness button (the sun, at the right end). Left and Right change the TV's own backlight from 10 to
  100 % in steps of 5, for every app and input. It is the same value as Backlight in the TV's Picture menu.
- It writes the global setting `picture_backlight`, which MediaTek's settings app hands to the panel. Android's
  `screen_brightness` does nothing on this firmware. On a TV without that setting the button is hidden.
- An app may write it only with `WRITE_SECURE_SETTINGS`. The launcher grants that to itself through the TV's network
  ADB the first time the button is pressed.

## Version 5.9

- The Miracast helper starts by itself. After a power loss the launcher connects to the TV's own network ADB
  (127.0.0.1, port 5555 or the port the TV set) and runs the helper as the shell user, with no computer.
  The helper is now built into the launcher APK, so no DEX has to be pushed to `/data/local/tmp`.
- Reception itself stays off until **Android / Windows** is switched on, because listening costs Wi-Fi speed.
- If the helper is missing when **Android / Windows** is switched on, the launcher starts it first.

One-time setup on the TV, after installing this version:

1. Network debugging must stay on (it is how the launcher was installed).
2. On the first start the TV asks "Allow debugging?" for the key **VibeTV@314tv**. Tick "Always allow" and press OK.
   If nobody answers, the launcher asks again only when **Android / Windows** is switched on.
3. Optional: `adb shell settings put global adb_allowed_connection_time 0`. Android otherwise forgets an allowed key
   after 7 days without a connection; the launcher connects once a day to keep it, but a TV that stays unplugged
   for more than a week would ask again.

Yandex TV's home starts at power-on before the user's storage is unlocked, when only apps marked for it may open.
VibeTV is marked too (`directBootAware`), so that as the default Home it can open first with Yandex left enabled.
HomeKeyService cannot do this there: Yandex's system app takes other accessibility services off the list.

The launcher holds an ADB key that can run shell commands on this TV. It is stored in the app's private files
and used only for the helper command and the daily keep-alive. Revoke it in Developer options ("Revoke USB
debugging authorisations") if the TV changes hands.

Tested on the TV (5.9.3, 2026-12-24): after a power cut VibeTV opened by itself and started the helper from its own
APK over 127.0.0.1. This firmware (`ro.adb.secure=0`) never showed the "Allow debugging" prompt. Not tested there:
mirroring a phone or Windows screen with this version.

## Version 5.8

- The AirPlay window has two rows, **AirPlay** and **Android / Windows**, each with its own switch.
- The TV is named **314 TV** for AirPlay (`receiverName` in `AirPlayController.java`). The Miracast helper
  gives Wi-Fi Direct the same name (`TV_NAME` in `helper/src/NeoMiracast.java`) when reception is switched on.
- AirPlay asks for 4K (3840x2160, HEVC or H.264) and shows it on the TV's own video layer. A Mac was
  received at 3322x2160.
- A still picture is never disconnected, and leaving the viewer keeps the decoder running.
- While a screen is being shared, AirPlay needs a second OK to switch off. Miracast switches itself off
  after 10 minutes with nobody connected.

AirPlay is open to every device on the same network; there is no PIN.

## Build and install

JDK 17 and Android SDK platform 34 with build-tools 34.0.0. Set `ANDROID_HOME`, then:

```sh
./gradlew --no-daemon testReleaseUnitTest lintRelease assembleRelease
adb install -r app/build/outputs/apk/release/app-release.apk
```

An update installs only over an APK signed with the same key.

Miracast needs a helper that runs as the shell user. From version 5.9 the launcher starts it itself through the
TV's own network ADB (see Version 5.9). It uses MediaTek libraries already on the TV, so it works only on similar
models. See [helper/README.md](helper/README.md).

Not confirmed yet: Miracast sound, and long Miracast sessions.

## Licence

GPLv3 for the combined work ([LICENSE](LICENSE)); CleanYourTV is MIT ([LICENSE-CleanYourTV-MIT](LICENSE-CleanYourTV-MIT)).
Details are at the end of this file.

# Notes from earlier versions

Where these differ from the section above, the section above is current.

Version 5.3 adds a compact **Сымсыз экран** menu for Android/Windows. Its explicit start action
opens the TV's preinstalled privileged Kindlink/Miracast receiver (`com.mediatek.androidbox`),
which the user confirmed reaches its waiting-for-connection screen. No Miracast implementation,
system APK or privileged libraries are copied into this APK. Miracast-capable Windows Wi-Fi adapters
use Win+K; compatible Android phones use Smart View/Wireless Display. Google Cast-only senders are
not supported by this path. Starting Kindlink interrupted network ADB during this device test;
concurrent Wi-Fi infrastructure behaviour and actual sender playback need device testing.

Version 4.8 changes only Home rendering: it requests the largest real advertised ~60 Hz display
mode, sizes generated icon cards to their focused pixel dimensions (bounded to 1024 px width), and
avoids allocating temporary offscreen card layers for every focus animation. It never overrides
Android's logical screen size. The tested NEO firmware advertises only 1920x1080 50/60 Hz UI modes;
native 3840x2160 launcher output therefore cannot be promised by this APK. AirPlay is unchanged.
In a short device test using the same twelve left/right key events, gfxinfo reported 3/74 janky
frames before and 0/67 after, with GPU median 18 ms versus 7 ms. This is a small navigation sample,
not a guarantee of sustained performance in every layout or workload.

Version 4.3 fixes the reproduced black screen when reopening AirPlay controls after a previous
mirror. Attaching a new viewer no longer replays the prior Surface's cached picture=true state.
Manual button launches always open controls. Only a new incoming mirror (or the service's explicit
show_video intent) permits fullscreen, and the current decoder must then deliver a fresh frame.

Version 4.2 addresses the observed NEO boot-to-first-mirror failure: logcat showed the server
started automatically, the viewer was opened automatically, but the AVC decoder reset with
"Video input queue full" during its 1920x1080 → 1920x1088 output-format transition. The startup
input budget now remains 1500 ms until a decoded picture, instead of dropping to 32 ms immediately
after SPS/PPS input. Steady-state waits are bounded to 120 ms. Decoder input errors preserve
parameter sets for recovery on the next IDR. Mirror negotiation now requests the viewer before
the first video packet, and an atomic session flag prevents duplicate launches across callbacks.

Version 4.1 moves receiver ownership to a foreground service, started at BOOT_COMPLETED, after package
updates and when Home opens. Reception is enabled by default and survives closing the popup/Home.
The popup's on/off action saves an explicit preference. No audio focus is requested during idle discovery.
The foreground service retries startup when networking becomes available and every 15 seconds while
not ready. Incoming H.264 data opens the viewer automatically on TVs granting the app's overlay access
(Android's background-activity-start exemption); without that permission, open AirPlay from Home or
the foreground notification. Installation on the user's NEO enables this access via authorised ADB.
One IDR frame, limited to 4 MiB, is retained while the viewer Surface is being created. The source
still needs actual cold-boot and sender-to-TV video tests to confirm device-specific behaviour.
Earlier UI/lifecycle notes below are superseded by this version.

Version 4.0 replaces the receiver page with compact controls anchored below the AirPlay button,
over the visible Home screen. It always starts in password-free mode as **NEO AirPlay Open**.
The previous PIN selection screen is no longer registered in the application. Devices on the same
network can connect while these controls are open. Received video expands to fullscreen; Back/Home
or closing the controls stops reception. A transparent TextureView keeps the launcher visible while
waiting and supplies the hardware decoder's Surface when a sender connects. Earlier version notes
below describe the prior UI and PIN modes, which this version supersedes.

A user-requested derivative of CleanYourTV. One APK, one launcher icon, and an internal AirPlay screen.
There is no AirScreen dependency, companion APK, automatic installer, analytics, or download at runtime.

## Use

Install as an update over the supplied CleanYourTV APK. Open the **AirPlay** button in Home's top bar.
Keep that page open. On an iPhone/iPad or Mac on the same local network, select **NEO AirPlay** in
Screen Mirroring, then enter the PIN displayed on the TV. The receiver and audio decoder run in a
separate Android process belonging to the **same package**, not in a separately installed app.

Version 3.3 adds an explicit **PIN-сіз қосылу** compatibility button after a real NEO/macOS test
rejected the displayed PIN. This is a workaround, not a verified repair of PIN authentication.
Selecting it restarts the receiver as **NEO AirPlay Open**, with a separate private identity and key,
and no PIN authentication. Devices on the same network can connect in that mode. The UI displays
this access policy and offers **PIN қорғауын қосу** to restore protection. Opening the AirPlay
activity afresh defaults to PIN protection; open mode is not stored as a persistent preference.
The cause of the PIN rejection and actual mirroring after this change still need device testing.

Back, Home, turning AirPlay off, or leaving the page closes the listener, mDNS registrations, audio
device, decoder and multicast lock. Return to the AirPlay page to receive again. No boot start,
overlay permission, hidden service or ADB is required for this function.

Version 3.4 requests H.264 mirroring at **1920×1080 / up to 60 fps**, plus AAC/ALAC audio. Actual
resolution and frame rate are negotiated by the sender and depend on TV decoder and network capacity.
The decoder requests realtime priority, a 60 fps operating rate and Android low-latency mode when
advertised as supported. Output polling is 4 ms; when several decoded frames are ready, only the latest
is displayed. Compressed reference frames are still all decoded. Input waits drain the output first
and are bounded to 32 ms (96 ms at startup), replacing the previous 200/1000 ms waits.
Performance improvements have not been measured on the physical TV. Portrait video is
letterboxed. Direct HLS/video-URL casting, HEVC, DRM video, and background reception are not implemented.
YaOS compatibility and actual iPhone mirroring must be tested on the TV; a successful build does not
prove hardware decoding, network discovery or audio synchronisation on NEO U751YAEL.

## Source and build

The Java launcher and integration build with JDK 17, Android platform 34/build-tools 34.0.0 and Gradle 8.9:

```sh
./gradlew --no-daemon testReleaseUnitTest lintRelease assembleRelease
python3 tools/verify_package.py app/build/outputs/apk/release/app-release.apk
```

`app/src/main/jniLibs` includes the **unmodified native libraries** from jqssun's official
[v0.0.33 release](https://github.com/jqssun/android-airplay-server/releases/tag/v0.0.33), both ARM64 and
ARMv7. The input APK's verified SHA-256 is
`2203dcc76ad884265e6e01c2147c917f100e93f37b91bf728bb3eed466396b32`.
Only `.so` libraries are reused; the upstream application's UI, manifest and DEX are not included.
These native libraries were not rebuilt locally. `native-source/` contains the upstream native
source, build scripts, patches and licence notices at the pinned release commit
`e347ee51ff3cb164d6e758496a428e3ab9b1df02`. Follow its README for rebuilding the native implementation.
The source package is provided alongside the APK. `native-source/DEPENDENCY-SOURCES.md` supplies exact
public source archive URLs for FFmpeg, Oboe and OpenSSL, which are fetched separately before a native
rebuild. These dependencies are not needed when rebuilding the launcher using the bundled libraries.

To re-extract the same libraries yourself, download `app-release.apk` from that pinned official release
and run `python3 tools/prepare_native.py /path/to/app-release.apk`; the tool refuses any different hash.
The APK is only a local build input. It is never installed or included as an APK inside the launcher.

The integration supplies a Java JNI binding with the same class name and callback method signatures,
uses Android NSD for discovery and MediaCodec for AVC display. Audio decoding/playout is provided by
the upstream native audio engine. No Apple/AirScreen code or branding is copied.

## Attribution and licence

This combined derivative is distributed under **GPLv3** (`LICENSE`). New integration files are GPLv3.
CleanYourTV remains copyright Gathin23 and its contributors under MIT (`LICENSE-CleanYourTV-MIT`).
The Outfit font is SIL OFL (`FONT-LICENSE-OFL.txt`). The source archive preserves the bundled upstream
notices and provides source/licence links for FFmpeg, OpenSSL and Oboe in the dependency manifest.
Original CleanYourTV source commit: `ff9ed581` on the local `neo-airplay` branch.

This is a separate fork, not a change proposed to upstream CleanYourTV. Its design rules
keep networking out of the upstream launcher; this fork explicitly adds it for the user's requested
single-APK AirPlay feature.
