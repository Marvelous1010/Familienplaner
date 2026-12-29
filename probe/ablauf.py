#!/usr/bin/env python3
"""Probe im Android-Emulator: umziehen, Erlaubnisse, klingeln (App offen, App weg, Bildschirm aus, Tiefschlaf, nach Neustart), aufhören. Beispielfamilie und nachgebaute Datenbank, nichts Echtes."""
import subprocess, sys, os, json, time, base64, urllib.request, threading
OUT = sys.argv[1]; os.makedirs(OUT, exist_ok=True); PK = 'de.familienplaner.tablet'; FK = 'T' * 43; DB = 'http://127.0.0.1:8090/k/' + FK; L = open(OUT + '/log.txt', 'w'); t0 = time.time(); gut = []; schlecht = []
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
class Anruf:
    """ein Handy, das anruft: Eintrag anlegen, alle drei Sekunden ein Lebenszeichen"""
    n = 0
    def __enter__(s):
        Anruf.n += 1; s.id = 'vc_probe%d' % Anruf.n; s.an = True; http('PUT', DB + '/vc/%s.json' % s.id, {'f': {'d': 'papahandy', 'm': 'papa', 'w': 0, 'k': '', 'n': 'Papa'}, 't': 'mia', 'at': int(time.time() * 1000), 'hb': 1, 'st': 'r', 'o': {'s': 'v=0', 'n': 0}})
        def puls():
            i = 1
            while s.an: time.sleep(3); i += 1; s.an and http('PUT', DB + '/vc/%s/hb.json' % s.id, i)
        threading.Thread(target=puls, daemon=True).start(); return s
    def __exit__(s, *a): s.an = False; http('DELETE', DB + '/vc/%s.json' % s.id)
    def ri(s): return http('GET', DB + '/vc/%s/ri.json' % s.id)
def js(code):
    """ein Stück Skript in der Seite ausführen (über die Entwickler-Leitung der Probe-Fassung)"""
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
def klingelt(name, warte=9, app_offen=False):
    leer()
    with Anruf() as a:
        time.sleep(warte); l = log(); bild(name.replace(' ', '_')); da = 'Seite zeigt ' + a.id in l; w, v, ri = wach(), vorn(), a.ri()
        pruef(name, ('klingelt ' + a.id) in l and 'Ton an' in l and da and w and v and bool(ri), {'Ton': 'Ton an' in l, 'Seite': da, 'wach': w, 'vorn': v, 'gemeldet': ri})
        z = versuch("(() => { const r = document.querySelector('.ruf'); return r ? r.innerText.replace(/\\s+/g, ' ').slice(0, 80) : 'kein Bild'; })()", 8); pruef(name + ': Bild in der Seite', 'ruft an' in str(z), z)
    time.sleep(16); l2 = log(); pruef(name + ': hört auf', 'Ton aus' in l2 and l2.count('Ton an') == 1, 'Ton an %d, aus %d' % (l2.count('Ton an'), l2.count('Ton aus'))); [sag('   ', x[-150:]) for x in l2.split('\n')[-9:]]

sag('Android', adb('getprop ro.build.version.release'), 'WebView', adb('dumpsys package com.google.android.webview com.android.webview com.android.chrome | grep -m3 versionName'))
fam = {'meta': {'name': 'Beispielfamilie', 'v': 1}, 'mem': {'papa': {'n': 'Papa', 'c': '#E0603F', 'r': 'p', 'o': 0, 'ka': 'papa'}, 'mama': {'n': 'Mama', 'c': '#3F8FE0', 'r': 'p', 'o': 1, 'ka': 'mama'}, 'mia': {'n': 'Mia', 'c': '#3FA05F', 'r': 'k', 'o': 2, 'b': '2021-05-05'}}, 'set': {'pin': ''}, 'dev': {'papahandy': {'nm': 'iPhone', 'ty': 'iPhone', 'ro': 'phone', 'm': 'papa', 'seen': int(time.time() * 1000)}}, 'pet': {'mia': {'e': '🦄', 'n': 'Funkel'}}}
http('PUT', DB + '.json', fam); tunnel(); sag(sh('adb install -r -t ' + sys.argv[2]))
paket = base64.urlsafe_b64encode(json.dumps({'fp_dev': json.dumps({'id': 'fire', 'code': 'TTTT2345', 'fk': FK, 'pk': 'P' * 43, 'ro': 'phone', 'm': 'mia', 'kids': 1, 'v11': 1, 'idle': 0, 'theme': 'light'})}).encode()).decode().rstrip('='); leer()
sag(adb("am start -a android.intent.action.VIEW -d 'familienplaner://umzug?d=%s' %s" % (paket, PK))); time.sleep(20); bild('1_umzug'); z = versuch("JSON.stringify([D.id, D.m, D.fk.length, Kids.on(), Huelle.da, Ruf.can(), typeof speechSynthesis.speak, speechSynthesis.getVoices().length, innerWidth, innerHeight, navigator.userAgent])"); pruef('umgezogen', '"fire","mia",43,true,true,true' in str(z), z)
sag('Stand', versuch('Planer.stand()', 6)); [sag('   ', x[-170:]) for x in log().split('\n')[-12:]]
for p in ('CAMERA', 'RECORD_AUDIO'): adb('pm grant %s android.permission.%s' % (PK, p))
adb('pm grant %s android.permission.POST_NOTIFICATIONS' % PK); adb('settings put secure immersive_mode_confirmations confirmed'); adb('appops set %s SYSTEM_ALERT_WINDOW allow' % PK); adb('dumpsys deviceidle whitelist +' + PK); versuch("PlanerApp('stand')", 6); time.sleep(2); bild('2_erlaubt'); z = versuch('Planer.stand()', 6); pruef('Erlaubnisse kommen an', '"kamera":true' in str(z) and '"vorn":true' in str(z) and '"akku":true' in str(z), z); versuch("(() => { const b = document.querySelector('.hu-voll [data-x=zu]'); b && b.click(); return !!b; })()", 6); time.sleep(3); bild('3_kids')
pruef('Dienst läuft und horcht', 'horcht' in log() and '"dienst":true' in str(versuch('Planer.stand()', 6)))
klingelt('4 App offen')
adb('input keyevent 3'); time.sleep(2); klingelt('5 andere App vorn')
time.sleep(3); versuch('1', 6); leer()                                                    # genau in dem Moment, in dem es klingelt, verlässt jemand den Planer: Er muss trotzdem wieder nach vorn kommen
with Anruf() as a:
    adb('input keyevent 3'); time.sleep(11); l = log(); bild('5b_gerade_verlassen'); pruef('5b gerade verlassen', vorn() and 'Ton an' in l and 'Seite zeigt ' + a.id in l, (vorn(), [x[-60:] for x in l.split('\n')[-6:]])); z = versuch("(() => { const r = document.querySelector('.ruf'); return r ? r.innerText.replace(/\\s+/g, ' ').slice(0, 80) : 'kein Bild'; })()", 8); pruef('5b gerade verlassen: Bild in der Seite', 'ruft an' in str(z), z)
time.sleep(16)
adb('input keyevent 3'); time.sleep(1); adb('input keyevent 223'); time.sleep(3); sag('Bildschirm', 'an' if wach() else 'aus'); klingelt('6 Bildschirm aus')
tid = adb("dumpsys activity recents | grep -m1 -oE 'taskId=[0-9]+|#[0-9]+ A=[0-9]*:?%s' | grep -oE '[0-9]+' | head -1" % PK); r = adb('am stack list | grep -m1 ' + PK); sag('Aufgabe', tid, r[:120]); import re; m = re.search(r'taskId=(\d+)', r); m and sag(adb('am task remove %s || cmd activity task remove %s' % (m.group(1), m.group(1)))); adb('input keyevent 3'); time.sleep(4); adb('input keyevent 223'); time.sleep(3); sag('läuft noch:', adb('dumpsys activity services %s | grep -c ServiceRecord' % PK)); klingelt('7 App weggewischt', 16)
adb('input keyevent 3'); adb('input keyevent 223'); adb('dumpsys battery unplug'); adb('dumpsys deviceidle enable'); sag('Tiefschlaf', adb('dumpsys deviceidle force-idle')); time.sleep(20); klingelt('8 Tiefschlaf', 14); adb('dumpsys deviceidle unforce'); adb('dumpsys battery reset')
r = sh('adb logcat -d -b crash'); pruef('bis hier kein Absturz', PK not in r, r[-700:] if PK in r else ''); sag('Neustart'); adb('appops write-settings'); sh('adb reboot'); time.sleep(10); sh('adb wait-for-device', 180)
for _ in range(80):
    if adb('getprop sys.boot_completed') == '1': break
    time.sleep(3)
time.sleep(12); tunnel(); time.sleep(25); sag('Dienst nach dem Neustart:', adb('dumpsys activity services %s | grep -c ServiceRecord' % PK)); klingelt('9 nach Neustart', 20)
if len(sys.argv) > 3 and os.path.exists(sys.argv[3]):                      # die unterschriebene Fassung: Lässt sie sich einspielen und starten? (ohne Familie, also nur bis zur Einrichtung)
    adb('input keyevent 3'); sh('adb uninstall ' + PK); r = sh('adb install ' + sys.argv[3], 120); pruef('unterschriebene Fassung lässt sich einspielen', 'Success' in r, r[-160:]); r = sh('adb install -r ' + sys.argv[3], 120); pruef('und darüber noch einmal (Update)', 'Success' in r, r[-160:]); leer(); adb('am start -n %s/.Haupt' % PK); time.sleep(25); bild('10_fertige_App'); pruef('startet', vorn() and 'AndroidRuntime' not in log(), log()[-300:])
r = sh('adb logcat -d -b crash'); pruef('auch danach kein Absturz', PK not in r, r[-700:] if PK in r else ''); sag('GUT %d, SCHLECHT %d %s' % (len(gut), len(schlecht), schlecht))
