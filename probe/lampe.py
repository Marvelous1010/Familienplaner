#!/usr/bin/env python3
"""Nachgebaute Tapo-Lampen für die Probe: antworten auf die Suche im WLAN (UDP 20002) und auf Befehle – in beiden Sprachen, KLAP und TPAP, so streng wie eine echte Lampe
(jede Anfrage braucht die nächste Nummer, nur eine Anmeldung zur Zeit). Nichts Echtes: erfundenes Konto, erfundene Geräte.
Aufruf: lampe.py [Adresse, an der die Lampen lauschen]   ·   Steuern: http://127.0.0.1:8799/stand und POST /setz { "id": …, … }"""
import base64, hashlib, hmac, json, os, secrets, socket, struct, sys, threading, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse
from cryptography.hazmat.primitives import padding
from cryptography.hazmat.primitives.ciphers import Cipher, algorithms, modes
from cryptography.hazmat.primitives.ciphers.aead import AESCCM
MAIL, PASSWORT = 'probe@example.org', 'Probe-Passwort 1'
sha1 = lambda *t: hashlib.sha1(b''.join(t)).digest(); sha256 = lambda *t: hashlib.sha256(b''.join(t)).digest(); hm = lambda k, d: hmac.new(k, d, hashlib.sha256).digest(); b64 = lambda b: base64.b64encode(b).decode(); vb = base64.b64decode
def hkdf(ikm, salz, info, n):
    k, t, r = hm(salz or b'\0' * 32, ikm), b'', b''
    for i in range(1, n // 32 + 2): t = hm(k, t + info + bytes([i])); r += t
    return r[:n]
# Kurve P-256, langsam und schlicht
P = 0xffffffff00000001000000000000000000000000ffffffffffffffffffffffff; N = 0xffffffff00000000ffffffffffffffffbce6faada7179e84f3b9cac2fc632551; B = 0x5ac635d8aa3a93e7b3ebbd55769886bc651d06b0cc53b0f63bce3c3e27d2604b
G = (0x6b17d1f2e12c4247f8bce6e563a440f277037d812deb33a0f4a13945d898c296, 0x4fe342e2fe1a7f9b8ee7eb4a7c0f9e162bce33576b315ececbb6406837bf51f5)
def plus(a, b):
    if a is None or b is None: return a or b
    if a[0] == b[0]:
        if (a[1] + b[1]) % P == 0: return None
        s = (3 * a[0] * a[0] - 3) * pow(2 * a[1], -1, P) % P
    else: s = (b[1] - a[1]) * pow(b[0] - a[0], -1, P) % P
    x = (s * s - a[0] - b[0]) % P; return x, (s * (a[0] - x) - a[1]) % P
def mal(q, k):
    r = None
    while k: r = plus(r, q) if k & 1 else r; q = plus(q, q); k >>= 1
    return r
minus = lambda q: (q[0], P - q[1]); roh = lambda q: b'\4' + q[0].to_bytes(32, 'big') + q[1].to_bytes(32, 'big')
def kurz(h): b = bytes.fromhex(h); x = int.from_bytes(b[1:], 'big'); y = pow((x * x * x - 3 * x + B) % P, (P + 1) // 4, P); return x, y if y & 1 == b[0] & 1 else P - y
M, NN = kurz('02886e2f97ace46e55ba9dd7242579f2993b64e16ef3dcab95afd497333d8fa12f'), kurz('03d8bbd6c639c62937b04d997f38c3770719c629d7014d49a24b4f98baa1292b49')

class Lampe:
    def __init__(s, id, name, modell, port, sprache, **z):
        s.id, s.name, s.modell, s.port, s.sprache, s.s = id, name, modell, port, sprache, threading.Lock(); s.mail, s.pw, s.fehl, s.strom, s.protokoll, s.k, s.t, s.offen, s.anmeldungen, s.faul = MAIL, PASSWORT, 0, True, [], {}, {}, None, 0, 0
        farbe = modell[:3] in ('L53', 'L63', 'L43', 'L90', 'L92', 'L93'); s.z = {'device_on': False, 'brightness': 60, **({'hue': 0, 'saturation': 100, 'color_temp': 2700} if farbe else {}), 'color_temp_range': [2500, 6500] if farbe else [2700, 2700], **z}; s.art = 'SMART.TAPOPLUG' if modell[0] == 'P' else 'SMART.TAPOBULB'
        if modell[0] == 'P': s.z = {'device_on': False}
        if modell == 'L530': s.z.update(dynamic_light_effect_enable=False, dynamic_light_effect_id='L1')
        s.kinder = None
        if modell == 'H100': s.art = 'SMART.TAPOHUB'; s.z = {}; s.kinder = [{'device_id': 'kind1', 'model': 'S220', 'type': 'SMART.TAPOSWITCH', 'category': 'subg.plugswitch.switch', 'nickname': b64(b'Bad'), 'device_on': False, 'mac': 'AABBCC', 'status': 'online'}, {'device_id': 'kind2', 'model': 'T310', 'type': 'SMART.TAPOSENSOR', 'category': 'subg.trigger.temp-hmdt-sensor', 'nickname': b64(b'Klima'), 'status': 'online'}]
        if modell.startswith('L9'): s.z['color_temp_range'] = [9000, 9000]; s.z['lighting_effect'] = {'brightness': 100, 'custom': 0, 'display_colors': [[198, 84, 100]], 'enable': 1, 'id': 'TapoStrip_x', 'name': 'Ocean'}
    def auth(s): return sha256(sha1(s.mail.encode()), sha1(s.pw.encode()))
    def meldung(s):
        r = {'device_id': s.id, 'owner': hashlib.md5(s.mail.encode()).hexdigest().upper(), 'device_type': s.art, 'device_model': s.modell + '(EU)', 'ip': '192.168.178.77', 'mac': 'AA-BB-CC-00-00-01', 'is_support_iot_cloud': True, 'obd_src': 'tplink', 'factory_default': False, 'mgt_encrypt_schm': {'is_support_https': False, 'encrypt_type': 'KLAP' if s.sprache in ('KLAP', 'ZU') else s.sprache, 'http_port': s.port, 'lv': 2}}
        if s.sprache == 'TPAP': r.update(tpap={'tls': 0, 'dac': 1, 'noc': 1, 'pake': [2], 'port': s.port}, tpap_preferred=True)
        return {'result': r, 'error_code': 0}
    def tu(s, q):
        m, p = q.get('method'), q.get('params') or {}; s.protokoll.append([m, p]); del s.protokoll[:-60]
        if m == 'get_device_info': return {**s.z, 'device_id': '80' + s.id, 'fw_ver': '1.4.5 Build 260923', 'hw_ver': '3.0', 'type': s.art, 'model': s.modell, 'nickname': b64(s.name.encode()), 'ssid': b64(b'Geheimes WLAN'), 'longitude': 72836, 'latitude': 509327, 'mac': 'AA-BB-CC-00-00-01', 'ip': '192.168.178.77', 'overheated': False, 'rssi': -48, 'signal_level': 3, 'region': 'Europe/Berlin'}
        if m == 'set_device_info':
            for k, v in p.items():
                if k not in s.z or k == 'brightness' and not 1 <= v <= 100 or k == 'hue' and not 0 <= v <= 360 or k == 'saturation' and not 0 <= v <= 100 or k == 'color_temp' and v and not s.z['color_temp_range'][0] <= v <= s.z['color_temp_range'][1]: return -1008
            s.z.update(p)
            if 'hue' in p and 'lighting_effect' in s.z: s.z['lighting_effect']['enable'] = 0
            return {}
        if m == 'set_lighting_effect': s.z['lighting_effect'].update(p); return {}
        if m == 'set_dynamic_light_effect_rule_enable' and 'dynamic_light_effect_enable' in s.z: s.z['dynamic_light_effect_enable'] = p['enable']; s.z['dynamic_light_effect_id'] = p.get('id', 'L1'); return {}
        if m == 'get_child_device_list' and s.kinder: return {'child_device_list': s.kinder, 'start_index': 0, 'sum': len(s.kinder)}
        if m == 'control_child' and s.kinder: k = next(x for x in s.kinder if x['device_id'] == p['device_id']); q2 = p['requestData']; assert q2['method'] == 'set_device_info'; k.update(q2['params']); return {'responseData': {'result': {}, 'error_code': 0}}
        return -1002
    def antwort(s, text): r = s.tu(json.loads(text)); return json.dumps({'error_code': r} if isinstance(r, int) else {'result': r, 'error_code': 0}).encode()

    # ---- KLAP ----
    def hand1(s, l):
        assert len(l) == 16; r = os.urandom(16); c = secrets.token_hex(16).upper(); s.k = {k: v for k, v in s.k.items() if v['ok']}; v = sha256(b'iv', l, r, s.auth()); s.k[c] = {'l': l, 'r': r, 'ok': False, 'key': sha256(b'lsk', l, r, s.auth())[:16], 'iv': v[:12], 'seq': struct.unpack('>i', v[28:])[0], 'sig': sha256(b'ldk', l, r, s.auth())[:28]}
        return c, r + sha256(l, r, s.auth())
    def hand2(s, c, b):
        k = s.k.get(c)
        if not k or b != sha256(k['r'], k['l'], s.auth()): s.k.pop(c, None); return False
        k['ok'] = True; s.anmeldungen += 1; return True
    def klap(s, c, q, b):
        k = s.k.get(c)
        if not k or not k['ok']: return 403, b''
        k['seq'] = (k['seq'] + 1 + 2 ** 31) % 2 ** 32 - 2 ** 31; assert q == k['seq'], 'falsche Nummer %s statt %s' % (q, k['seq']); z = struct.pack('>i', q); assert b[:32] == sha256(k['sig'], z, b[32:]), 'Unterschrift'
        iv = k['iv'] + z; d = Cipher(algorithms.AES(k['key']), modes.CBC(iv)).decryptor(); u = padding.PKCS7(128).unpadder(); t = u.update(d.update(b[32:]) + d.finalize()) + u.finalize(); a = s.antwort(t); p = padding.PKCS7(128).padder(); a = p.update(a) + p.finalize(); e = Cipher(algorithms.AES(k['key']), modes.CBC(iv)).encryptor(); a = e.update(a) + e.finalize()
        return 200, sha256(k['sig'], z, a) + a

    # ---- TPAP ----
    def login(s, p):
        w = p.get('sub_method')
        if s.sprache != 'TPAP': return {'error_code': 1003} if s.sprache != 'ZU' else {'result': {'sub_method': 'discover', 'tpap_preferred': False}, 'error_code': 0}
        if s.fehl >= 5: return {'error_code': -2101}
        if w == 'discover': return {'result': {'sub_method': w, 'tpap_preferred': True, 'mac': 'AABBCC000001', 'tpap': {'tls': 0, 'dac': 1, 'noc': 1, 'pake': [2], 'port': s.port}}, 'error_code': 0}
        if w == 'pake_register':
            assert p['username'] == hashlib.md5(b'admin').hexdigest() and p['passcode_type'] == 'userpw' and p['cipher_suites'] == [1] and p['encryption'] == ['aes_128_ccm']; u = vb(p['user_random']); assert len(u) == 32
            salz, dr = os.urandom(16), os.urandom(32); k = hashlib.pbkdf2_hmac('sha256', hashlib.sha1(s.pw.encode()).hexdigest().encode(), salz, 3000, 80); w0, w1 = int.from_bytes(k[:40], 'big') % N, int.from_bytes(k[40:], 'big') % N; y = secrets.randbelow(N - 1) + 1; Y = plus(mal(G, y), mal(NN, w0)); s.offen = (w0, mal(G, w1), y, Y, sha256(b'PAKE V1', u, dr))
            return {'result': {'sub_method': w, 'dev_random': b64(dr), 'dev_salt': b64(salz), 'dev_share': b64(roh(Y)), 'cipher_suites': 1, 'iterations': 3000, 'encryption': 'aes_128_ccm', 'extra_crypt': {'type': 'password_shadow', 'params': {'passwd_id': 2}}}, 'error_code': 0}
        assert w == 'pake_share' and s.offen; w0, L, y, Y, ctx = s.offen; s.offen = None; x = vb(p['user_share']); X = int.from_bytes(x[1:33], 'big'), int.from_bytes(x[33:], 'big'); u = plus(X, minus(mal(M, w0))); Z, V = mal(u, y), mal(L, y)
        t = b''.join(struct.pack('<Q', len(b)) + b for b in (ctx, b'', b'', roh(M), roh(NN), x, roh(Y), roh(Z), roh(V), w0.to_bytes(32, 'big'))); k = sha256(t); c = hkdf(k, b'', b'ConfirmationKeys', 64); g = hkdf(k, b'', b'SharedKey', 32)
        if vb(p['user_confirm']) != hm(c[:32], roh(Y)): s.fehl += 1; return {'error_code': -2203}
        s.fehl = 0; s.anmeldungen += 1; st = secrets.token_hex(16); q = secrets.randbelow(2 ** 31 - 1); s.t[st] = {'key': hkdf(g, b'tp-kdf-salt-aes128-key', b'tp-kdf-info-aes128-key', 16), 'iv': hkdf(g, b'tp-kdf-salt-aes128-iv', b'tp-kdf-info-aes128-iv', 12)[:8], 'seq': q}
        return {'result': {'sub_method': w, 'dev_confirm': b64(hm(c[32:], x)), 'stok': st, 'start_seq': q, 'expired': 604800}, 'error_code': 0}
    def ds(s, st, b):
        k = s.t.get(st)
        if not k: return 200, json.dumps({'error_code': -2402}).encode()
        z = b[:4]; q = struct.unpack('>i', z)[0]; assert q == k['seq'], 'falsche Nummer'; k['seq'] += 1; c = AESCCM(k['key'], tag_length=16); return 200, z + c.encrypt(k['iv'] + z, s.antwort(c.decrypt(k['iv'] + z, b[4:], None)), None)

LAMPEN = [Lampe('a1' * 16, 'Stehlampe', 'L530', 8101, 'KLAP'), Lampe('b2' * 16, 'Leselampe', 'L535', 8102, 'TPAP', device_on=True, brightness=80), Lampe('c3' * 16, 'Flur', 'L510', 8103, 'KLAP')]
MEHR = {'streifen': ('d4' * 16, 'Lichtband', 'L920', 8104, 'TPAP'), 'dose': ('e5' * 16, 'Kaffeemaschine', 'P110', 8105, 'KLAP'), 'alt': ('f6' * 16, 'Alte Lampe', 'L900', 8106, 'AES'), 'hub': ('d7' * 16, 'Hub', 'H100', 8107, 'KLAP')}
RUFE = []
def starte(l, wo):
    class H(BaseHTTPRequestHandler):
        protocol_version = 'HTTP/1.1'
        def log_message(self, *a): pass
        def raus(self, code, b, art='application/octet-stream', keks=''):
            teile = l.faul == 2; self.send_response(code)
            if keks: self.send_header('Set-Cookie', keks)
            self.send_header('Content-Type', art); self.send_header(*(('Transfer-Encoding', 'chunked') if teile else ('Content-Length', str(len(b))))); self.end_headers()
            if teile: [self.wfile.write(b'%x\r\n' % len(b[i:i + 40]) + b[i:i + 40] + b'\r\n') for i in range(0, len(b), 40)]; self.wfile.write(b'0\r\n\r\n')
            else: self.wfile.write(b)
        def do_POST(self):
            b = self.rfile.read(int(self.headers.get('Content-Length') or 0)); u = urlparse(self.path); c = dict(x.strip().split('=', 1) for x in (self.headers.get('Cookie') or '').split(';') if '=' in x).get('TP_SESSIONID', '')
            if not l.strom: self.close_connection = True; return self.connection.shutdown(socket.SHUT_RDWR)
            with l.s:
                try:
                    if l.faul == 1: l.faul = 0; self.close_connection = True; return self.connection.shutdown(socket.SHUT_RDWR)
                    if u.path == '/': return self.raus(200, json.dumps(l.login(json.loads(b)['params'])).encode(), 'application/json')
                    if u.path.startswith('/stok='): return self.raus(*l.ds(u.path[6:-3], b))
                    if l.sprache == 'AES': return self.raus(404, b'')
                    if l.sprache != 'KLAP': return self.raus(403, b'')
                    if u.path == '/app/handshake1': k, r = l.hand1(b); return self.raus(200, r, 'text/html', 'TP_SESSIONID=%s;TIMEOUT=86400' % k)
                    if u.path == '/app/handshake2': return self.raus(200 if l.hand2(c, b) else 403, b'')
                    if u.path == '/app/request': return self.raus(*l.klap(c, int(parse_qs(u.query)['seq'][0]), b))
                    self.raus(404, b'')
                except Exception as e: l.protokoll.append(['FEHLER', repr(e)[:200]]); print('Lampe', l.name, repr(e), flush=True); self.raus(500, b'')
    s = ThreadingHTTPServer((wo, l.port), H); s.daemon_threads = True; threading.Thread(target=s.serve_forever, daemon=True).start()
def suche(wo):
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM); s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1); s.bind((wo, 20002))
    while True:
        b, von = s.recvfrom(4096)
        try: assert b[0] == 2 and struct.unpack('>H', b[4:6])[0] == len(b) - 16 and json.loads(b[16:])['params']['rsa_key'].startswith('-----BEGIN PUBLIC KEY-----'); import zlib; assert struct.unpack('>I', b[12:16])[0] == zlib.crc32(b[:12] + b'\x5a\x6b\x7c\x8d' + b[16:])
        except Exception as e: RUFE.append('Unsinn ' + repr(e)[:80]); continue
        RUFE.append(von[0])
        for l in LAMPEN:
            if l.strom: s.sendto(b[:16] + json.dumps(l.meldung()).encode(), von); time.sleep(.02)
class Steuer(BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def raus(self, o): b = json.dumps(o).encode(); self.send_response(200); self.send_header('Content-Type', 'application/json'); self.send_header('Content-Length', str(len(b))); self.end_headers(); self.wfile.write(b)
    def do_GET(self): self.raus({'rufe': len(RUFE), 'unsinn': [r for r in RUFE if r.startswith('Unsinn')][:3], 'l': [{'id': l.id, 'n': l.name, 'z': l.z, 'sprache': l.sprache, 'anmeldungen': l.anmeldungen, 'protokoll': l.protokoll} for l in LAMPEN]})
    def do_POST(self):
        b = json.loads(self.rfile.read(int(self.headers.get('Content-Length') or 0)) or b'{}'); l = next((x for x in LAMPEN if x.id == b.get('id')), None)
        if b.get('neu') in MEHR and all(x.id != MEHR[b['neu']][0] for x in LAMPEN): l = Lampe(*MEHR[b['neu']]); LAMPEN.append(l); starte(l, WO)
        if l:
            for k in ('strom', 'sprache', 'pw', 'mail', 'faul', 'fehl'):
                if k in b: setattr(l, k, b[k])
            if b.get('vergiss'): l.k, l.t = {}, {}
            if 'z' in b: l.z.update(b['z'])
        self.raus({'ok': bool(l)})
if __name__ == '__main__':
    WO = sys.argv[1] if len(sys.argv) > 1 else '127.0.0.1'
    for l in LAMPEN: starte(l, WO)
    threading.Thread(target=suche, args=(WO,), daemon=True).start(); print('Lampen bereit', flush=True); ThreadingHTTPServer(('127.0.0.1', 8799), Steuer).serve_forever()
