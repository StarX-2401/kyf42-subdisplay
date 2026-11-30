#!/usr/bin/env python3
"""List class names from a .dex file or an APK/JAR containing classes*.dex.

Usage: python dexlist.py <file-or-dir-with-dex> [substring-filter]
"""
import io
import os
import struct
import sys
import zipfile


def uleb128(buf, off):
    result = 0
    shift = 0
    while True:
        b = buf[off]
        off += 1
        result |= (b & 0x7F) << shift
        if not b & 0x80:
            return result, off
        shift += 7


def dex_classes(buf):
    string_ids_size, string_ids_off = struct.unpack_from('<II', buf, 0x38)
    type_ids_size, type_ids_off = struct.unpack_from('<II', buf, 0x40)
    class_defs_size, class_defs_off = struct.unpack_from('<II', buf, 0x60)
    if string_ids_size == 0 or class_defs_size == 0:
        return []
    strings = []
    for i in range(string_ids_size):
        (off,) = struct.unpack_from('<I', buf, string_ids_off + 4 * i)
        _, p = uleb128(buf, off)
        end = buf.index(b'\x00', p)
        strings.append(buf[p:end].decode('utf-8', 'replace'))
    types = [struct.unpack_from('<I', buf, type_ids_off + 4 * i)[0]
             for i in range(type_ids_size)]
    names = []
    for i in range(class_defs_size):
        (class_idx,) = struct.unpack_from('<I', buf, class_defs_off + 32 * i)
        names.append(strings[types[class_idx]].replace('/', '.').lstrip('L').rstrip(';'))
    return names


def main():
    path = sys.argv[1]
    filt = sys.argv[2].lower() if len(sys.argv) > 2 else None
    targets = []
    if os.path.isdir(path):
        for root, _, files in os.walk(path):
            for f in files:
                if f.endswith('.dex'):
                    targets.append(os.path.join(root, f))
    elif zipfile.is_zipfile(path):
        with zipfile.ZipFile(path) as z:
            for n in z.namelist():
                if n.endswith('.dex'):
                    targets.append((path, n))
    else:
        targets.append(path)

    out = []
    for t in targets:
        if isinstance(t, tuple):
            with zipfile.ZipFile(t[0]) as z:
                buf = z.read(t[1])
        else:
            with open(t, 'rb') as fh:
                buf = fh.read()
        for name in dex_classes(buf):
            if not filt or filt in name.lower():
                out.append(name)
    for n in sorted(set(out)):
        print(n)


if __name__ == '__main__':
    main()
