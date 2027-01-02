#!/usr/bin/env python3
"""Probe im Android-Emulator, Handy der Oma (Fassung 6): umziehen, Erlaubnisse – OHNE „Über anderen Apps einblenden“ –, klingeln wie ein Telefon: App offen, andere App vorn (Mitteilung), Bildschirm aus,
gesperrt mit PIN, Tiefschlaf, weggewischt, nach Neustart; verpasster Anruf; Ein-Taste macht still. Beispielfamilie und nachgebaute Datenbank, nichts Echtes."""
import subprocess, sys, os, json, time, base64, urllib.request, threading, re
OUT = sys.argv[1]; os.makedirs(OUT, exist_ok=True); PK = 'de.familienplaner.tablet'; OK = 'O' * 43; DB = 'http://127.0.0.1:8090/k/' + OK; L = open(OUT + '/log.txt', 'w'); t0 = time.time(); gut = []; schlecht = []
def sag(*a): s = '%5.0f ' % (time.time() - t0) + ' '.join(str(x) for x in a); print(s, flush=True); L.write(s + '\n'); L.flush()
def sh(c, t=60):
    try: return subprocess.run(c, shell=True, capture_output=True, text=True, timeout=t).stdout.strip()
    except subprocess.TimeoutExpired: return ''
adb = lambda c, t=60: sh('adb shell "%s"' % c.replace('"', '\\"'), t)
def http(m, u, b=None): r = urllib.request.Request(u, method=m, data=None if b is None else json.dumps(b).encode()); return json.loads(urllib.request.urlopen(r, timeout=10).read() or b'null')
def bild(n): sh('adb exec-out screencap -p > %s/%s.png' % (OUT, n)); sh('convert %s/%s.png -resize 50%% -quality 82 %s/%s.jpg && rm %s/%s.png' % (OUT, n, OUT, n, OUT, n))
def pruef(n, w, mehr=''): (gut if w else schlecht).append(n); sag('✓' if w else '✗', n, mehr)
def log(): return '\n'.join(x for x in sh('adb logcat -d -s Familienplaner:V AndroidRuntime:E ActivityTaskManager:V').split('\n') if 'Familienplaner' in x or 'AndroidRuntime' in x or 'ackground activity' in x)
def leer(): sh('adb logcat -c')
def tunnel(): [sh('adb reverse tcp:%d tcp:%d' % (p, p)) for p in (8080, 8090, 8787)]
wach = lambda: 'Awake' in adb('dumpsys power | grep mWakefulness=')
vorn = lambda: PK in adb('dumpsys activity activities | grep -E "mResumedActivity|topResumedActivity"')
gesperrt = lambda: 'true' in adb('dumpsys window | grep -m1 -oE "mDreamingLockscreen=(true|false)|isKeyguardShowing=(true|false)|mShowingLockscreen=(true|false)"')
meld = lambda text: int(sh("adb shell dumpsys notification --noredact | grep -c '%s'" % text) or 0)
class Anruf:
    """das Tablet der Kinder ruft Oma an: Eintrag in ihrem Bereich anlegen, alle drei Sekunden ein Lebenszeichen"""
    n = 0
    def __enter__(s):
        Anruf.n += 1; s.id = 'vc_oma%d' % Anruf.n; s.an = True; http('PUT', DB + '/vc/%s.json' % s.id, {'f': {'d': 'fire', 'm': 'mia', 'w': 0, 'k': 'mia', 'n': 'Mia'}, 't': 'oma', 'at': int(time.time() * 1000), 'hb': 1, 'st': 'r', 'o': {'s': 'v=0', 'n': 0}})
        def puls():
            i = 1
            while s.an: time.sleep(3); i += 1; s.an and http('PUT', DB + '/vc/%s/hb.json' % s.id, i)
        threading.Thread(target=puls, daemon=True).start(); return s
    def __exit__(s, *a): s.an = False; http('DELETE', DB + '/vc/%s.json' % s.id)
    def ri(s): return http('GET', DB + '/vc/%s/ri.json' % s.id)
def js(code):
    import websocket
    p = adb('pidof ' + PK); sh('adb forward tcp:9333 localabstract:webview_devtools_remote_' + p); S = json.loads(urllib.request.urlopen('http://127.0.0.1:9333/json', timeout=10).read()); s = [x for x in S if x.get('type') == 'page'][0]
    w = websocket.create_connection(s['webSocketDebuggerUrl'], timeout=15, suppress_origin=True); w.send(json.dumps({'id': 1, 'method': 'Runtime.evaluate', 'params': {'expression': code, 'returnByValue': True, 'awaitPromise': True}}))
    while True:
        r = json.loads(w.recv())
        if r.get('id') == 1: w.close(); x = r.get('result', {}); return x.get('result', {}).get('value') if 'exceptionDetails' not in x else 'FEHLER ' + json.dumps(x['exceptionDetails'])[:300]
def versuch(code, t=30):
    e = None
    for _ in range(int(t / 2)):
        try: return js(code)
        except Exception as x: e = x; time.sleep(2)
    return 'KEINE LEITUNG %s' % e
SEITE = "(() => { const r = document.querySelector('.ruf'); return r ? r.innerText.replace(/\\s+/g, ' ').slice(0, 80) : 'kein Bild'; })()"
def klingelt(name, warte=9, davor=None):
    """ein Anruf, bei dem das Handy von selbst klingelt, hell wird und den Anruf groß zeigt"""
    leer()
    with Anruf() as a:
        time.sleep(warte); l = log(); bild(name.replace(' ', '_')); da = 'Seite zeigt ' + a.id in l; w, v, ri = wach(), vorn(), a.ri()
        pruef(name, ('klingelt ' + a.id) in l and 'Ton an' in l and da and w and v and bool(ri), {'Ton': 'Ton an' in l, 'Seite': da, 'wach': w, 'vorn': v, 'gemeldet': ri})
        z = versuch(SEITE, 8); pruef(name + ': Bild in der Seite', 'ruft an' in str(z), z)
        if davor: davor(a)
    time.sleep(16); l2 = log(); pruef(name + ': hört auf', 'Ton aus' in l2 and l2.count('Ton an') == 1, 'Ton an %d, aus %d' % (l2.count('Ton an'), l2.count('Ton aus'))); [sag('   ', x[-150:]) for x in l2.split('\n')[-7:]]
def start_seite(): adb('am start -n %s/.Haupt' % PK); time.sleep(4)

sag('Android', adb('getprop ro.build.version.release'), 'SDK', adb('getprop ro.build.version.sdk'), 'WebView', adb('dumpsys package com.google.android.webview com.android.webview com.android.chrome | grep -m3 versionName'))
jetzt = int(time.time() * 1000); S = lambda n: {'endpoint': 'https://example.invalid/' + n, 'keys': {'p256dh': 'x', 'auth': 'y'}}
raum = {'meta': {'name': 'Oma', 'v': 1, 'at': jetzt}, 'mem': {'papa': {'n': 'Papa', 'c': '#E0603F', 'r': 'p', 'o': 0}, 'mama': {'n': 'Mama', 'c': '#3F8FE0', 'r': 'p', 'o': 1}, 'mia': {'n': 'Mia', 'c': '#3FA05F', 'r': 'k', 'o': 2}, 'oma': {'n': 'Oma', 'r': 'g', 'c': '#B77FB4', 'e': '👵'}},
        'dev': {'fire': {'nm': 'Fire-Tablet', 'ty': 'Fire-Tablet', 'ro': 'phone', 'm': 'mia', 'seen': jetzt}, 'papahandy': {'nm': 'iPhone', 'ty': 'iPhone', 'ro': 'phone', 'm': 'papa', 'seen': jetzt}},
        'push': {'subs': {'omahandy': {'m': 'oma', 's': S('oma'), 'at': jetzt, 'nm': 'Android'}, 'papahandy': {'m': 'papa', 's': S('papa'), 'at': jetzt, 'nm': 'iPhone'}}}, 'set': {'worker': 'http://127.0.0.1:8787'}}
http('PUT', DB + '.json', raum); tunnel(); sag(sh('adb install -r -t ' + sys.argv[2]))
paket = base64.urlsafe_b64encode(json.dumps({'fp_dev': json.dumps({'id': 'omahandy', 'code': '', 'fk': OK, 'pk': 'P' * 43, 'ro': 'oma', 'm': 'oma', 'omOk': 1, 'v11': 1, 'idle': 0, 'theme': 'light'})}).encode()).decode().rstrip('='); leer()
sag(adb("am start -a android.intent.action.VIEW -d 'familienplaner://umzug?d=%s' %s" % (paket, PK))); time.sleep(22); bild('1_umzug')
z = versuch("JSON.stringify([D.id, D.ro, D.m, D.fk.length, Huelle.da, Gast.ich(), Ruf.can(), Huelle.nr, innerWidth, innerHeight, screen.width, screen.height, navigator.userAgent])"); pruef('umgezogen: In der App ist es dieselbe Oma', '"omahandy","oma","oma",43,true,true,true,8' in str(z), z)
z = versuch("(() => { const e = document.querySelector('.hu-voll'); return e ? e.innerText.replace(/\\s+/g, ' ') : 'kein Fenster'; })()", 8); pruef('Erlaubnisse in Omas Worten, ohne „Über anderen Apps“', 'Die App ist da' in str(z) and 'Handy' in str(z) and 'Über anderen Apps' not in str(z) and 'Tablet' not in str(z), str(z)[:400])
z0 = versuch('Planer.stand()', 6); sag('Stand vorher', z0); voll0 = '"voll":true' in str(z0)
for p in ('CAMERA', 'RECORD_AUDIO', 'POST_NOTIFICATIONS'): adb('pm grant %s android.permission.%s' % (PK, p))
adb('dumpsys deviceidle whitelist +' + PK); versuch("PlanerApp('stand')", 6); time.sleep(2)
pruef('Anruf in voller Größe ist ohne Zutun erlaubt', voll0, 'sonst fragt die App eigens danach')
if not voll0: sag(adb('appops set %s USE_FULL_SCREEN_INTENT allow' % PK)); versuch("PlanerApp('stand')", 6); time.sleep(2)
bild('2_erlaubt'); z = versuch('Planer.stand()', 6); pruef('Erlaubnisse kommen an, „Über anderen Apps“ bleibt aus', all(x in str(z) for x in ('"kamera":true', '"mikro":true', '"akku":true', '"meld":true', '"voll":true', '"vorn":false')), z)
z = versuch("(() => { const e = document.querySelector('.hu-voll'); const t = e ? e.innerText.replace(/\\s+/g, ' ') : ''; const b = document.querySelector('.hu-voll [data-x=zu]'); b && b.click(); return t; })()", 6); pruef('alles erlaubt: „klingelt wie bei einem Telefonanruf“', 'wie bei einem Telefonanruf' in str(z), str(z)[:300]); time.sleep(6); bild('3_omas_seite')
z = versuch('Planer.stand()', 6); pruef('Dienst läuft im Handy-Modus und horcht', 'horcht' in log() and all(x in str(z) for x in ('"dienst":true', '"gast":true', '"an":true')), z)
z = versuch("document.querySelector('#view').innerText.replace(/\\s+/g, ' ')", 6); pruef('Omas Seite: wer anzurufen ist, und dass es klingelt', 'Mia' in str(z) and 'wie bei einem Telefonanruf' in str(z) and 'App laden' not in str(z) and 'klingelt gerade nicht' not in str(z), str(z)[:300])
d = None
for _ in range(10):
    d = http('GET', DB + '/dev/omahandy.json') or {}
    if d.get('hu') == 8 and (d.get('hz') or {}).get('an') == 1 and http('GET', DB + '/push/subs/omahandy.json') is None: break
    time.sleep(2)
pruef('in ihrem Bereich steht: Hier läuft die App (die Anmeldung des Browsers ist weg)', d.get('hu') == 8 and (d.get('hz') or {}).get('an') == 1 and not (d.get('hz') or {}).get('f') and http('GET', DB + '/push/subs/omahandy.json') is None, (d, http('GET', DB + '/push/subs.json')))
z = sh("adb shell dumpsys window | grep -iE 'statusBars.*visible=|type=statusBars' | head -3"); sag('Leisten', z[:300])

klingelt('4 App offen')
# andere App vorn, Bildschirm an: Ohne „Über anderen Apps“ kommt der Anruf als große Mitteilung; ein Tipp darauf öffnet ihn
adb('input keyevent 3'); time.sleep(14); leer()
with Anruf() as a:
    time.sleep(8); l = log(); bild('5_andere_App_Mitteilung'); n = meld('ruft an'); pruef('5 andere App vorn: klingelt und meldet sich oben (oder kommt gleich selbst nach vorn)', ('klingelt ' + a.id) in l and 'Ton an' in l and (n > 0 or vorn()) and bool(a.ri()), {'Ton': 'Ton an' in l, 'Mitteilung': n, 'vorn': vorn(), 'gemeldet': a.ri()})
    adb('am start -n %s/.Haupt --es ruf %s' % (PK, a.id)); time.sleep(5); z = ''
    for _ in range(4):
        z = versuch(SEITE, 6)
        if 'ruft an' in str(z): break
        time.sleep(1.5)
    l = log(); bild('5b_angetippt'); pruef('5 andere App vorn: Tipp auf die Mitteilung zeigt den Anruf', vorn() and 'Seite zeigt ' + a.id in l and 'ruft an' in str(z), (vorn(), z))
time.sleep(16); l2 = log(); pruef('5 andere App vorn: hört auf', 'Ton aus' in l2 and l2.count('Ton an') == 1, 'Ton an %d, aus %d' % (l2.count('Ton an'), l2.count('Ton aus')))
# niemand geht ran: „Verpasster Anruf“ bleibt stehen
adb('input keyevent 3'); time.sleep(3); leer()
with Anruf() as a: time.sleep(9)
time.sleep(5); l = log(); n = meld('Verpasster Anruf'); bild('6_verpasst'); pruef('6 verpasst: Mitteilung bleibt stehen', 'verpasst' in l and n > 0 and 'Ton aus' in l, {'Zeile': 'verpasst' in l, 'Mitteilung': n})
start_seite(); time.sleep(2); pruef('6 verpasst: weg, sobald die App offen ist', meld('Verpasster Anruf') == 0, meld('Verpasster Anruf'))
# Bildschirm aus, ohne Sperre: Der Anruf geht von selbst in voller Größe auf
adb('input keyevent 3'); time.sleep(1); adb('input keyevent 223'); time.sleep(4); sag('Bildschirm', 'an' if wach() else 'aus'); klingelt('7 Bildschirm aus')
# die Ein-Taste macht still, der Anruf bleibt stehen
def taste(a): leer(); adb('input keyevent 26'); time.sleep(3); l = log(); pruef('7b Ein-Taste macht das Klingeln still', 'still (Taste)' in l and 'Ton aus' in l, [x[-60:] for x in l.split('\n')[-4:]]); adb('input keyevent 224'); adb('wm dismiss-keyguard')
leer()
with Anruf() as a:
    time.sleep(8); l = log(); pruef('7b klingelt', 'Ton an' in l and vorn(), (vorn(), 'Ton an' in l)); taste(a)
time.sleep(14)
# gesperrt mit PIN: Der Anruf liegt über dem Sperrbildschirm
r = adb('locksettings set-pin 1234'); sag('PIN', r[:80]); adb('input keyevent 3'); time.sleep(1); adb('input keyevent 223'); time.sleep(5); sag('gesperrt', gesperrt(), 'Bildschirm', 'an' if wach() else 'aus')
klingelt('8 gesperrt mit PIN'); time.sleep(2); bild('8c_danach'); sag('danach gesperrt:', gesperrt(), 'vorn:', vorn())
adb('input keyevent 224'); time.sleep(1); adb('input keyevent 82'); time.sleep(2); adb('input text 1234'); adb('input keyevent 66'); time.sleep(3); sag('PIN weg', adb('locksettings clear --old 1234')[:80]); time.sleep(2)
# aus den letzten Apps gewischt
start_seite(); r = adb('am stack list | grep -m1 ' + PK); m = re.search(r'taskId=(\d+)', r); m and sag(adb('am task remove %s || cmd activity task remove %s' % (m.group(1), m.group(1)))); adb('input keyevent 3'); time.sleep(4); adb('input keyevent 223'); time.sleep(4); sag('läuft noch:', adb('dumpsys activity services %s | grep -c ServiceRecord' % PK)); klingelt('9 App weggewischt', 16)
# Tiefschlaf
adb('input keyevent 3'); adb('input keyevent 223'); adb('dumpsys battery unplug'); adb('dumpsys deviceidle enable'); sag('Tiefschlaf', adb('dumpsys deviceidle force-idle')); time.sleep(20); klingelt('10 Tiefschlaf', 14); adb('dumpsys deviceidle unforce')
# nur zur Auskunft: Tiefschlaf ohne die Erlaubnis „wach bleiben“
adb('dumpsys deviceidle whitelist -' + PK); adb('input keyevent 3'); adb('input keyevent 223'); sag('Tiefschlaf ohne Erlaubnis', adb('dumpsys deviceidle force-idle')); time.sleep(25); leer()
with Anruf() as a: time.sleep(14); l = log(); sag('AUSKUNFT Tiefschlaf ohne Erlaubnis:', {'klingelt': ('klingelt ' + a.id) in l, 'Ton': 'Ton an' in l, 'wach': wach(), 'vorn': vorn()})
time.sleep(8); adb('dumpsys deviceidle unforce'); adb('dumpsys battery reset'); adb('dumpsys deviceidle whitelist +' + PK); adb('input keyevent 224'); adb('wm dismiss-keyguard')
r = sh('adb logcat -d -b crash'); pruef('bis hier kein Absturz', PK not in r, r[-700:] if PK in r else ''); sag('Neustart'); sh('adb reboot'); time.sleep(10); sh('adb wait-for-device', 180)
for _ in range(80):
    if adb('getprop sys.boot_completed') == '1': break
    time.sleep(3)
time.sleep(12); tunnel(); time.sleep(25); sag('Dienst nach dem Neustart:', adb('dumpsys activity services %s | grep -c ServiceRecord' % PK)); adb('input keyevent 223'); time.sleep(4); klingelt('11 nach Neustart', 20)
if len(sys.argv) > 3 and os.path.exists(sys.argv[3]):
    adb('input keyevent 3'); sh('adb uninstall ' + PK); r = sh('adb install ' + sys.argv[3], 120); pruef('unterschriebene Fassung lässt sich einspielen', 'Success' in r, r[-160:]); leer(); adb('input keyevent 224'); adb('wm dismiss-keyguard'); adb('am start -n %s/.Haupt' % PK); time.sleep(25); bild('12_fertige_App'); pruef('startet', vorn() and 'AndroidRuntime' not in log(), log()[-300:])
r = sh('adb logcat -d -b crash'); pruef('auch danach kein Absturz', PK not in r, r[-700:] if PK in r else ''); sag('GUT %d, SCHLECHT %d %s' % (len(gut), len(schlecht), schlecht))
