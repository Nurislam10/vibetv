# Exact public source locations for the bundled native binary dependencies

These are the corresponding source locations for the official v0.0.33 native libraries reused in
NEO Launcher. They are available publicly without charge. UxPlay, libplist and openssl-cmake source
snapshots are already included here. The following larger unchanged dependencies can be downloaded
from their original publishers; they are not included in this source ZIP.

## FFmpeg

Exact revision: `38b88335f99e76ed89ff3c93f877fdefce736c13`.

[Source archive](https://codeload.github.com/FFmpeg/FFmpeg/tar.gz/38b88335f99e76ed89ff3c93f877fdefce736c13)
· [Source tree and licences](https://github.com/FFmpeg/FFmpeg/tree/38b88335f99e76ed89ff3c93f877fdefce736c13).

Extract the top-level directory's contents into `app/src/main/cpp/third_party/ffmpeg/`.
The exact decoder/build configuration is in `app/src/main/cpp/cmake/BuildFFmpeg.cmake`:
static libavcodec/libavutil, AAC and ALAC decoders, everything else disabled.

## Oboe

Version: `1.9.3`, Apache-2.0.

[Source archive](https://codeload.github.com/google/oboe/tar.gz/refs/tags/1.9.3)
· [Source tree, licence and build scripts](https://github.com/google/oboe/tree/1.9.3).

Upstream builds with `com.google.oboe:oboe:1.9.3`, using the prefab AAR. The same source can be rebuilt
using the Android NDK and Oboe's original CMakeLists.txt. No changes to Oboe were made in this fork.

## OpenSSL

Version: `3.4.4`, Apache-2.0.

[Source archive](https://codeload.github.com/openssl/openssl/tar.gz/refs/tags/openssl-3.4.4)
· [Source tree and licence](https://github.com/openssl/openssl/tree/openssl-3.4.4).

The upstream automated recipe pins `OPENSSL_BUILD_VERSION=3.4.4`; see `app/src/main/cpp/CMakeLists.txt`
and `app/src/main/cpp/third_party/openssl-cmake/cmake/BuildOpenSSL.cmake` for the exact configuration.

## Android libc++ runtime

The standard Android NDK `27.0.12077973` libc++ shared runtime is bundled as required by the upstream
native library. [Android NDK source instructions](https://android.googlesource.com/platform/ndk/)
and [LLVM libc++ source/licence](https://github.com/llvm/llvm-project/tree/llvmorg-18.1.8/libcxx).

The authoritative parent source for every version and native build setting is
[android-airplay-server v0.0.33](https://github.com/jqssun/android-airplay-server/tree/e347ee51ff3cb164d6e758496a428e3ab9b1df02).
