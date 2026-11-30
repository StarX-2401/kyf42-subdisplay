#!/usr/bin/env python3
"""Capture the Kyocera sub-display framebuffer via `dumpsys subdisplay --dumplog` and save a PNG.

Usage: python tools/subdump.py out.png [--scale 4]
"""
import os
import re
import struct
import subprocess
import sys
import zlib

SERIAL = os.environ.get("ANDROID_SERIAL")
ADB = ["adb"] + (["-s", SERIAL] if SERIAL else [])
W, H = 128, 36


def adb_shell(cmd):
    return subprocess.run(ADB + ["shell", cmd], capture_output=True, text=True, errors="replace").stdout


def png_gray(path, w, h, rows, scale=4):
    """rows: list of bytes, one per pixel, 0..255."""
    big_w, big_h = w * scale, h * scale
    raw = bytearray()
    for y in range(big_h):
        raw.append(0)
        src = rows[(y // scale)]
        for x in range(big_w):
            raw.append(src[x // scale])

    def chunk(tag, payload):
        c = struct.pack(">I", len(payload)) + tag + payload
        return c + struct.pack(">I", zlib.crc32(tag + payload) & 0xFFFFFFFF)

    ihdr = struct.pack(">IIBBBBB", big_w, big_h, 8, 0, 0, 0, 0)
    data = (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", ihdr)
            + chunk(b"IDAT", zlib.compress(bytes(raw), 9)) + chunk(b"IEND", b""))
    with open(path, "wb") as f:
        f.write(data)


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "subdump.png"
    scale = 4
    if "--scale" in sys.argv:
        scale = int(sys.argv[sys.argv.index("--scale") + 1])

    subprocess.run(ADB + ["logcat", "-c"], capture_output=True)
    adb_shell("dumpsys subdisplay --dumplog")
    log = subprocess.run(ADB + ["logcat", "-d"], capture_output=True, text=True, errors="replace").stdout

    data = bytearray()
    for line in log.splitlines():
        if "nativeDumpToLog:" not in line:
            continue
        hexpart = line.split("nativeDumpToLog:", 1)[1].strip()
        data.extend(bytes.fromhex(hexpart))
    if len(data) < W * H * 2:
        print("short dump:", len(data), "bytes")
        return 1
    data = data[:W * H * 2]

    rows = []
    for y in range(H):
        row = bytearray()
        for x in range(W):
            off = (y * W + x) * 2
            val = data[off] | (data[off + 1] << 8)
            # 565 -> luma-ish, monochrome panel shows white for FF FF
            r = (val >> 11) & 0x1F
            g = (val >> 5) & 0x3F
            b = val & 0x1F
            lum = (r * 255 // 31 + g * 255 // 63 + b * 255 // 31) // 3
            row.append(lum)
        rows.append(bytes(row))

    png_gray(out, W, H, rows, scale)
    print("wrote", out, "from", len(data), "bytes")
    # ascii preview
    for row in rows[::2]:
        print("".join("#" if v > 96 else ("+" if v > 32 else ".") for v in row[::1]))
    return 0


if __name__ == "__main__":
    sys.exit(main())
