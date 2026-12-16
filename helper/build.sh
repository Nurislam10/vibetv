#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
set -eu
: "${ANDROID_HOME:?Set ANDROID_HOME}"
: "${JAVA_HOME:?Set JAVA_HOME to JDK 17}"
helper_root=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
helper_build=${NEO_HELPER_BUILD:-/private/tmp/neo-miracast}
mkdir -p "$helper_build/classes" "$helper_build/dex"
"$JAVA_HOME/bin/javac" -source 8 -target 8 -cp "$ANDROID_HOME/platforms/android-34/android.jar" \
    -d "$helper_build/classes" "$helper_root/src/NeoMiracast.java"
"$ANDROID_HOME/build-tools/34.0.0/d8" --lib "$ANDROID_HOME/platforms/android-34/android.jar" \
    --output "$helper_build/dex" "$helper_build/classes/"*.class
echo "$helper_build/dex/classes.dex"
