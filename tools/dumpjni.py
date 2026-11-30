import struct
from elftools.elf.elffile import ELFFile
from capstone import Cs, CS_ARCH_ARM, CS_MODE_THUMB

path = 'work/libandroid_runtime.so'
data = open(path, 'rb').read()
elf = ELFFile(open(path, 'rb'))
loads = []
for seg in elf.iter_segments():
    if seg['p_type'] == 'PT_LOAD':
        loads.append((seg['p_vaddr'], seg['p_vaddr'] + seg['p_filesz'], seg['p_offset']))

def off(v):
    for s, e, o in loads:
        if s <= v < e:
            return o + (v - s)
    raise ValueError(hex(v))

def u32(v):
    return struct.unpack_from('<I', data, off(v))[0]

def cstr(v):
    o = off(v)
    return data[o:o+120].split(b'\x00')[0].decode('latin1')

def dump_table(vaddr, n=16):
    for i in range(n):
        a = vaddr + 12 * i
        name, sig, fn = u32(a), u32(a + 4), u32(a + 8)
        if name == 0:
            break
        print(hex(a), cstr(name), cstr(sig) if sig else '', hex(fn))

# nativeAttach entry found at file offset 0x15a904; convert to vaddr via segment
for s, e, o in loads:
    if o <= 0x15a900 < o + (e - s):
        base = s + (0x15a900 - o)
print('table vaddr', hex(base))
dump_table(base)

def disasm(vaddr, count=160, thumb=True):
    md = Cs(CS_ARCH_ARM, CS_MODE_THUMB if thumb else CS_MODE_ARM)
    md.detail = False
    start = vaddr & ~1
    o = off(start)
    print('--- disasm', hex(start))
    for ins in md.disasm(data[o:o + count * 4], start):
        print('  %x: %-8s %s' % (ins.address, ins.mnemonic, ins.op_str))

import sys
which = sys.argv[1] if len(sys.argv) > 1 else 'map'
if which == 'map':
    disasm(0x133745)
elif which == 'attach':
    disasm(0x1334ed)
elif which == 'commit':
    disasm(0x13381d)
elif which == 'dump':
    disasm(0x13441d, 120)
