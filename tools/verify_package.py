#!/usr/bin/env python3
"""Check actual APK contents and ELF dependencies; does not claim real-device mirroring works."""
from pathlib import Path
import re
import struct
import sys
import zipfile

ROOT = Path(__file__).resolve().parent.parent
SYSTEM = {"libc.so", "libm.so", "libdl.so", "liblog.so", "libandroid.so", "libmediandk.so", "libOpenSLES.so", "libaaudio.so"}
LIBRARIES = {"libairplay_native.so", "libc++_shared.so", "libcrypto.so", "liboboe.so"}


def dependencies(data):
    assert data[:4] == b"\x7fELF" and data[5] == 1, "Not a little-endian ELF"
    wide = data[4] == 2
    shoff = struct.unpack_from("<Q" if wide else "<I", data, 40 if wide else 32)[0]
    entsize, count = struct.unpack_from("<HH", data, 58 if wide else 46)
    fmt = "<IIQQQQIIQQ" if wide else "<IIIIIIIIII"
    sections = [struct.unpack_from(fmt, data, shoff + n * entsize) for n in range(count)]
    needed = set()
    for section in sections:
        if section[1] != 6:  # SHT_DYNAMIC
            continue
        strings = sections[section[6]]
        string_table = data[strings[4]:strings[4] + strings[5]]
        dynamic_fmt = "<QQ" if wide else "<II"
        size = struct.calcsize(dynamic_fmt)
        for offset in range(section[4], section[4] + section[5], size):
            tag, value = struct.unpack_from(dynamic_fmt, data, offset)
            if tag == 1:  # DT_NEEDED
                needed.add(string_table[value:].split(b"\0", 1)[0].decode())
    return needed


def verify(apk):
    methods = re.findall(r"native\s+\S+(?:<[^>]+>)?\s+(native\w+)\(",
                         (ROOT / "app/src/main/java/io/github/jqssun/airplay/bridge/NativeBridge.java").read_text())
    assert methods, "No JNI methods inspected"
    with zipfile.ZipFile(apk) as package:
        assert not any(name.endswith(".apk") for name in package.namelist()), "Contains a companion APK"
        dex = b"".join(package.read(name) for name in package.namelist() if re.fullmatch(r"classes\d*\.dex", name))
        for name in (b"Lcom/gathin/tvhome/airplay/AirPlayPopupActivity;", b"Lcom/gathin/tvhome/airplay/AirPlayController;",
                     b"Lio/github/jqssun/airplay/bridge/NativeBridge;"):
            assert name in dex, f"Receiver class missing from DEX: {name}"
        for abi, machine in (("arm64-v8a", 183), ("armeabi-v7a", 40)):
            present = {Path(name).name for name in package.namelist() if name.startswith(f"lib/{abi}/")}
            assert present == LIBRARIES, f"Unexpected libraries in {abi}: {present}"
            for library in LIBRARIES:
                data = package.read(f"lib/{abi}/{library}")
                assert struct.unpack_from("<H", data, 18)[0] == machine, f"Wrong ABI: {library}"
                missing = dependencies(data) - LIBRARIES - SYSTEM
                assert not missing, f"Unbundled dependencies of {abi}/{library}: {missing}"
            native = package.read(f"lib/{abi}/libairplay_native.so")
            for method in methods:
                assert f"Java_io_github_jqssun_airplay_bridge_NativeBridge_{method}".encode() in native, method
            print(f"{abi}: receiver + dependencies present; {len(methods)} JNI entry points found")
    print("Single APK packaging verified. Physical TV/iPhone test still required.")


if __name__ == "__main__":
    verify(Path(sys.argv[1]))
