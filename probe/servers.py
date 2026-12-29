#!/usr/bin/env python3
"""Testserver: App (8080), Zwischenstation-Nachbau (8787). Firebase-Nachbau läuft separat (mock_rtdb.py)."""
import json, os, sys, threading, mimetypes, time
from http.server import ThreadingHTTPServer, SimpleHTTPRequestHandler, BaseHTTPRequestHandler
from urllib.parse import urlparse, parse_qs
ROOT = sys.argv[1] if len(sys.argv) > 1 else 'dist/test'
FIX = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'fixtures')
SENT = []; ALARM = []
mimetypes.add_type('application/manifest+json', '.webmanifest')

class Static(SimpleHTTPRequestHandler):
    def __init__(self, *a, **k): super().__init__(*a, directory=ROOT, **k)
    def log_message(self, *a): pass
    def end_headers(self):
        self.send_header('Cache-Control', 'no-cache'); super().end_headers()

class Worker(BaseHTTPRequestHandler):
    protocol_version = 'HTTP/1.1'
    def log_message(self, *a): pass
    def out(self, code, body, ct='application/json'):
        b = body if isinstance(body, bytes) else (json.dumps(body) if ct == 'application/json' else body).encode()
        self.send_response(code); self.send_header('Access-Control-Allow-Origin', '*'); self.send_header('Content-Type', ct); self.send_header('Content-Length', str(len(b))); self.end_headers(); self.wfile.write(b)
    def do_OPTIONS(self):
        self.send_response(204); self.send_header('Access-Control-Allow-Origin', '*'); self.send_header('Access-Control-Allow-Methods', 'GET,POST,OPTIONS'); self.send_header('Access-Control-Allow-Headers', '*'); self.send_header('Content-Length', '0'); self.end_headers()
    def do_GET(self):
        u = urlparse(self.path)
        if u.path == '/': return self.out(200, 'Familienplaner-Zwischenstation läuft.', 'text/plain; charset=utf-8')
        if u.path == '/vapid': return self.out(200, {'key': 'BEl62iUYgUivxIkv69yViEuiBIa-Ib9-SkvMeAtA3LFgDzkrxZJjSgSnfckjBJuBkr3qBUYIHBQFLXYp5Nksh8U'})
        if u.path == '/__sent': return self.out(200, SENT)
        if u.path == '/ics':
            url = parse_qs(u.query).get('u', [''])[0]
            name = url.rstrip('/').split('/')[-1]
            p = os.path.join(FIX, name)
            if not os.path.exists(p): return self.out(404, 'Kalender nicht gefunden (404)', 'text/plain; charset=utf-8')
            return self.out(200, open(p, encoding='utf-8').read(), 'text/calendar; charset=utf-8')
        self.out(404, {'err': 'nf'})
    def do_POST(self):
        n = int(self.headers.get('Content-Length') or 0); b = json.loads(self.rfile.read(n) or b'{}')
        u = urlparse(self.path); SENT.append({'path': u.path, 'body': b})
        if u.path == '/__alarm': (ALARM.clear if b.get('leer') else lambda: ALARM.append(b))(); return self.out(200, len(ALARM))
        if u.path == '/cam': return self.out(200, {'al': ALARM[-5:], 'now': int(time.time() * 1000), 'via': 'x'} if b.get('a') == 'alarms' else {'err': 'Probe', 'code': 'x'})
        if u.path == '/send': return self.out(200, {'ok': True, 'sent': 1})
        self.out(200, {'ok': True})

def run(port, h):
    s = ThreadingHTTPServer(('127.0.0.1', port), h); s.daemon_threads = True; s.serve_forever()
if not os.environ.get('FP_NOWORKER'): threading.Thread(target=run, args=(8787, Worker), daemon=True).start()
print('static 8080' + ('' if os.environ.get('FP_NOWORKER') else ', worker 8787'), flush=True)
run(8080, Static)
