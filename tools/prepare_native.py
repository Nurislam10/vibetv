#!/usr/bin/env python3
"""Extract only verified ARM libraries from the official upstream GPLv3 release. No installation."""
import hashlib
from pathlib import Path
import sys
import zipfile

UPSTREAM_SHA256 = "2203dcc76ad884265e6e01c2147c917f100e93f37b91bf728bb3eed466396b32"
ABIS = ("armeabi-v7a", "arm64-v8a")
LIBRARIES = ("libairplay_native.so", "libc++_shared.so", "libcrypto.so", "liboboe.so")
ROOT = Path(__file__).resolve().parent.parent


def prepare(archive):
    if hashlib.sha256(archive.read_bytes()).hexdigest() != UPSTREAM_SHA256:
        raise ValueError("Upstream APK checksum mismatch: expected the official v0.0.33 asset")
    with zipfile.ZipFile(archive) as source:
        for abi in ABIS:
            for library in LIBRARIES:
                data = source.read(f"lib/{abi}/{library}")
                if data[:4] != b"\x7fELF":
                    raise ValueError(f"Not an ELF library: {abi}/{library}")
                target = ROOT / "app/src/main/jniLibs" / abi / library
                target.parent.mkdir(parents=True, exist_ok=True)
                target.write_bytes(data)
                print(abi, library, hashlib.sha256(data).hexdigest())


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit("Usage: python3 tools/prepare_native.py /path/to/official-v0.0.33-app-release.apk")
    prepare(Path(sys.argv[1]))
