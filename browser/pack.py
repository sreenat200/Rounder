#!/usr/bin/env python3
"""Packs a release APK tighter: the same files, squeezed harder than Gradle does, then aligned and signed again.

Usage: pack.py IN.apk OUT.apk   (needs `pip install deflate` and ANDROID_HOME)
"""
import glob, os, struct, subprocess, sys, tempfile, zipfile, zlib
import deflate

source, target = sys.argv[1:3]
tools = sorted(glob.glob(os.environ["ANDROID_HOME"] + "/build-tools/*"))[-1]
key = os.path.join(os.path.dirname(os.path.abspath(__file__)), "../app/debug.keystore")

with tempfile.TemporaryDirectory() as folder:
    loose = folder + "/loose.apk"
    with zipfile.ZipFile(source) as old, open(loose, "wb") as out:
        index = b""
        count = 0
        for one in old.infolist():
            if one.filename.startswith("META-INF/") and one.filename.endswith((".SF", ".RSA", ".MF")): continue
            data = old.read(one)
            method, packed = 0, data
            if one.compress_type == zipfile.ZIP_DEFLATED:
                method, packed = 8, deflate.deflate_compress(data, 12)
                assert zlib.decompress(packed, -15) == data
            name = one.filename.encode()
            head = struct.pack("<HHHHHLLL", 20, 0x800, method, 0, 0x21, zlib.crc32(data), len(packed), len(data))
            index += b"PK\x01\x02" + struct.pack("<H", 20) + head + struct.pack("<HHHHHLL", len(name), 0, 0, 0, 0, 0, out.tell()) + name
            out.write(b"PK\x03\x04" + head + struct.pack("<HH", len(name), 0) + name + packed)
            count += 1
        start = out.tell()
        out.write(index + b"PK\x05\x06" + struct.pack("<HHHHLLH", 0, 0, count, count, len(index), start, 0))
    subprocess.run([tools + "/zipalign", "-f", "-p", "4", loose, target], check=True)
subprocess.run([tools + "/apksigner", "sign", "--ks", key, "--ks-pass", "pass:android", "--ks-key-alias", "androiddebugkey", "--key-pass", "pass:android", "--min-sdk-version", "26", target], check=True)
subprocess.run([tools + "/apksigner", "verify", "--min-sdk-version", "26", target], check=True)
with zipfile.ZipFile(source) as a, zipfile.ZipFile(target) as b:
    names = [n for n in a.namelist() if not n.startswith("META-INF/")]
    assert all(a.read(n) == b.read(n) for n in names), "a file changed"
print(f"{os.path.getsize(source) / 1e6:.1f} MB -> {os.path.getsize(target) / 1e6:.1f} MB")
