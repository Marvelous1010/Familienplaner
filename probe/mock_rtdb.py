#!/usr/bin/env python3
"""Nachbau der Firebase Realtime Database (REST + Live-Strom) für Tests.
Regeln wie beim echten Projekt: nur /k/<43 Zeichen>/... lesbar/schreibbar."""
import json, sys, threading, queue, time, re
from http.server import ThreadingHTTPServer, BaseHTTPRequestHandler
from urllib.parse import urlparse, parse_qs, unquote

DATA = {}
LOCK = threading.Lock()
LISTENERS = []  # (segs, queue)
STATS = {'get': 0, 'put': 0, 'patch': 0, 'delete': 0, 'stream': 0, 'bytes_out': 0}
OFFLINE = {'on': False}

def segs(path):
    p = path[:-5] if path.endswith('.json') else path
    return [unquote(s) for s in p.split('/') if s]      # wie die echte Datenbank: %20 → Leerzeichen, %C3%A4 → ä

def allowed(sg):
    return len(sg) >= 2 and sg[0] == 'k' and len(sg[1]) == 43 and re.fullmatch(r'[A-Za-z0-9_-]{43}', sg[1])

def get(sg):
    o = DATA
    for s in sg:
        if isinstance(o, dict) and s in o: o = o[s]
        elif isinstance(o, list) and s.isdigit() and int(s) < len(o): o = o[int(s)]
        else: return None
    return o

def norm_val(v):
    if isinstance(v, dict):
        out = {k: norm_val(x) for k, x in v.items() if x is not None}
        out = {k: x for k, x in out.items() if x is not None and x != {} and x != []}
        return out or None
    if isinstance(v, list):
        out = [norm_val(x) for x in v]
        return out if any(x is not None for x in out) else None
    return v

def resolve_sv(sg, v):
    # Firebase-Serverwerte: {".sv": {"increment": n}} und {".sv": "timestamp"}
    if isinstance(v, dict):
        if '.sv' in v:
            sv = v['.sv']
            if sv == 'timestamp': return int(time.time() * 1000)
            if isinstance(sv, dict) and 'increment' in sv:
                cur = get(sg); return (cur if isinstance(cur, (int, float)) else 0) + sv['increment']
            return None
        return {k: resolve_sv(sg + [k], x) for k, x in v.items()}
    return v

def setv(sg, v):
    v = norm_val(resolve_sv(sg, v))
    if not sg:
        DATA.clear()
        if isinstance(v, dict): DATA.update(v)
        return
    o = DATA; chain = []
    for s in sg[:-1]:
        if isinstance(o, list):  # Arrays wie Firebase in Objekte wandeln
            o_ = {str(i): x for i, x in enumerate(o) if x is not None}
            par, k = chain[-1]; par[k] = o_; o = o_
        if s not in o or not isinstance(o[s], (dict, list)):
            if v is None: return
            o[s] = {}
        chain.append((o, s)); o = o[s]
    if isinstance(o, list):
        o_ = {str(i): x for i, x in enumerate(o) if x is not None}
        if chain: par, k = chain[-1]; par[k] = o_
        o = o_
    last = sg[-1]
    if v is None:
        o.pop(last, None)
        for par, k in reversed(chain):
            if isinstance(par[k], dict) and not par[k]: del par[k]
            else: break
    else:
        o[last] = v

def notify(sg, method, body):
    for (ls, q) in list(LISTENERS):
        if sg[:len(ls)] == ls:
            rel = '/' + '/'.join(sg[len(ls):])
            if method == 'PATCH':
                q.put(('patch', {'path': rel, 'data': body}))
            else:
                q.put(('put', {'path': rel, 'data': get(sg)}))
        elif ls[:len(sg)] == sg:
            q.put(('put', {'path': '/', 'data': get(ls)}))

class H(BaseHTTPRequestHandler):
    protocol_version = 'HTTP/1.1'
    def log_message(self, *a): pass
    def cors(self):
        self.send_header('Access-Control-Allow-Origin', '*')
        self.send_header('Access-Control-Allow-Methods', 'GET,PUT,PATCH,POST,DELETE,OPTIONS')
        self.send_header('Access-Control-Allow-Headers', '*')
    def reply(self, code, obj):
        b = json.dumps(obj, ensure_ascii=False, separators=(',', ':')).encode()
        STATS['bytes_out'] += len(b)
        self.send_response(code); self.cors(); self.send_header('Content-Type', 'application/json; charset=utf-8'); self.send_header('Content-Length', str(len(b))); self.end_headers(); self.wfile.write(b)
    def do_OPTIONS(self):
        self.send_response(204); self.cors(); self.send_header('Content-Length', '0'); self.end_headers()
    def body(self):
        n = int(self.headers.get('Content-Length') or 0)
        raw = self.rfile.read(n) if n else b''
        return json.loads(raw.decode() or 'null')
    def check(self):
        if OFFLINE['on']:
            self.close_connection = True
            try: self.connection.shutdown(2)
            except Exception: pass
            return None
        u = urlparse(self.path)
        if u.path.startswith('/__'): return u
        sg = segs(u.path)
        if not allowed(sg):
            self.reply(401, {'error': 'Permission denied'}); return None
        return u
    def do_GET(self):
        u = urlparse(self.path)
        if u.path == '/__dump': return self.reply(200, DATA)
        if u.path == '/__stats': return self.reply(200, STATS)
        if u.path == '/__offline': OFFLINE['on'] = parse_qs(u.query).get('on', ['0'])[0] == '1'; return self.reply(200, OFFLINE)
        u = self.check()
        if not u: return
        sg = segs(u.path); qs = parse_qs(u.query)
        if 'text/event-stream' in (self.headers.get('Accept') or ''):
            return self.stream(sg)
        STATS['get'] += 1
        with LOCK: v = get(sg)
        if qs.get('shallow', [''])[0] == 'true' and isinstance(v, dict): v = {k: True for k in v}
        if 'orderBy' in qs and isinstance(v, dict):
            sa = json.loads(qs['startAt'][0]) if 'startAt' in qs else None; ea = json.loads(qs['endAt'][0]) if 'endAt' in qs else None
            v = {k: x for k, x in v.items() if (sa is None or k >= sa) and (ea is None or k <= ea)}
        self.reply(200, v)
    def stream(self, sg):
        STATS['stream'] += 1
        q = queue.Queue(); LISTENERS.append((sg, q))
        self.send_response(200); self.cors(); self.send_header('Content-Type', 'text/event-stream'); self.send_header('Cache-Control', 'no-cache'); self.end_headers()
        with LOCK: q.put(('put', {'path': '/', 'data': get(sg)}))
        try:
            while True:
                if OFFLINE['on']: break
                try:
                    ev, data = q.get(timeout=2)
                    payload = ('event: %s\ndata: %s\n\n' % (ev, json.dumps(data, ensure_ascii=False, separators=(',', ':')))).encode()
                except queue.Empty:
                    payload = b'event: keep-alive\ndata: null\n\n'
                STATS['bytes_out'] += len(payload)
                self.wfile.write(payload); self.wfile.flush()
        except Exception:
            pass
        finally:
            try: LISTENERS.remove((sg, q))
            except ValueError: pass
            self.close_connection = True
    def write(self, method):
        u = self.check()
        if not u: return
        sg = segs(u.path)
        try: b = self.body()
        except Exception: return self.reply(400, {'error': 'Invalid data; couldn\'t parse JSON object.'})
        with LOCK:
            if method == 'PUT': setv(sg, b); STATS['put'] += 1
            elif method == 'DELETE': setv(sg, None); STATS['delete'] += 1; b = None
            elif method == 'PATCH':
                STATS['patch'] += 1
                if not isinstance(b, dict): return self.reply(400, {'error': 'Invalid data; couldn\'t parse JSON object.'})
                for k, x in b.items(): setv(sg + [s for s in k.split('/') if s], x)
                b = {k: (get(sg + [s for s in k.split('/') if s]) if isinstance(x, dict) and '.sv' in json.dumps(x) else x) for k, x in b.items()}
            elif method == 'POST':
                k = '-N' + str(int(time.time() * 1000)); setv(sg + [k], b); b = {'name': k}
            notify(sg, method, b)
            res = get(sg) if method in ('PUT', 'PATCH') else b
        self.reply(200, res if method != 'PATCH' else b)
    def do_PUT(self): self.write('PUT')
    def do_PATCH(self): self.write('PATCH')
    def do_POST(self): self.write('POST')
    def do_DELETE(self): self.write('DELETE')

if __name__ == '__main__':
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 8090
    srv = ThreadingHTTPServer(('127.0.0.1', port), H); srv.daemon_threads = True
    print('mock rtdb on', port, flush=True); srv.serve_forever()
