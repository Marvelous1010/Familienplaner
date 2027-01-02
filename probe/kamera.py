#!/usr/bin/env python3
"""Nachgebaute Kamera für die Probe: liefert ein Testbild über RTSP wie eine echte (Anmeldung mit Digest, alles über eine Verbindung), auf Wunsch H.264 oder H.265. Nichts Echtes: erfundener Code.
Aufruf: kamera.py <Ordner mit klein.264 …> [Port] [Art: 264|265]   ·   Nach fünf falschen Codes sperrt sie sich, wie eine echte."""
import base64, hashlib, os, re, secrets, socketserver, struct, sys, threading, time
CODE = 'PROBEX'; md5 = lambda s: hashlib.md5(s.encode()).hexdigest(); FALSCH = {}; PROTOKOLL = []
def teile(d):
    r = [x for x in re.split(b'\0\0\0?\1', d) if x]; return r
def bilder(d, h265):
    """zerlegt in Bilder: [(NALs, voll)]"""
    L, akt, hat = [], [], False
    for n in teile(d):
        a = (n[0] >> 1) & 63 if h265 else n[0] & 31; vcl = a < 32 if h265 else 1 <= a <= 5; erst = vcl and (n[2] & 128 if h265 else n[1] & 128)
        if hat and (erst or not vcl): L.append(akt); akt, hat = [], False
        akt.append(n); hat = hat or vcl
    if akt: L.append(akt)
    return L
class K(socketserver.BaseRequestHandler):
    def handle(s):
        f = s.request.makefile('rb'); nonce = secrets.token_hex(16); s.lauf = False; lock = threading.Lock(); art = s.server.art; h265 = art == '265'
        def sag(code, cseq, kopf='', text=''): b = ('RTSP/1.0 %s\r\nCSeq: %s\r\nServer: Probe\r\n%s%s\r\n%s' % (code, cseq, kopf, 'Content-Length: %d\r\n' % len(text) if text else '', text)).encode(); lock.acquire(); s.request.sendall(b); lock.release()
        while True:
            z = f.readline()
            if not z: s.lauf = False; return
            if z[:1] == b'$' or not z.strip(): continue
            was, url, _ = z.decode().split(); k = {}
            while True:
                y = f.readline().decode().strip()
                if not y: break
                a, b = y.split(':', 1); k[a.lower()] = b.strip()
            c = k.get('cseq', '0'); PROTOKOLL.append(was + ' ' + re.sub(r'rtsp://[^/]*', '', url)); w = k.get('authorization', ''); g = lambda n: (re.search(n + r'="([^"]*)"', w) or ['', ''])[1]
            if FALSCH.get(s.server.port, 0) >= 5: sag('403 Forbidden', c); continue
            if g('response') != md5(md5('admin:Kamera:' + CODE) + ':' + nonce + ':' + md5(was + ':' + url)) or g('uri') != url:
                if w: FALSCH[s.server.port] = FALSCH.get(s.server.port, 0) + 1
                sag('401 Unauthorized', c, 'WWW-Authenticate: Digest realm="Kamera", nonce="%s", stale="FALSE"\r\nWWW-Authenticate: Basic realm="Kamera"\r\n' % nonce); continue
            m = re.search(r'/ch1/(main|sub)', url)
            if not m: sag('404 Not Found', c); continue
            d = s.server.d[m[1]]; B = bilder(d, h265); P = {}
            for n in teile(d)[:8]: P.setdefault((n[0] >> 1) & 63 if h265 else n[0] & 31, base64.b64encode(n).decode())
            if was == 'DESCRIBE':
                fm = 'sprop-vps=%s;sprop-sps=%s;sprop-pps=%s' % (P[32], P[33], P[34]) if h265 else 'packetization-mode=1;sprop-parameter-sets=%s,%s' % (P[7], P[8])
                if s.server.stumm: fm = ''
                sag('200 OK', c, 'Content-Base: %s/\r\nContent-Type: application/sdp\r\n' % url, 'v=0\r\no=- 1 1 IN IP4 0.0.0.0\r\ns=Probe\r\nt=0 0\r\na=control:*\r\nm=video 0 RTP/AVP 96\r\na=rtpmap:96 H%s/90000\r\n%sa=control:trackID=1\r\nm=audio 0 RTP/AVP 8\r\na=rtpmap:8 PCMA/8000\r\na=control:trackID=2\r\n' % (art, 'a=fmtp:96 %s\r\n' % fm if fm else ''))
            elif was == 'SETUP': sag('200 OK', c, 'Session: 4711;timeout=60\r\nTransport: RTP/AVP/TCP;unicast;interleaved=0-1\r\n')
            elif was == 'PLAY': sag('200 OK', c, 'Session: 4711\r\n'); s.lauf = True; threading.Thread(target=s.sende, args=(B, h265, lock), daemon=True).start()
            else: sag('200 OK', c, 'Session: 4711\r\n')
    def sende(s, B, h265, lock):
        seq, ts, t0, i = secrets.randbelow(65536), 2 ** 32 - 90000 * 2, time.time(), 0
        def p(d, ende):
            nonlocal seq
            r = struct.pack('>BBHII', 128, 96 | (128 if ende else 0), seq, ts % 2 ** 32, 7) + d; seq = (seq + 1) % 65536; lock.acquire(); s.request.sendall(b'$\0' + struct.pack('>H', len(r)) + r); lock.release()
        try:
            while s.lauf:
                bild = B[i % len(B)]
                for j, n in enumerate(bild):
                    letzt = j == len(bild) - 1
                    if len(n) <= 1400: p(n, letzt); continue
                    k = 2 if h265 else 1; d = n[k:]; q = [d[x:x + 1380] for x in range(0, len(d), 1380)]; a = (n[0] >> 1) & 63 if h265 else n[0] & 31
                    for x, y in enumerate(q):
                        fu = a | (128 if x == 0 else 0) | (64 if x == len(q) - 1 else 0); kopf = bytes([n[0] & 0x81 | 49 << 1, n[1], fu]) if h265 else bytes([n[0] & 0xE0 | 28, fu]); p(kopf + y, letzt and x == len(q) - 1)
                i += 1; ts += 6000; time.sleep(max(0, t0 + i / 15 - time.time()))
        except OSError: pass
class S(socketserver.ThreadingTCPServer): allow_reuse_address = True; daemon_threads = True
def start(ordner, port, art='264', stumm=False):
    v = S(('0.0.0.0', port), K); v.art, v.port, v.stumm = art, port, stumm; v.d = {x: open('%s/%s.%s' % (ordner, n, art), 'rb').read() for x, n in (('sub', 'klein'), ('main', 'gross'))}; threading.Thread(target=v.serve_forever, daemon=True).start(); return v
if __name__ == '__main__': start(sys.argv[1], int(sys.argv[2]) if len(sys.argv) > 2 else 8554, sys.argv[3] if len(sys.argv) > 3 else '264'); threading.Event().wait()
