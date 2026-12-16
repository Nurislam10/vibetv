# Shrink and optimise, but keep class and method names: the size win comes from dropping unused
# AndroidX code, not from renaming, and readable stack traces matter more in a sideloaded app
# where crash reports arrive as screenshots.
-dontobfuscate

# Native library looks these methods up by name/signature using JNI.
-keep class io.github.jqssun.airplay.bridge.NativeBridge { *; }
-keep class com.gathin.tvhome.airplay.AirPlayController { public void on*(...); public float onClientVolume(); }

# Started by name from a shell (app_process ... NeoMiracast), never from the app's own code.
-keep class NeoMiracast { *; }
