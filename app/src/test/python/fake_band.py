"""A pretend band on a local port: checks the login with its own cryptography, then takes a watchface. Modes: normal, installed, keeps, full, low, many, busy, slow, nospace, walk (shows the watchface already; every wish to show it again is "wake"), cut (as walk, but the link breaks with the first weather), pull (as walk, but the link breaks at once). With old- in front it speaks the first version of the protocol, as a Redmi Watch 4; mute- is the same, but says no version."""
import hmac, hashlib, os, socket, struct, sys, zlib
from cryptography.hazmat.primitives.ciphers import Cipher, algorithms, modes
from cryptography.hazmat.primitives.ciphers.aead import AESCCM
SECRET = bytes(range(16)); mode = sys.argv[1]; MUTE = mode.startswith('mute-'); OLD = MUTE or mode.startswith('old-'); mode = mode.split('-')[-1]; ALL = [a.encode() for a in sys.argv[2:] or ['167000001']]; FACE = ALL[0]; WINDOW = 5; CHUNK = 4096 if mode == 'slow' else 1000; FREE = 1000 if mode in ('nospace', 'installed') else 9_500_000; RESUME = 1500 if mode == 'slow' else 0
def crc(d):
    c = 0
    for b in d:
        for j in range(8):
            c <<= 1
            if ((c >> 16) & 1) ^ ((b >> j) & 1): c ^= 0x8005
            c &= 0x1ffff
    return int(format(c & 0xffff, '016b')[::-1], 2)
assert crc(b'123456789') == 0xBB3D
def vi(v):
    o = b''
    while v > 127: o += bytes([v & 127 | 128]); v >>= 7
    return o + bytes([v])
N = lambda f, v: vi(f << 3) + vi(v)
B = lambda f, v: vi(f << 3 | 2) + vi(len(v)) + v
def parse(d):
    r, i = [], 0
    def nx():
        nonlocal i
        v = s = 0
        while True:
            b = d[i]; i += 1; v |= (b & 127) << s; s += 7
            if b < 128: return v
    while i < len(d):
        t = nx()
        if t & 7 == 0: r.append((t >> 3, nx()))
        elif t & 7 == 2: n = nx(); r.append((t >> 3, d[i:i+n])); i += n
        elif t & 7 == 5: r.append((t >> 3, d[i:i+4])); i += 4
        elif t & 7 == 1: r.append((t >> 3, d[i:i+8])); i += 8
        else: raise SystemExit('bad field')
    return r
one = lambda m, f: next(v for k, v in m if k == f)
h = lambda k, d: hmac.new(k, d, hashlib.sha256).digest()
srv = socket.create_server(('127.0.0.1', 0)); print(srv.getsockname()[1], flush=True)
c, _ = srv.accept(); f = c.makefile('rb')
assert f.read(11) == bytes.fromhex('badcfe' '00' 'c0' '0300' '000000' 'ef')
if not MUTE: c.sendall(bytes.fromhex('badcfe' '00' '80' '0400' '000000' + ('01' if OLD else '02') + 'ef'))
c.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
f = c.makefile('rb', buffering=0)
seq = 0; faces = [b'365'] + ([FACE] if mode in ('installed', 'keeps', 'walk', 'cut', 'pull') else []); keys = None; expect = 0; lost = [3, 300]; log = []
want = None; got = b''; count = 0; held = 0; sets = 0; shown = faces[-1]; places = [(b'accu:5', b'Home'), (b'accu:167167', b'Old'), (b'accu:167167', b'Older')]
zz = lambda v: (v >> 1) ^ -(v & 1)
def ctr(k, d):
    e = Cipher(algorithms.AES(k), modes.CTR(k)).encryptor(); return e.update(d) + e.finalize()
def pkt(t, s, b):
    if not OLD: c.sendall(b'\xa5\xa5' + struct.pack('<BBHH', t, s, len(b), crc(b)) + b)
def reply(m, enc=True):
    global seq
    if OLD:
        if enc: m = AESCCM(keys[0:16], tag_length=4).encrypt(keys[32:36] + bytes(8), m, None)
        c.sendall(b'\xba\xdc\xfe\x01\x80' + struct.pack('<HBBB', len(m) + 3, 2, seq & 255, 1 if enc else 2) + m + b'\xef'); seq += 1; return
    pkt(3, seq & 255, b'\x01' + (b'\x02' + ctr(keys[0:16], m) if enc else b'\x01' + m)); seq += 1
def take(n):
    b = b''
    while len(b) < n:
        try: p = f.read(n - len(b))
        except ConnectionResetError: p = b''
        if not p: return b
        b += p
    return b
one_forecast = lambda w: parse(one(w, 2))
turn = 0
def old_packet():
    """As the new ones: channel, 1 for plain or 2 for encrypted, content. It is decrypted already."""
    global expect, turn
    head = take(7)
    if len(head) < 7: return None
    assert head[:3] == b'\xba\xdc\xfe' and head[4] == 0x80; n = struct.unpack('<H', head[5:])[0]; b = take(n + 1)
    assert b[-1] == 0xef and b[0] == 2 and b[1] == expect & 255; expect += 1; kind, d = b[2], b[3:-1]
    if head[3] == 2 and kind == 2: return b'\x01\x01' + d
    assert kind == 1
    if head[3] == 5: return b'\x02\x01' + AESCCM(keys[16:32], tag_length=4).decrypt(keys[36:40] + bytes(8), d, None)
    assert head[3] == 2; turn += 1; assert struct.unpack('<H', d[:2])[0] == turn
    return b'\x01\x02' + AESCCM(keys[16:32], tag_length=4).decrypt(keys[36:40] + bytes(4) + struct.pack('<I', turn), d[2:], None)
while True:
    if OLD: t = s = 0; b = old_packet()
    if OLD and b is None: break
    head = b'' if OLD else take(8)
    if not OLD and len(head) < 8: break
    if not OLD: t, s, n, k = struct.unpack('<BBHH', head[2:]); b = take(n); assert head[:2] == b'\xa5\xa5' and crc(b) == k
    if t == 2:
        assert b[0] == 1 and n == 22
        pkt(2, 0, bytes.fromhex('02 01 0300 010000 02 0200 00fc 03 0200') + struct.pack('<H', WINDOW) + bytes.fromhex('04 0200 1027')); continue
    if not OLD and (t != 3 or s != expect & 255): continue
    if not OLD and lost and expect == lost[0]: lost.pop(0); held = 0; pkt(0, s, b''); continue  # pretends that it did not arrive
    if not OLD: expect += 1
    if b[0] == 2:
        assert b[1] == 1 and want
        total, i = struct.unpack('<HH', b[2:6]); assert i == count + 1 and len(b) <= CHUNK + 2 * OLD; count = i; got += b[6:]; held += 1
        if held == WINDOW or i == total: pkt(1, s, b''); held = 0
        if i == total:
            assert zlib.crc32(got[:-4]) == struct.unpack('<I', got[-4:])[0]
            assert got[0] == 0 and got[1] == 16 and got[2:18] == want[0] and struct.unpack('<I', got[18:22])[0] == want[1]
            whole = bytes(RESUME) + got[22:-4]
            assert len(whole) == want[1] and (RESUME or hashlib.md5(whole).digest() == want[0]); faces.append(FACE); log.append('face %d' % len(whole))
        continue
    pkt(1, s, b'')
    m = parse(ctr(keys[16:32], b[2:]) if b[1] == 2 and not OLD else b[2:]); ty, su = one(m, 1), one(m, 2)
    if (ty, su) == (1, 26):
        mine = one(parse(one(parse(one(m, 3)), 30)), 1); theirs = os.urandom(16); key = h(mine + theirs, SECRET)
        a = h(key, b'miwear-auth\x01'); keys = a + h(key, a + b'miwear-auth\x02')
        reply(N(1, 1) + N(2, 26) + B(3, B(31, B(1, theirs) + B(2, h(keys[:16], theirs + mine)))), False)
    elif (ty, su) == (1, 27):
        st = parse(one(parse(one(m, 3)), 32)); assert one(st, 1) == h(keys[16:32], mine + theirs)
        info = parse(AESCCM(keys[16:32], tag_length=4).decrypt(keys[36:40] + bytes(8), one(st, 2), None)); assert one(info, 5) == b'EN' and one(info, 4) == 224
        log.append('login'); reply(N(1, 1) + N(2, 27) + B(3, N(8, 1) + B(33, N(1, 1) + N(2, 0xf7efff3f))), False)
        reply(N(1, 2) + N(2, 78) + B(4, B(48, N(1, 1))))  # something nobody asked for
    elif (ty, su) == (2, 62):
        if mode != 'slow': reply(N(1, 2) + N(2, 62) + B(4, B(44, N(1, 15_000_000 - FREE) + N(2, 15_000_000))))
    elif (ty, su) == (2, 1): reply(N(1, 2) + N(2, 1) + B(4, B(2, B(1, N(1, 81) + N(2, 2)))))
    elif (ty, su) == (4, 0):
        reply(N(1, 4) + N(2, 0) + B(6, B(1, b''.join(B(1, B(1, i) + B(2, b'x') + N(3, int(i == shown)) + N(4, 1)) for i in faces))))
        if mode == 'pull': c.shutdown(socket.SHUT_RDWR); break
    elif (ty, su) == (4, 4):
        p = parse(one(parse(one(m, 6)), 6)); FACE = one(p, 1); assert FACE in ALL; size = one(p, 2); got = b''; count = held = 0
        status = 2 if FACE in faces else {'full': 3, 'low': 4, 'many': 7}.get(mode, 0)
        log.append('start %d' % status); reply(N(1, 4) + N(2, 4) + B(6, N(5, status)))
    elif (ty, su) == (4, 2):
        assert one(parse(one(m, 6)), 2) == FACE; ok = mode != 'keeps'
        if ok: faces.remove(FACE)
        log.append('delete'); reply(N(1, 4) + N(2, 2) + B(6, N(4, int(ok))))
    elif (ty, su) == (22, 0):
        p = parse(one(parse(one(m, 24)), 1)); assert one(p, 1) == 16 and one(p, 3) == size; want = (one(p, 2), size)
        reply(N(1, 22) + N(2, 0) + B(24, B(2, B(1, want[0]) + N(2, int(mode == 'busy')) + N(4, RESUME) + (b'' if mode == 'slow' else N(5, CHUNK)))))
    elif (ty, su) == (4, 1):
        sets += 1; ok = one(parse(one(m, 6)), 2) in faces and (mode != 'slow' or sets > 2)
        again = ok and one(parse(one(m, 6)), 2) == shown and mode in ('walk', 'cut')
        if ok: shown = one(parse(one(m, 6)), 2)
        log.append('wake' if again else 'set %d' % ok)
        reply(N(1, 4) + N(2, 1) + B(6, N(4, int(ok))))
    elif (ty, su) == (10, 5): reply(N(1, 10) + N(2, 5) + B(12, B(4, b''.join(B(1, B(1, a) + B(2, b)) for a, b in places))))
    elif ty == 10:
        w = parse(one(m, 12))
        if su == 7:
            p = parse(one(w, 5)); assert one(p, 1).startswith(b'accu:'); places.append((one(p, 1), one(p, 2)))
        elif su == 6:
            new = [(one(parse(v), 1), one(parse(v), 2)) for k, v in parse(one(w, 4))]
            assert new[0][0] == b'accu:167167' and {a for a, _ in new} == {a for a, _ in places} and len({a for a, _ in new}) == len(new); places = new
        elif su == 0:
            n = parse(one(w, 1)); t = parse(one(n, 3)); assert one(t, 1) == chr(8451).encode() and all(any(k == j for k, _ in n) for j in range(1, 10)) and one(n, 2) <= 33
            assert places[0][0] == one(parse(one(n, 1)), 4), 'the weather of a place that is not the first'
            u = zz(one(parse(one(n, 6)), 2))
            if u >= 40: a = zz(one(parse(one(n, 7)), 2)); d = zz(one(parse(one(n, 4)), 2)); log.append('place %d/%d/%d/%d' % (a, u, zz(one(t, 2)), d)); continue
            log.append('weather %d' % zz(one(t, 2)))
            if mode == 'cut': c.shutdown(socket.SHUT_RDWR); break
        elif log[-1].startswith('place'): assert one(parse(one(one_forecast(w), 1)), 4) == places[0][0]
        else:
            e = [parse(v) for k, v in parse(one(parse(one(w, 2)), 2))]; r = [parse(one(x, 3)) for x in e]
            log.append(('days' if su == 1 else 'hours') + ''.join(' %d' % zz(one(x, 2)) for x in r))
    elif (ty, su) == (16, 2):
        g = parse(one(parse(one(m, 18)), 3)); assert one(g, 1) > 1_600_000_000; log.append('here %.4f %.4f' % (struct.unpack('<d', one(g, 3))[0], struct.unpack('<d', one(g, 2))[0]))
    else: log.append('unknown %d/%d' % (ty, su))
print('; '.join(log))
