#!/usr/bin/env python3
"""Pack and unpack Lua watchfaces for the Xiaomi Smart Band 9 Pro, without the Windows compiler.

Layout, little endian:
  0x000  5a a5 34 12, at 0x10 0x800, at 0x1c 1, at 0x20 offset of the preview
  0x028  face id (text), 0x068 name (text)
  0x0ac  offset of the preview, then ten (count, offset) pairs for the tables
  0x100  one screen entry, then one 16-byte entry for each file: id, 0, offset, size
  then   the id of main.lua, the files, the preview
A file is: size (3 bytes), length of its name (1), 16 zero bytes, name, content, zeros up to a multiple of 4.
"""
import struct, sys

MAGIC = bytes.fromhex("5aa53412")
FILE_ID = 0x05000000
PREVIEW_W, PREVIEW_H = 230, 328


def pad4(b):
    return b + bytes(-len(b) % 4)


def encode_preview(bgra, w=PREVIEW_W, h=PREVIEW_H):
    if len(bgra) != w * h * 4:
        raise ValueError("preview must be %d x %d BGRA" % (w, h))
    out, i, px = bytearray(), 0, [bgra[k:k + 4] for k in range(0, len(bgra), 4)]
    while i < len(px):
        n = 1
        while n < 127 and i + n < len(px) and px[i + n] == px[i]:
            n += 1
        out += bytes([0x81 if n == 1 else n]) + px[i]
        i += n
    body = bytes.fromhex("e021a55a") + struct.pack("<I", (len(bgra) << 4) | 4) + bytes(out)
    return bytes([0, 4, 0, 0]) + struct.pack("<HHI", w, h, len(body)) + body


def decode_preview(b):
    w, h, size = struct.unpack_from("<HHI", b, 4)
    p, end, out = 20, 12 + size, bytearray()
    while p < end:
        n = b[p]
        if n & 0x80:
            n &= 0x7F
            out += b[p + 1:p + 1 + 4 * n]
            p += 1 + 4 * n
        else:
            out += b[p + 1:p + 5] * n
            p += 5
    return w, h, bytes(out)


def pack(face_id, name, files, preview):
    """files: {"lua/main.lua": bytes}; preview: 230 x 328 BGRA."""
    names = sorted(files)
    if "lua/main.lua" not in files:
        raise ValueError("lua/main.lua is missing")
    fid, title = face_id.encode("ascii"), name.encode("utf-8")
    if len(fid) != 9 or not fid.isdigit():
        raise ValueError("the id must have nine digits")
    if len(title) > 63:
        raise ValueError("the name is too long")
    table = 0x110
    main_at = table + 16 * len(names)
    at, entries, blobs = main_at + 16, [], []
    for i, n in enumerate(names):
        data, path = files[n], n.encode("utf-8")
        if len(data) >= 1 << 24 or len(path) > 255:
            raise ValueError("file too large: " + n)
        blob = struct.pack("<I", len(data) | len(path) << 24) + bytes(16) + path + data
        entries.append(struct.pack("<IIII", FILE_ID | i, 0, at, len(blob)))
        blobs.append(pad4(blob))
        at += len(blobs[-1])
    head = bytearray(0x110)
    head[0:4] = MAGIC
    struct.pack_into("<I", head, 0x10, 0x800)
    struct.pack_into("<I", head, 0x1C, 1)
    struct.pack_into("<I", head, 0x20, at)
    head[0x28:0x28 + 9] = fid
    head[0x68:0x68 + len(title)] = title
    struct.pack_into("<I", head, 0xAC, at)
    counts = [(1, 0x100), (0, table), (0, table), (0, table), (0, table), (len(names), table)] + [(0, main_at)] * 4
    for i, pair in enumerate(counts):
        struct.pack_into("<II", head, 0xB0 + 8 * i, *pair)
    struct.pack_into("<IIII", head, 0x100, 0, 0, main_at, 16)
    main = struct.pack("<IIII", FILE_ID | names.index("lua/main.lua"), 0, 0, 0)
    return bytes(head) + b"".join(entries) + main + b"".join(blobs) + pad4(encode_preview(preview))


def unpack(b):
    if b[:4] != MAGIC:
        raise ValueError("not a watchface")
    count, table = struct.unpack_from("<II", b, 0xB0 + 40)
    files = {}
    for i in range(count):
        _, _, at, _ = struct.unpack_from("<IIII", b, table + 16 * i)
        v = struct.unpack_from("<I", b, at)[0]
        size, n = v & 0xFFFFFF, v >> 24
        path = b[at + 20:at + 20 + n].decode("utf-8")
        files[path] = b[at + 20 + n:at + 20 + n + size]
    text = lambda o, n: b[o:o + n].split(b"\0")[0].decode("utf-8")
    w, h, preview = decode_preview(b[struct.unpack_from("<I", b, 0x20)[0]:])
    return text(0x28, 64), text(0x68, 64), files, preview, (w, h)
