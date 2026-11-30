import struct, sys
from elftools.elf.elffile import ELFFile
from capstone import Cs, CS_ARCH_ARM, CS_MODE_ARM

path = 'work/libandroid_runtime.so'
data = open(path, 'rb').read()
elf = ELFFile(open(path, 'rb'))

loads = []
for seg in elf.iter_segments():
    if seg['p_type'] == 'PT_LOAD':
        loads.append((seg['p_vaddr'], seg['p_vaddr'] + seg['p_filesz'], seg['p_offset']))

def off(vaddr):
    for start, end, off_ in loads:
        if start <= vaddr < end:
            return off_ + (vaddr - start)
    raise ValueError(hex(vaddr))

def u32(vaddr):
    return struct.unpack_from('<I', data, off(vaddr))[0]

# find string vaddrs
strs = {}
needles = [b'nativeAttach\0', b'nativeMapAshmem\0', b'nativeCommit\0', b'nativeEnable\0', b'nativeGetDump\0']
for n in needles:
    i = data.find(n)
    if i < 0:
        print('missing', n)
        continue
    # find vaddr for file offset i
    for start, end, off_ in loads:
        if off_ <= i < off_ + (end - start):
            strs[n[:-1].decode()] = start + (i - off_)

# JNINativeMethod = { const char* name; const char* signature; void* fnPtr; }
# search all PT_LOAD file ranges for the name pointer
sec = elf.get_section_by_name('.data.rel.ro')
if sec is None:
    sec = elf.get_section_by_name('.data')
# search whole file for u32 == name vaddr
for name, v in strs.items():
    needle = struct.pack('<I', v)
    start_i = 0
    found = []
    while True:
        j = data.find(needle, start_i)
        if j < 0:
            break
        found.append(j)
        start_i = j + 4
    print(name, 'strvaddr', hex(v), 'refs at file offs', [hex(x) for x in found][:10])
    for j in found:
        # candidate table entry start = j; name, sig, fn
        try:
            sigv = struct.unpack_from('<I', data, j + 4)[0]
            fnv = struct.unpack_from('<I', data, j + 8)[0]
        except Exception:
            continue
        # is sig a valid string pointer?
        try:
            o = off(sigv)
        except Exception:
            continue
        s = data[o:o+80].split(b'\x00')[0]
        if not s.startswith(b'('):
            continue
        print('   table@', hex(j), 'sig=', s[:40], 'fn=', hex(fnv), 'fileoff=', hex(off(fnv)) if fnv else '')
