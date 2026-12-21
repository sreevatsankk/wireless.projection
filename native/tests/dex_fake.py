#!/usr/bin/env python3
"""Host-only helpers for lp_subnet_test.sh. No firmware needed: the dex files are made here.

  dex_fake.py make OUT [--odex] STRING...   a dex with these strings (sorted, valid Adler-32 and SHA-1), in an odex
                                            wrapper with --odex (the dex at offset 40, as on the unit)
  dex_fake.py check FILE                    the dex's strings, one per line, after "ok": the Adler-32 matches and the
                                            strings are sorted and unique (exit 1 otherwise)
  dex_fake.py diff A B                      the offsets where A and B differ, one per line (same size only)
  dex_fake.py hd [-b BASE] [-c COUNT] FILE  the unit's toolbox hd: "<offset>: hh ... s <sum>" per 16 bytes, "sum <total>"
  dex_fake.py grep-b PATTERN FILE           the unit's toolbox `grep -abo -F`: each match, after the offset of its line
"""
import hashlib
import struct
import sys
import zlib


def uleb(n):
    out = bytearray()
    while True:
        b = n & 0x7F
        n >>= 7
        out.append(b | (0x80 if n else 0))
        if not n:
            return bytes(out)


def make(path, odex, strings):
    strings = sorted(set(strings), key=lambda s: s.encode("utf-16-be"))
    header = 0x70
    ids = header
    data = ids + 4 * len(strings)
    blob, offs = bytearray(), []
    for s in strings:
        offs.append(data + len(blob))
        raw = s.encode("utf-8")
        blob += uleb(len(s)) + raw + b"\0"
    size = data + len(blob)
    dex = bytearray(size)
    dex[0:8] = b"dex\n035\0"
    struct.pack_into("<II", dex, 32, size, header)
    struct.pack_into("<I", dex, 40, 0x12345678)
    struct.pack_into("<II", dex, 56, len(strings), ids)
    for i, o in enumerate(offs):
        struct.pack_into("<I", dex, ids + 4 * i, o)
    dex[data:] = blob
    dex[12:32] = hashlib.sha1(dex[32:]).digest()
    struct.pack_into("<I", dex, 8, zlib.adler32(bytes(dex[12:])) & 0xFFFFFFFF)
    if odex:
        opt = bytearray(40)
        opt[0:8] = b"dey\n036\0"
        struct.pack_into("<II", opt, 8, 40, size)
        dex = opt + dex + b"\0" * 24  # deps and optimisation data follow the dex on the unit
    open(path, "wb").write(dex)


def dex_of(b):
    off = struct.unpack_from("<I", b, 8)[0] if b[:4] == b"dey\n" else 0
    size = struct.unpack_from("<I", b, off + 32)[0]
    return off, size


def check(path):
    b = open(path, "rb").read()
    off, size = dex_of(b)
    want = struct.unpack_from("<I", b, off + 8)[0]
    got = zlib.adler32(b[off + 12: off + size]) & 0xFFFFFFFF
    n, ids = struct.unpack_from("<II", b, off + 56)
    strings = []
    for i in range(n):
        p = off + struct.unpack_from("<I", b, off + ids + 4 * i)[0]
        while b[p] & 0x80:
            p += 1
        p += 1
        strings.append(b[p: b.index(b"\0", p)].decode("utf-8"))
    keys = [s.encode("utf-16-be") for s in strings]
    bad = []
    if got != want:
        bad.append(f"checksum {want:08x}, computed {got:08x}")
    if keys != sorted(set(keys)):
        bad.append("strings not sorted and unique")
    print("\n".join(["ok" if not bad else "bad: " + "; ".join(bad)] + strings))
    return 1 if bad else 0


def diff(a, b):
    x, y = open(a, "rb").read(), open(b, "rb").read()
    if len(x) != len(y):
        print(f"size {len(x)} != {len(y)}")
        return 1
    print("\n".join(str(i) for i in range(len(x)) if x[i] != y[i]))
    return 0


def hd(args):
    base, count = 0, 0
    while args[0] in ("-b", "-c"):
        v = int(args[1], 0)
        base, count = (v, count) if args[0] == "-b" else (base, v)
        args = args[2:]
    b = open(args[0], "rb").read()[base:]
    if count:
        b = b[:count]
    total = 0
    for i in range(0, len(b), 16):
        row = b[i:i + 16]
        total += sum(row)
        print(f"{base + i:08x}: " + "".join(f"{c:02x} " for c in row) + f"s {sum(row):x}")
    print(f"sum {total:x}")
    return 0


def grep_b(pattern, path):
    b, p = open(path, "rb").read(), pattern.encode()
    i = b.find(p)
    while i >= 0:
        line = b.rfind(b"\n", 0, i) + 1
        print(f"{line}:{pattern}")
        i = b.find(p, i + len(p))
    return 0


def main(a):
    if a[:1] == ["make"] and len(a) >= 3:
        odex = "--odex" in a[2:]
        make(a[1], odex, [s for s in a[2:] if s != "--odex"])
        return 0
    if a[:1] == ["check"] and len(a) == 2:
        return check(a[1])
    if a[:1] == ["diff"] and len(a) == 3:
        return diff(a[1], a[2])
    if a[:1] == ["hd"]:
        return hd(a[1:])
    if a[:1] == ["grep-b"] and len(a) == 3:
        return grep_b(a[1], a[2])
    sys.exit(__doc__)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
