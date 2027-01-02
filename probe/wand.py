#!/usr/bin/env python3
"""Probe im Android-Emulator für das Tablet an der Wand: Bildschirm bleibt an, zurück aus einer anderen App (Hinweis, „Noch nicht“), Haustür bei anderer App, bei dunklem Bildschirm und bei geschlossenem Planer, Nachtruhe und Morgen, Wecker,
Absturz, hängende Seite, Neustart – dazu drucken, teilen, sichern, fotografieren, zuhören. Beispielfamilie und nachgebaute Datenbank, nichts Echtes."""
import os, re, sys
if os.environ.get('TEIL') and not os.environ.get('IN_TEIL'):                                     # nur ein Teil (A, B, C oder D): Kopf + Teil + Ende – so laufen die Teile auf mehreren Rechnern gleichzeitig
    _p = re.split(r'^#@(\w+)$', open(os.path.abspath(__file__), encoding='utf-8').read(), flags=re.M); _d = dict(zip(['KOPF'] + _p[1::2], [_p[0]] + _p[2::2])); os.environ['IN_TEIL'] = '1'; exec(compile(_d['KOPF'] + _d[os.environ['TEIL']] + _d['ENDE'], 'wand.py', 'exec')); sys.exit()
NRN = int(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), '../android/NUMMER')).read()) if '__file__' in globals() else 3
H = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'ablauf.py'), encoding='utf-8').read(); exec(compile(H[:H.index("sag('Android'")], 'ablauf.py', 'exec'))
ALT = sys.argv[4] if len(sys.argv) > 4 else ''
def log(): return '\n'.join(x for x in sh('adb logcat -d -s Familienplaner:V AndroidRuntime:E').split('\n') if 'Familienplaner' in x or 'AndroidRuntime' in x)
def bis(f, t, takt=3):
    a = time.time()
    while time.time() - a < t:
        if f(): return round(time.time() - a, 1)
        time.sleep(takt)
    return None
hinweis = lambda: 'Familienplaner Hinweis' in adb('dumpsys window windows | grep "Familienplaner Hinweis"')
heim = lambda: (adb('input keyevent 3'), time.sleep(2))
dunkel = lambda: (adb('input keyevent 223'), time.sleep(3))
oben = lambda: adb('dumpsys activity activities | grep -m1 -E "topResumedActivity|mResumedActivity"')[-150:]
glocke = "(() => { const b = document.querySelector('.cl-bell.in, .cd-bell.in'); return b ? b.innerText.replace(/\\s+/g, ' ') : 'nichts'; })()"
def alarm(n, ty=10002): http('POST', 'http://127.0.0.1:8787/__alarm', {'id': n, 's': 'A1', 'ch': 1, 'ty': ty, 'n': 'Person', 'at': int(time.time() * 1000)})
def zeile(n): [sag('   ', x[-170:]) for x in log().split('\n')[-n:]]

sag('Android', adb('getprop ro.build.version.release'), 'WebView', adb('dumpsys package com.google.android.webview com.android.webview com.android.chrome | grep -m3 versionName')); sag(sh('adb root')); time.sleep(4); sh('adb wait-for-device', 60)
# Nachts (23 bis 6 Uhr) fragt der Planer nur jede Minute nach der Haustür, tagsüber alle zehn Sekunden. Teil A prüft den Tag, egal wann die Probe läuft
if os.environ.get('TEIL') == 'A' and not 7 <= int(adb('date +%H').strip() or 12) <= 20: adb('setprop persist.sys.timezone Etc/GMT%+d' % (time.gmtime().tm_hour - 12)); time.sleep(1); sag('Uhr im Tablet gestellt:', adb('date +%H:%M'))
fam = {'meta': {'name': 'Beispielfamilie', 'v': 1}, 'mem': {'papa': {'n': 'Papa', 'c': '#E0603F', 'r': 'p', 'o': 0, 'ka': 'papa'}, 'mama': {'n': 'Mama', 'c': '#3F8FE0', 'r': 'p', 'o': 1, 'ka': 'mama'}, 'mia': {'n': 'Mia', 'c': '#3FA05F', 'r': 'k', 'o': 2, 'b': '2021-05-05'}},
       'set': {'worker': 'http://localhost:8787', 'ezviz': {'k': 'x', 's': 'v1.x', 'on': 1}, 'bell': {'on': True, 'c': ['A1_1'], 'all': True, 'sec': 60, 'v': 2}}, 'cam': {'c': {'A1_1': {'s': 'A1', 'ch': 1, 'n': 'Haustür', 'on': 1, 'o': 0, 'code': 'x'}}, 'bell': {'tp': 1}},
       'dev': {'papahandy': {'nm': 'iPhone', 'ty': 'iPhone', 'ro': 'phone', 'm': 'papa', 'seen': int(time.time() * 1000)}}, 'push': {'subs': {'wand': {'s': {'endpoint': 'x'}, 'm': 'wall'}}}}
http('PUT', DB + '.json', fam); tunnel(); sag(sh('adb install -r -t ' + sys.argv[2]))
for x in ('CAMERA', 'RECORD_AUDIO', 'POST_NOTIFICATIONS'): adb('pm grant %s android.permission.%s' % (PK, x))
adb('settings put secure immersive_mode_confirmations confirmed'); adb('appops set %s SYSTEM_ALERT_WINDOW allow' % PK); adb('dumpsys deviceidle whitelist +' + PK); sag('bleibt am Strom an:', adb('settings get global stay_on_while_plugged_in')); adb('settings put global stay_on_while_plugged_in 0'); adb('settings put system screen_off_timeout 15000'); leer()
t = bis(lambda: not wach(), 60, 3); pruef('ohne die App geht der Bildschirm nach 15 Sekunden aus', t is not None, t); strom = lambda: [sag('   ', x.strip()[:200]) for x in adb('dumpsys power | grep -E "mStayOn|mUserActivityTimeoutOverride|_WAKE_LOCK|mWakefulness=|mScreenOffTimeoutSetting"').split('\n')]; adb('input keyevent 224'); adb('wm dismiss-keyguard')
paket = base64.urlsafe_b64encode(json.dumps({'fp_dev': json.dumps({'id': 'wand', 'code': 'TTTT2345', 'fk': FK, 'pk': 'P' * 43, 'ro': 'wall', 'm': '', 'v11': 1, 'idle': 0, 'theme': 'light', 'zur': 1, 'pushOn': True, 'nm': 'Küche'})}).encode()).decode().rstrip('=')
sag(adb("am start -a android.intent.action.VIEW -d 'familienplaner://umzug?d=%s' %s" % (paket, PK))); time.sleep(22); bild('1_umzug'); z = versuch("JSON.stringify([D.id, isWall(), Huelle.wand(), Huelle.nr, D.pushOn, Huelle.fehlt().join(), innerWidth, innerHeight, 'PushManager' in window])"); pruef('umgezogen', '"wand",true,true,%d,false,""' % NRN in str(z), z)
z = versuch('Planer.stand()', 6); pruef('Stand', '"wand":true' in str(z) and '"dienst":true' in str(z) and '"zur":1' in str(z), z); pruef('Mitteilungen des alten Browsers sind abgemeldet', http('GET', DB + '/push/subs/wand.json') is None); versuch("(() => { const b = document.querySelector('.hu-voll [data-x=zu]'); b && b.click(); return !!b; })()", 6)
time.sleep(38); pruef('Bildschirm bleibt an (sonst nach 15 Sekunden aus)', wach() and vorn()); bild('2_planer')

#@A
leer(); heim(); t = bis(lambda: not wach(), 40, 3); pruef('andere App vorn: Der Bildschirm geht nach 15 Sekunden aus', t is not None and not vorn(), (t, oben())); t = bis(lambda: vorn() and wach(), 100, 3); pruef('nach einer Minute ist der Planer wieder da', t is not None and 'Bildschirm war aus' in log(), t); adb('settings put system screen_off_timeout 1800000'); time.sleep(3)
leer(); heim(); pruef('andere App vorn', not vorn(), oben()); t = bis(hinweis, 100); bild('3_hinweis'); pruef('Hinweis nach einer Minute', t is not None and t > 45, t); t = bis(vorn, 32, 2); pruef('der Planer kommt von selbst zurück', t is not None, t); zeile(4)
time.sleep(3); leer(); heim(); t = bis(hinweis, 100, 2); xml = ''
for c in ('uiautomator dump --windows /sdcard/u.xml', 'uiautomator dump /sdcard/u.xml'):
    adb(c, 25); xml = adb('cat /sdcard/u.xml'); m = re.search(r'text="Noch nicht"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml)
    if m: break
if m: x, y = (int(m[1]) + int(m[3])) // 2, (int(m[2]) + int(m[4])) // 2
else:
    w = adb('dumpsys window windows | grep -A 30 "Familienplaner Hinweis" | grep -m1 -oE "[^a-zA-Z]frame=\\[[0-9]+,[0-9]+\\]\\[[0-9]+,[0-9]+\\]|mFrame=\\[[0-9]+,[0-9]+\\]\\[[0-9]+,[0-9]+\\]"'); q = [int(v) for v in re.findall(r'\d+', w)][:4] or [0, 0, 0, 0]; dp = int(re.findall(r'\d+', adb('wm density'))[-1]) / 160; x, y = int(q[2] - 168 * dp), (q[1] + q[3]) // 2; sag('Fenster', w, dp)
sag('tippe auf', x, y); adb('input tap %d %d' % (x, y)); time.sleep(32); pruef('„Noch nicht“ hält ihn zurück', t is not None and not vorn() and not hinweis() and 'noch nicht' in log(), oben()); zeile(3)

versuch("Planer.vor('Erinnerung', true)", 4); time.sleep(4); pruef('eine Erinnerung legt sich nicht über eine andere App', not vorn(), oben()); dunkel(); versuch("Planer.vor('Erinnerung', true)", 4); t = bis(wach, 12, 2); time.sleep(2); pruef('bei dunklem Bildschirm schon', t is not None and vorn(), (t, oben())); heim()
adb('settings put system screen_off_timeout 15000'); leer(); alarm('t1'); t = bis(vorn, 45, 2); time.sleep(4); z = versuch(glocke, 8); bild('4_tuer'); pruef('Haustür, während eine andere App offen ist', t is not None and 'Jemand an der Tür' in str(z), (t, z)); zeile(4)
versuch('Cam.stop(true)', 4); time.sleep(2); leer(); dunkel(); pruef('Taste: Bildschirm aus', not wach()); time.sleep(48); pruef('bleibt aus, wenn jemand die Taste gedrückt hat', not wach()); alarm('t2', 10016); t = bis(wach, 45, 2); time.sleep(5); z = versuch(glocke, 8); bild('5_tuer_dunkel'); pruef('Haustür bei dunklem Bildschirm', t is not None and vorn() and 'Es klingelt' in str(z), (t, z)); zeile(4)
versuch('Cam.stop(true)', 4)

http('POST', 'http://127.0.0.1:8787/__alarm', {'leer': 1}); stapel = lambda: [x for x in re.split(r'(?=(?:Root)?(?:Task|Stack) id=)', adb('am stack list')) if PK in x]; r = stapel(); m = r and re.search(r'id=(\d+)', r[0]); http('PUT', DB + '/cam/bell/tp.json', 5); leer(); m and sag('weg:', m.group(1), sh('adb shell am stack remove %s' % m.group(1))); time.sleep(6); q = adb('dumpsys activity services %s | grep -c ServiceRecord' % PK); pruef('weggewischt, der Dienst läuft weiter', not vorn() and not stapel() and q.strip().isdigit() and int(q) > 0, (r[:1], q, oben())); z = http('GET', DB + '/cam/bell/tp.json'); pruef('die Zwischenstation übernimmt sofort', z is None, z)
now = int(time.time() * 1000); http('PUT', DB + '/cam/ring.json', {'id': 'zs1', 's': 'A1', 'ch': 1, 'ty': 10002, 'n': 'Person', 'at': now, 'w': now, 'src': 'zs'}); t = bis(vorn, 20, 1); time.sleep(16); z = versuch(glocke, 16); bild('6_tuer_zu'); pruef('Haustür bei ganz geschlossenem Planer', t is not None and 'Jemand an der Tür' in str(z), (t, z)); zeile(4); versuch('Cam.stop(true)', 4)

#@B
z = versuch("(() => { const d = new Date(), f = m => { const x = new Date(d.getTime() + m * 6e4); return String(x.getHours()).padStart(2, '0') + ':' + String(x.getMinutes()).padStart(2, '0'); }; D.night = { on: true, a: f(-2), b: f(3), off: true }; saveDev(); Night.wakeUntil = 0; Idle.last = 0; Night.check(); Huelle.melden(); return JSON.stringify([D.night, Night.on]); })()", 6); sag('Nachtruhe', z); leer(); t = bis(lambda: not wach(), 75, 3); pruef('nachts geht der Bildschirm aus', t is not None, t); t is None and strom(); t = bis(wach, 260, 4); time.sleep(4); pruef('morgens geht er von selbst wieder an', t is not None and vorn() and 'Morgen' in log(), t); bild('7_morgen'); zeile(3)
versuch("D.night = { on: false }; saveDev(); Night.check(); Huelle.melden(); 1", 6); time.sleep(3)

z = versuch("(() => { const x = new Date(Date.now() + 100000); const h = String(x.getHours()).padStart(2, '0') + ':' + String(x.getMinutes()).padStart(2, '0'); Store.set('al/wk', { h, t: 'Aufstehen', on: true, to: '*', wd: [1, 2, 3, 4, 5, 6, 7] }); return h; })()", 6); leer(); dunkel(); t = bis(wach, 130, 2); time.sleep(3); q = versuch("(() => { const e = document.querySelector('.alert-wrap'); return e ? e.innerText.replace(/\\s+/g, ' ') : 'nichts'; })()", 8); bild('8_wecker'); pruef('Wecker bei dunklem Bildschirm', t is not None and 'Aufstehen' in str(q), (z, t, q)); versuch("(() => { document.querySelector('.alert-wrap [data-x=ok]').click(); Store.del('al/wk'); return 1; })()", 4)

pid = adb('pidof ' + PK); r = adb('ps -A -o PID,NAME | grep sandboxed_process | grep -i webview'); leer(); [adb('kill -9 ' + x.split()[0]) for x in r.split('\n') if x.strip()]; t = bis(lambda: 'Seite neu aufgebaut' in log(), 20, 2); time.sleep(14); z = versuch('JSON.stringify([D.id, Store.ready])', 16); pruef('Der Teil, der die Seite zeichnet, stürzt ab: neu aufgebaut', t is not None and 'true' in str(z) and adb('pidof ' + PK) == pid, (r[:60], z))
leer(); sag(versuch("(setTimeout(() => { const t = Date.now(); while (Date.now() - t < 6e5); }, 50), 'hängt')", 4)); t = bis(lambda: 'Seite antwortet nicht' in log(), 200, 5); time.sleep(16); z = versuch('JSON.stringify([D.id, Store.ready])', 20); pruef('Die Seite hängt: nach gut zwei Minuten neu aufgebaut', t is not None and 'true' in str(z), (t, z)); zeile(4)
leer(); adb('kill -9 ' + adb('pidof ' + PK)); time.sleep(3); t = bis(vorn, 90, 3); pruef('Die ganze App stürzt ab: kommt von selbst wieder', t is not None, t); zeile(4); time.sleep(15)

#@C
sag('Brücke', versuch("(() => { window.__o = []; const alt = PlanerApp; window.PlanerApp = (a, b, c) => { if (a !== 'takt') __o.push([a, b, c]); return alt(a, b, c); }; Planer.hell(.1); Planer.ton(40); return Planer.ohrDa(); })()", 20)); time.sleep(2); z = adb('dumpsys window windows | grep -m1 -E "screenBrightness=0.1|sbrt=0.1"'); pruef('Helligkeit', '0.1' in z, z[-160:]); versuch('Planer.hell(-1)', 4); z = versuch('JSON.parse(Planer.stand()).ton', 4); pruef('Lautstärke', isinstance(z, (int, float)) and 30 <= z <= 50, z)
b = base64.b64encode(b'%PDF-1.4\n1 0 obj<</Type/Catalog/Pages 2 0 R>>endobj 2 0 obj<</Type/Pages/Kids[3 0 R]/Count 1>>endobj 3 0 obj<</Type/Page/Parent 2 0 R/MediaBox[0 0 842 595]>>endobj trailer<</Root 1 0 R>>').decode(); z = versuch("Planer.sichere('Probe Datei.txt', btoa('Hallo'))", 4); q = adb('cat "/sdcard/Download/Probe Datei.txt"'); pruef('in Downloads gesichert', z == 1 and q == 'Hallo', (z, q))
versuch("Planer.drucke('Wochenplan.pdf', '%s', true)" % b, 4); t = bis(lambda: 'printspooler' in oben(), 25, 2); time.sleep(4); bild('9_drucken'); pruef('Drucken öffnet den Druckdienst', t is not None, oben()); adb('input keyevent 4'); time.sleep(3)
versuch("Planer.teile(JSON.stringify({ text: 'Hallo', titel: 'Test', l: [{ n: 'a.pdf', b: '%s' }] }))" % b, 4); time.sleep(5); z = oben(); bild('10_teilen'); pruef('Teilen öffnet die Auswahl', PK not in z or 'hooser' in z or 'esolver' in z, z); adb('input keyevent 4'); time.sleep(3)
z = versuch("(__o.length = 0, Planer.hoer('de-DE'), 1)", 4); time.sleep(12); sag('Zuhören', versuch('JSON.stringify(__o)', 4)); versuch('Planer.hoerWeg()', 4)
versuch("(() => { const l = document.createElement('input'); l.type = 'file'; l.accept = 'image/*'; l.setAttribute('capture', 'environment'); l.id = 'pf'; l.style = 'position:fixed;inset:0;top:0;left:0;width:100vw;height:100vh;z-index:9999;opacity:.6'; l.onchange = () => { window.__f = [...l.files].map(f => [f.name, f.size, f.type]); }; document.body.appendChild(l); return 1; })()", 4); g = [int(v) for v in re.findall(r'\d+', adb('wm size'))][-2:]; adb('input tap %d %d' % (max(g) // 2, min(g) // 2)); time.sleep(9); z = oben(); bild('11_kamera'); pruef('Foto machen öffnet die Kamera', 'amera' in z, z)
adb('input keyevent 27'); time.sleep(6); adb('uiautomator dump /sdcard/u.xml', 25); xml = adb('cat /sdcard/u.xml')
for w in ('done_button', 'shutter_button', 'NEXT', 'Done', 'OK'):
    m = re.search(r'<node[^>]*%s[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"' % w, xml)
    if m: adb('input tap %d %d' % ((int(m[1]) + int(m[3])) // 2, (int(m[2]) + int(m[4])) // 2)); time.sleep(5); break
adb('uiautomator dump /sdcard/u.xml', 25); xml = adb('cat /sdcard/u.xml'); m = re.search(r'<node[^>]*done_button[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml)
if m: adb('input tap %d %d' % ((int(m[1]) + int(m[3])) // 2, (int(m[2]) + int(m[4])) // 2)); time.sleep(5)
z = versuch('JSON.stringify([window.__f || null, D.id])', 8); bild('12_foto'); sag('Foto', z, oben()); (vorn() or adb('input keyevent 4')); versuch("(document.getElementById('pf').remove(), 1)", 4)

adb('settings put secure show_ime_with_hard_keyboard 1'); time.sleep(1); g = [int(v) for v in re.findall(r'\d+', adb('wm size'))][-2:]; dp = int(re.findall(r'\d+', adb('wm density'))[-1]) / 160
h0 = versuch("(() => { const i = document.createElement('input'); i.id = 'pk'; i.style = 'position:fixed;left:10px;bottom:10px;width:260px;height:44px;z-index:9999;font-size:18px'; document.body.appendChild(i); return innerHeight; })()", 6); adb('input tap %d %d' % (int(120 * dp), int(max(g) - 32 * dp))); t = bis(lambda: 'mInputShown=true' in adb('dumpsys input_method | grep -m1 mInputShown'), 14, 2); time.sleep(3)
for _ in range(3):                                                                    # die ganz neuen Abbilder zeigen die Tastatur manchmal erst beim zweiten Tippen
    if versuch('innerHeight', 4) != h0: break
    adb('input tap %d %d' % (int(120 * dp), int(max(g) - 32 * dp))); time.sleep(6)
sag('Tastatur', adb('dumpsys input_method | grep -m6 -iE "mInputShown|mImeWindowVis|mCurMethodId|mShowRequested"').replace('\n', ' ')[:300], '·', adb('dumpsys window InputMethod | grep -m3 -iE "isVisible|mHasSurface|frame="').replace('\n', ' ')[:300])
z = versuch("(() => { const r = document.getElementById('pk').getBoundingClientRect(); return [innerHeight, Math.round(r.bottom), document.activeElement.id].join(); })()", 6); bild('15_tastatur'); q = str(z).split(','); pruef('Tastatur: das Feld bleibt darüber zu sehen', t is not None and len(q) == 3 and q[2] == 'pk' and int(q[0]) < h0 * .8 and int(q[1]) <= int(q[0]), (t, h0, z))
adb('input text hallo'); time.sleep(2); z = versuch("document.getElementById('pk').value", 6); pruef('geschrieben', z == 'hallo', z); adb('input keyevent 4'); time.sleep(3); z = versuch("(() => { const h = innerHeight; document.getElementById('pk').remove(); return h; })()", 6); pruef('Tastatur zu: wieder ganze Höhe', z == h0 and vorn(), (z, h0)); adb('input keyevent 4'); time.sleep(2); adb('input keyevent 4'); time.sleep(2); pruef('Zurück führt an der Wand nicht hinaus', vorn(), oben())
q = adb('dumpsys activity services %s | grep -m3 -iE "isForeground|foregroundId|types="' % PK); pruef('Dienst läuft im Vordergrund', 'isForeground=true' in q, q[-200:])
r = sh('adb logcat -d -b crash'); pruef('bis hier kein Absturz', PK not in r, r[-900:] if PK in r else ''); sag('Neustart'); adb('appops write-settings'); time.sleep(2); sh('adb reboot'); time.sleep(10); sh('adb wait-for-device', 180)
for _ in range(80):
    if adb('getprop sys.boot_completed') == '1': break
    time.sleep(3)
tunnel(); t = bis(vorn, 100, 3); time.sleep(20); bild('13_neustart'); z = versuch('JSON.stringify([D.id, Store.ready, Huelle.wand()])', 30); pruef('nach dem Neustart steht der Planer von selbst da', t is not None and wach() and vorn() and '"wand",true,true' in str(z), (t, z, oben())); zeile(8)
if len(sys.argv) > 3 and os.path.exists(sys.argv[3]) and os.path.exists(ALT):                      # Fassung 1 liegt schon auf dem Tablet: Lässt sich 2 darüber einspielen?
    adb('input keyevent 3'); sh('adb uninstall ' + PK); r = sh('adb install ' + ALT, 120); q = sh('adb install -r ' + sys.argv[3], 120); pruef('Fassung 2 geht über Fassung 1', 'Success' in r and 'Success' in q, (r[-80:], q[-160:])); leer(); adb('am start -n %s/.Haupt' % PK); time.sleep(25); bild('14_fertige_App'); pruef('startet', vorn() and 'AndroidRuntime' not in log(), log()[-300:])
#@D
# Tapo-Lampen: anmelden im Fenster der App, suchen, schalten – gegen nachgebaute Lampen am Rechner (lampe.py). Vom Tablet aus gesehen stehen sie unter 10.0.2.2 im selben Netz
P_ = os.path.join(os.path.dirname(os.path.abspath(sys.argv[0])), 'lampe.py'); subprocess.Popen([sys.executable, P_], stdout=open(OUT + '/lampen.txt', 'w'), stderr=subprocess.STDOUT); time.sleep(3); st = 'http://127.0.0.1:8799'
lampe = lambda n: next(l for l in http('GET', st + '/stand')['l'] if l['n'] == n); setz = lambda **k: http('POST', st + '/setz', k); A_, B_, C_ = 'a1' * 16, 'b2' * 16, 'c3' * 16
def fenster():
    for _ in range(6):
        for c in ('uiautomator dump /sdcard/u.xml', 'uiautomator dump --windows /sdcard/u.xml'):
            adb(c, 25); x = adb('cat /sdcard/u.xml')
            if 'Tapo-Konto' in x: return x
        time.sleep(2)
    return x
def tippe(muster, x=None):
    m = re.search(r'<node[^>]*%s[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"' % muster, x or fenster()); m and adb('input tap %d %d' % ((int(m[1]) + int(m[3])) // 2, (int(m[2]) + int(m[4])) // 2)); time.sleep(1.5); return bool(m)
def eintippen(mail, pw):
    x = fenster(); f = re.findall(r'<node[^>]*class="android.widget.EditText"[^>]*>', x); sag('Felder', len(f), [re.search(r'text="([^"]*)"', y)[1][:40] for y in f]); gut_ = len(f) == 2
    if mail: tippe('class="android.widget.EditText"', x); adb("input text '%s'" % mail); time.sleep(1)
    x = fenster(); g = [m for m in re.finditer(r'<node[^>]*class="android.widget.EditText"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', x)][-1]; adb('input tap %d %d' % ((int(g[1]) + int(g[3])) // 2, (int(g[2]) + int(g[4])) // 2)); time.sleep(1); adb("input text '%s'" % pw.replace(' ', '%s')); time.sleep(1); bild('L_fenster_%d' % len(pw)); x = fenster()
    if not tippe('text="(?:Verbinden|VERBINDEN)"', x): adb('input keyevent 4'); tippe('text="(?:Verbinden|VERBINDEN)"')
    return gut_
sheet = "(() => { const s = $$('.sheet'); return s.length ? s[s.length - 1].innerText.replace(/\\s+/g, ' ') : 'nichts'; })()"
versuch("(UI.go('shelly'), Tp.einrichten(), 1)", 8); time.sleep(3); z = versuch(sheet, 6); pruef('Lampen: Angebot am Tablet', 'Anmelden' in str(z), z); versuch("($('.sheet [data-x=\"konto\"]').click(), 1)", 4); time.sleep(4); x = fenster(); bild('L1_konto'); pruef('Lampen: eigenes Fenster fürs Passwort', 'Tapo-Konto' in x and 'bleibt auf diesem Tablet' in x, x[-600:] if 'Tapo-Konto' not in x else '')
eintippen('Probe@example.org', 'falsch'); t = bis(lambda: 'nimmt die Anmeldung nicht an' in str(versuch(sheet, 4)), 50, 3); bild('L2_falsch'); pruef('Lampen: falsches Passwort wird erklärt', t is not None, versuch(sheet, 4)); sag('   ', {l['n']: l['anmeldungen'] for l in http('GET', st + '/stand')['l']}); setz(id=B_, fehl=0)
def alle_da(n):
    for _ in range(3):                                                                            # geht im nachgebauten Netz eine Antwort verloren, noch einmal suchen – wie ein Mensch auch
        t = bis(lambda: re.search('Fertig|hinzufügen', str(versuch(sheet, 4))), 50, 3); z = versuch("$$('.sheet .shy-fr').length", 4)
        if z == n: return t
        sag('   noch einmal suchen', z, versuch(sheet, 4)); versuch("($('.sheet [data-x=\"suche\"]').click(), 1)", 4); time.sleep(3)
    return t
versuch("($('.sheet [data-x=\"konto\"]').click(), 1)", 4); time.sleep(4); eintippen('', 'Probe-Passwort 1'); t = alle_da(3); bild('L3_gefunden'); z = versuch("JSON.stringify($$('.sheet .shy-fr .inp').map(x => x.value).sort())", 6); pruef('Lampen: alle drei gefunden, groß geschriebene E-Mail still berichtigt', z == '["Flur","Leselampe","Stehlampe"]', (t, z, versuch(sheet, 4)))
versuch("($('.sheet [data-x=\"rein\"]').click(), 1)", 4); time.sleep(4); bild('L4_seite'); td = {v['n']: k for k, v in (http('GET', DB + '/sh/td.json') or {}).items()}; pruef('Lampen: stehen in den Familiendaten', sorted(td) == ['Flur', 'Leselampe', 'Stehlampe'], td); ts = lambda n: ((http('GET', DB + '/sh/ts/s.json') or {}).get(td.get(n)) or {})
def wunsch(n, **k): http('PUT', DB + '/sh/tc/%s.json' % td[n], {**k, 't': int(time.time() * 1000), 'by': 'papa'}); a = time.time(); w = bis(lambda: http('GET', DB + '/sh/tc/%s.json' % td[n]) is None, 14, .2); return round(time.time() - a, 1) if w is not None else None
d = wunsch('Stehlampe', on=True, br=35); l = lampe('Stehlampe'); pruef('Lampen: Wunsch vom Handy, KLAP', d is not None and l['z']['device_on'] and l['z']['brightness'] == 35 and ts('Stehlampe').get('br') == 35, (d, l['z'], ts('Stehlampe')))
d = wunsch('Leselampe', hu=230, sa=100); l = lampe('Leselampe'); pruef('Lampen: Farbe, TPAP', d is not None and l['z']['hue'] == 230 and l['z']['color_temp'] == 0 and ts('Leselampe').get('hu') == 230, (d, l['z'], ts('Leselampe'))); bild('L5_bunt')
heim(); time.sleep(4); d = wunsch('Flur', on=True); pruef('Lampen: schaltet auch, wenn eine andere App vorn ist', d is not None and lampe('Flur')['z']['device_on'], (d, oben())); dunkel(); time.sleep(6); d = wunsch('Flur', on=False); pruef('Lampen: schaltet auch bei dunklem Bildschirm', d is not None and not lampe('Flur')['z']['device_on'], d); adb('input keyevent 224'); time.sleep(2)
setz(id=A_, sprache='TPAP', vergiss=1); d = wunsch('Stehlampe', on=False); pruef('Lampen: in der Tapo-App umgestellt, geht weiter', d is not None and not lampe('Stehlampe')['z']['device_on'], (d, ts('Stehlampe'))); setz(id=C_, strom=False); d = wunsch('Flur', on=True); pruef('Lampen: ohne Strom', d is not None and ts('Flur').get('e') == 'weg' and ts('Flur').get('o') == 0, (d, ts('Flur'))); setz(id=C_, strom=True)
z = versuch("(async () => { const id = Tp.devs().find(d => d.n === 'Flur').id, g = [], f = async o => { try { return JSON.stringify(await Tp.ruf(o)); } catch (e) { return 'nein:' + e.k; } }; g.push(await f({ a: 'frage', id, m: 'get_device_info' })); g.push(await f({ a: 'frage', id, m: 'device_reset' })); g.push(await f({ a: 'frage', id, m: 'set_device_info', p: { nickname: 'x' } })); g.push(await f({ a: 'was' })); return g.join(' | '); })()", 12); pruef('Lampen: die Seite sieht weder WLAN-Namen noch Standort und darf nur schalten', all(w not in str(z) for w in ('ssid', 'latitude', 'mac', '"ip"')) and str(z).count('nein:verboten') == 2 and 'nein:unbekannt' in str(z) and 'Flur' in str(z), z)
an0 = lampe('Flur')['z']['device_on']; versuch("(() => { const id = Tp.devs().find(d => d.n === 'Flur').id; for (const k of [undefined, 'geraten']) Planer.tapo(JSON.stringify({ i: 'x1', a: 'frage', id, k, m: 'set_device_info', p: { device_on: %s } })); Planer.einrichten(JSON.stringify({ db: 'http://boese.example', fk: 'F'.repeat(43), id: 'x', m: 'x', w: 1, an: 1 })); return 1; })()" % ('false' if an0 else 'true'), 6); time.sleep(4); s = adb('cat /data/data/%s/shared_prefs/planer.xml' % PK); pruef('Lampen: ohne Losungswort geht nichts, und niemand hängt das Tablet an eine fremde Familie', lampe('Flur')['z']['device_on'] == an0 and 'boese' not in s and FK in s, s[:300])
setz(neu='hub'); time.sleep(1); versuch("(Tp.einrichten(), 1)", 6); time.sleep(4); alle_da(4); z = versuch("JSON.stringify($$('.sheet .shy-fr:not(.dup) .inp').map(x => x.value))", 6); bild('L6_hub'); versuch("($('.sheet [data-x=\"rein\"]').click(), 1)", 4); time.sleep(4); td.update({v['n']: k for k, v in (http('GET', DB + '/sh/td.json') or {}).items()}); d = wunsch('Bad', on=True); h = [l for l in http('GET', st + '/stand')['l'] if l['n'] == 'Hub'][0]; pruef('Lampen: Lichtschalter am Hub', z == '["Bad"]' and d is not None and any(p[0] == 'control_child' and p[1]['requestData']['params'] == {'device_on': True} for p in h['protokoll']) and ts('Bad').get('on') == 1, (z, d, h['protokoll'][-3:], ts('Bad')))
s = adb('cat /data/data/%s/shared_prefs/lampen.xml' % PK); a = json.dumps(http('GET', DB + '.json')) + str(versuch('Planer.stand() + JSON.stringify(localStorage)', 6)); pruef('Lampen: Konto liegt verschlüsselt auf dem Tablet und nirgends sonst', 'name="k"' in s and 'example' not in s.lower() and 'Passwort' not in s and 'example.org' not in a and 'Probe-Passwort' not in a, s[:300])
leer(); adb('kill -9 ' + adb('pidof ' + PK)); time.sleep(4); t = bis(vorn, 90, 3); time.sleep(16); n0 = {l['n']: l['anmeldungen'] for l in http('GET', st + '/stand')['l']}; d = wunsch('Leselampe', on=False); pruef('Lampen: nach einem Absturz ohne neues Passwort', d is not None and not lampe('Leselampe')['z']['device_on'], (t, d, n0)); w = http('GET', st + '/stand'); pruef('Lampen: keine falsche Nummer, kein Unsinn', not w['unsinn'] and 'FEHLER' not in json.dumps(w), [p for l in w['l'] for p in l['protokoll'] if p[0] == 'FEHLER'][:3] + w['unsinn'])
http('PATCH', DB + '.json', {'set/tp': None}); http('DELETE', DB + '/sh.json'); time.sleep(12); z = versuch('Planer.stand()', 6); pruef('Lampen: am Handy getrennt, Konto auch hier weg', '"tapo":false' in str(z), str(z)[-80:]); [sag('   ', x[-170:]) for x in log().split('\n') if 'Lampe' in x or 'Such' in x][-12:]

#@augen
# ---- Kameras im WLAN testen: suchen, Code eintippen, Bild, Messwerte, Bewegung, falscher Code ----
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(sys.argv[0])))); import kamera, threading, http.server
KB = os.path.join(os.path.dirname(os.path.abspath(sys.argv[0])), 'kamerabild'); kamera.start(KB, 8654, '264'); kamera.start(KB, 8655, '265', True)
class O(http.server.BaseHTTPRequestHandler):
    def do_POST(s): s.rfile.read(int(s.headers['Content-Length'])); b = b'<e:Envelope><e:Body><tds:GetSystemDateAndTimeResponse><tds:SystemDateAndTime/></tds:GetSystemDateAndTimeResponse></e:Body></e:Envelope>'; s.send_response(200); s.send_header('Content-Length', str(len(b))); s.end_headers(); s.wfile.write(b)
    def log_message(s, *a): pass
threading.Thread(target=http.server.ThreadingHTTPServer(('0.0.0.0', 8580), O).serve_forever, daemon=True).start()
def baum(): adb('rm -f /sdcard/u.xml'); adb('uiautomator dump /sdcard/u.xml', 25); return adb('cat /sdcard/u.xml')
def texte(): return ' | '.join(x for x in re.findall(r'text="([^"]+)"', baum()))
def tipp(t, n=0):
    for _ in range(3):
        m = re.findall(r'(?:text|hint)="[^"]*%s[^"]*"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"' % t, baum())
        if len(m) > n: a = [int(v) for v in m[n]]; adb('input tap %d %d' % ((a[0] + a[2]) // 2, (a[1] + a[3]) // 2)); time.sleep(1.5); return True
        time.sleep(2)
    sag('nicht gefunden:', t); return False
def code(name, c):      # das Feld für den Code hat schon den Zeiger
    time.sleep(1); adb('input text ' + c); z = tipp('Verbinden') or tipp('VERBINDEN'); time.sleep(6); return z
versuch("Planer.augen(JSON.stringify({ a: 'test', k: 'falsch' }))", 6); time.sleep(3); pruef('ohne Losungswort geht das Fenster nicht auf', 'im WLAN testen' not in texte())
leer(); versuch("(Tp.losung().then(k => Planer.augen(JSON.stringify({ a: 'test', k }))), 1)", 6); t = bis(lambda: '10.0.2.2' in texte(), 60, 2); bild('20_gefunden'); z = texte(); pruef('findet die Kamera im Netz', t is not None and 'Code eingeben' in z, (t, z)); zeile(6)
tipp('Antippen und Code'); bild('21_code'); code('', 'FALSCH'); z = texte(); bild('22_falsch'); pruef('falscher Code: verständlich gesagt und nur einmal versucht', 'Der Code passt nicht' in z and kamera.FALSCH.get(8654) == 1, (kamera.FALSCH, z)); time.sleep(8); pruef('versucht es nicht von selbst weiter', kamera.FALSCH.get(8654) == 1, kamera.FALSCH)
tipp('Der Code passt nicht'); code('', 'probex'); t = bis(lambda: 'Erstes Bild nach' in texte(), 30, 2); time.sleep(6); z = texte(); bild('23_bild'); pruef('richtiger Code: das Bild läuft (H.264)', t is not None and '640 × 360' in z and 'H.264' in z, z); pruef('fragt nach Bewegung im WLAN und zweiter Linse', 'selbst im WLAN: ja' in z and 'einzeln: nein' in z, z); pruef('sieht Bewegung im Bild', 'Bewegung' in z and '⚡' in z or 'grün' in z, z[-300:])
tipp('Adresse eintippen'); adb('input text 2:8655'); tipp('Weiter') or tipp('WEITER'); time.sleep(3); tipp('Antippen und Code'); code('', 'PROBEX'); time.sleep(6); bild('24_zwei'); adb('input swipe 300 1300 300 300 300'); t = bis(lambda: 'H.265' in texte(), 30, 2); z = texte(); bild('24_zwei_b'); pruef('zweite Kamera daneben (H.265, ohne Angaben vorab)', t is not None and z.count('2 Geräte') == 1 and 'H.265' in z, z)
tipp('flüssig'); time.sleep(12); z = texte(); bild('25_scharf'); adb('input swipe 300 1300 300 300 300'); z = texte(); pruef('scharfes Bild', '1920 × 1080 · H.265' in z, z); q = adb('run-as %s cat shared_prefs/augen.xml' % PK); pruef('Codes liegen nur verschlossen auf dem Tablet', 'map' in q and 'PROBEX' not in q.upper().replace('PROBEX@', '') and '10.0.2.2' in q, q[:200])
tipp('Schließen'); time.sleep(3); z = versuch('JSON.stringify([D.id, Store.ready])', 10); n = len(kamera.PROTOKOLL); time.sleep(6); pruef('geschlossen: der Planer ist wieder da, kein Strom mehr', 'true' in str(z) and 'im WLAN testen' not in texte() and len(kamera.PROTOKOLL) == n, z)
versuch("(Tp.losung().then(k => Planer.augen(JSON.stringify({ a: 'test', k }))), 1)", 6); t = bis(lambda: 'Erstes Bild nach' in texte(), 60, 2); bild('26_wieder'); pruef('beim nächsten Mal ist der Code noch da', t is not None, (t, texte())); tipp('Schließen'); q = log(); sag(q[-2500:]); pruef('kein Absturz', 'FATAL' not in q); pruef('kein Code im Protokoll', 'PROBEX' not in sh('adb logcat -d').upper().replace('INPUT TEXT PROBEX', ''))

#@strom
# ---- Live-Bild aus dem eigenen WLAN im Planer: Kamera zuordnen, umschalten, Band, groß, Foto, Ausfall, zurück ----
_q = open(os.path.join(os.path.dirname(os.path.abspath(sys.argv[0])), 'wand.py'), encoding='utf-8').read(); _q = _q[_q.index("sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(sys.argv[0])))); import kamera"):]; _h = http; exec(_q[:_q.index('versuch("Planer.augen(')]); http = _h
http('PUT', DB + '/cam/c/B2_1.json', {'s': 'B2', 'ch': 1, 'n': 'Garten', 'on': 1, 'o': 1}); time.sleep(3); wkst = lambda: http('GET', DB + '/cam/wk.json') or {}
z = versuch("fetch('https://kamera.planer.invalid/A1_1?k=falsch&g=sub').then(r => window.__f = r.status, e => window.__f = 'x' + e), 1", 6); time.sleep(3); z = versuch('window.__f', 6); pruef('ohne Losungswort kein Bild', z == 403, z)
def zuordnen(name, c):
    tipp('Welche Kamera'); tipp(name); m = re.findall(r'hint="Code"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"|text="Code"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', baum())
    if m: a = [int(v) for v in m[0] if v]; adb('input tap %d %d' % ((a[0] + a[2]) // 2, (a[1] + a[3]) // 2)); time.sleep(1)
    adb('input text ' + c); z = tipp('Verbinden') or tipp('VERBINDEN'); time.sleep(6); return z
versuch("(Wl.anleitung('A1_1', 3), 1)", 6); time.sleep(2); bild('30_anleitung'); versuch('(Wl.auf(), 1)', 6); t = bis(lambda: '10.0.2.2' in texte(), 60, 2); tipp('Antippen und Code'); bild('31_zuordnen'); zuordnen('Haust', 'PROBEX'); t = bis(lambda: 'Erstes Bild nach' in texte(), 30, 2); pruef('Haustür zugeordnet, Bild läuft', t is not None and 'Haust' in texte(), texte())
tipp('Adresse eintippen'); adb('input text 2:8655'); tipp('Weiter') or tipp('WEITER'); time.sleep(3); tipp('Antippen und Code'); zuordnen('Garten', 'PROBEX'); bild('32_zwei'); tipp('Schließen'); time.sleep(4); z = wkst(); pruef('der Planer weiß, dass beide Codes da sind – mehr nicht', (z.get('A1_1') or {}).get('c') == 1 and (z.get('B2_1') or {}).get('c') == 1 and 'PROBEX' not in json.dumps(http('GET', DB + '.json')).upper(), z)
versuch("(Sheet.closeAll(), Wl.anleitung('A1_1'), 1)", 6); time.sleep(8); z = versuch("$('.wlk-pr').className + ' ' + $('.wlk-pr').innerText", 6); bild('33_probebild'); pruef('Probebild in der Anleitung', 'da' in str(z) and 'Erstes Bild nach' in str(z), z)
versuch("(Sheet.closeAll(), Wl.schalte('A1_1', 1), Wl.schalte('B2_1', 1), D.camDash = 'live', saveDev(), UI.go('heute'), CamDash.full = true, CamDash.sync(), 1)", 6); lage = "JSON.stringify(Object.values(CamDash.T).map(t => [t.id, !!(t.cur && t.cur.wk), !!(t.cur && t.cur.ok), t.md, Wl.ms[t.id], Wl.pause[t.id]]))"; t = bis(lambda: str(versuch(lage, 4)).count('true,true') == 2, 60, 2); time.sleep(4); z = versuch(lage, 6); bild('34_band'); pruef('beide laufen im Band aus dem WLAN', t is not None, (t, z)); pruef('die Erkennung kann das Bild lesen', '"ok"' in str(z) or int(adb('getprop ro.build.version.sdk')) < 31, z)
art = "JSON.stringify([...document.querySelectorAll('#camdash iframe')].map(f => { const w = f.contentWindow, c = w.document.querySelector('canvas'); return [c.width, c.height]; }))"; sag('   Größe:', versuch(art, 6)); zeile(12)
def farbe(): return versuch("(() => { const c = document.querySelector('#camdash iframe').contentWindow.document.querySelector('canvas'), d = c.getContext('2d').getImageData(0, 0, c.width, c.height).data; let s = 0; for (let i = 0; i < d.length; i += 997) s = (s * 31 + d[i]) >>> 0; return s; })()", 6)
a = farbe(); time.sleep(1.5); b = farbe(); time.sleep(1.5); c = farbe(); pruef('das Bild bewegt sich', len({a, b, c}) > 1 and isinstance(a, int), (a, b, c)); z = versuch("JSON.stringify([...document.querySelectorAll('#camdash iframe')].map(f => f.contentWindow.performance.memory ? Math.round(f.contentWindow.performance.memory.usedJSHeapSize / 1e6) : 0))", 6); sag('   Speicher MB:', z)
versuch("(Cam.play('B2_1'), 1)", 6); t = bis(lambda: versuch('!!(Cam.live && Cam.live.wk && Cam.live.ok)', 4) is True, 40, 2); time.sleep(3); z = versuch("(() => { const c = Cam.live.frame.contentWindow.document.querySelector('canvas'); return c.width + 'x' + c.height + ' ' + $('.cl-n').innerText; })()", 6); bild('35_gross'); pruef('groß und scharf', t is not None and ('1920x1080' in str(z) or '960x540' in str(z)) and 'WLAN' in str(z), (t, z)); versuch('(Cam.stop(true), CamDash.full = true, CamDash.sync(), 1)', 4); time.sleep(5)
for w, q in (('als Einzelbilder, wenn die Webansicht das Format nicht kann', '&j=1'),):
    versuch("(async () => { const k = await Tp.losung(), r = await fetch('https://kamera.planer.invalid/B2_1?g=sub&k=' + k + '%s'), q = r.body.getReader(); let n = 0, a = Date.now(); while (Date.now() - a < 7000) { const z = await q.read(); if (z.done) break; n += z.value.length; } await q.cancel(); window.__j = n; })(), 1" % q, 6); time.sleep(10); z = versuch('window.__j', 6); pruef(w, isinstance(z, int) and z > 100000, z)
versuch("(async () => { const k = await Tp.losung(), r = await fetch('https://kamera.planer.invalid/A1_1?g=main&foto=1&k=' + k), b = await r.blob(), i = await createImageBitmap(b); window.__o = b.size + ' ' + i.width + 'x' + i.height; })().catch(e => window.__o = 'x' + e), 1", 6); time.sleep(8); z = versuch('window.__o', 6); pruef('ein einzelnes Foto', '1920x1080' in str(z), z)
def stroeme(): return sh("ss -tn state established '( sport = :8654 or sport = :8655 )' | tail -n +2 | wc -l").strip()
time.sleep(6); z = stroeme(); pruef('nicht mehr Verbindungen offen als Bilder zu sehen sind', z == '2', z); versuch("(Wl.schalte('B2_1', 0), 1)", 6); bis(lambda: stroeme() == '1', 75, 4); z = versuch(lage, 6); pruef('zurück auf EZVIZ: diese eine Kamera fragt nicht mehr im WLAN', '"A1_1",true,true' in str(z) and '"B2_1",true' not in str(z) or stroeme() == '1', (z, stroeme()))
adb('run-as %s rm -f shared_prefs/augen.xml' % PK); adb('am force-stop ' + PK); time.sleep(3); adb('monkey -p %s 1' % PK); t = bis(lambda: versuch('Store.ready', 4) is True, 60, 3); time.sleep(8); z = wkst(); pruef('Codes vom Tablet gelöscht: wieder EZVIZ, die Wahl bleibt gemerkt', not (z.get('A1_1') or {}).get('c') and (z.get('A1_1') or {}).get('on') == 1 and versuch("Wl.dran('A1_1')", 4) is False, z)
q = log(); sag(q[-3500:]); pruef('kein Absturz', 'FATAL' not in q); pruef('kein Code im Protokoll', 'PROBEX' not in sh('adb logcat -d -s Familienplaner:V chromium:V').upper())

#@ENDE
r = sh('adb logcat -d -b crash'); pruef('auch danach kein Absturz', PK not in r, r[-900:] if PK in r else ''); sag('GUT %d, SCHLECHT %d %s' % (len(gut), len(schlecht), schlecht))
