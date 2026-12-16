# Corresponding native source

`android-airplay-server` v0.0.33, commit e347ee51ff3cb164d6e758496a428e3ab9b1df02,
from https://github.com/jqssun/android-airplay-server.

The binary libraries in the outer launcher project are byte-for-byte copies of the official release.
This directory contains the upstream code and its build instructions, not code compiled into the
launcher's Java UI. The only adaptation here is in `app/build.gradle.kts`: the patch task can apply
UxPlay patches in a source archive without `.git` metadata and uses a marker to avoid applying twice.
All patch files and native source code are unchanged.

Pinned dependency revisions (UxPlay, libplist and openssl-cmake are expanded in `app/src/main/cpp/third_party/`):

* UxPlay: df67c212a433cf6dda3676dd40c097900d24e645
* FFmpeg: 38b88335f99e76ed89ff3c93f877fdefce736c13
* libplist: f41b1ea67045e0c09339974d83e389972d84f166
* openssl-cmake: 4edd36a8dab5f85a8f92650b5bdf6e0cab13aab8

`DEPENDENCY-SOURCES.md` gives exact direct source download links for FFmpeg, Oboe 1.9.3 and OpenSSL
3.4.4. Download/extract FFmpeg into `app/src/main/cpp/third_party/ffmpeg` before a native rebuild.
The upstream Gradle project resolves the Oboe AAR and the OpenSSL build script downloads the matching
OpenSSL release. Android/JDK/NDK build tools are external toolchain dependencies.

To rebuild upstream binaries, follow README.md and `.github/workflows/apk.yml` here. These use JDK 21,
NDK 27.0.12077973, and the SDK/plugin versions pinned in the upstream Gradle files. Copy the resulting
ARM `libairplay_native.so`, `liboboe.so`, `libcrypto.so` and `libc++_shared.so` into the outer project's
`app/src/main/jniLibs/<abi>/`, then rebuild the outer launcher with JDK 17.

The launcher package contains the full GPLv3 notice and upstream MIT/OFL notices in `assets/licenses`.
The copyright and licence notices in all bundled dependency source directories have been preserved.
