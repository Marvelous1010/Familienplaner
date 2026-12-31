package de.familienplaner.tablet;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.Log;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;

/**
 * Horcht im Hintergrund auf Anrufe der Familie und klingelt, auch wenn der Familienplaner zu ist.
 * Gelesen wird nur der kleine Teil „vc“ (wer ruft gerade wen an). Beim Klingeln geht der Bildschirm an und die App auf; angenommen wird immer von Hand.
 * Auf einem Handy (Ein.gast, ab Fassung 6) verhält er sich wie ein Telefon: Klingelton in der Lautstärke für Anrufe (lautlos bleibt lautlos, dann vibriert es), der Anruf geht über die Mitteilung
 * in voller Größe auf – auch über dem Sperrbildschirm –, die Ein-Taste macht das Klingeln still, und ein verpasster Anruf bleibt als Mitteilung stehen.
 */
public class Wache extends Service {
  static final int NR = 1, NR_RUF = 2, NR_VORN = 3, NR_WEG = 4, DAUER = 47000;
  static volatile boolean laeuft;
  static volatile long verbunden;
  static volatile Wache ich;

  private final Handler h = new Handler(Looper.getMainLooper());
  private Thread faden;
  private volatile boolean ende;
  private volatile HttpURLConnection leitung;
  private volatile Ein ein = new Ein();
  private JSONObject vc = new JSONObject();
  private long versatz;                                        // Uhr des Servers minus Uhr des Tablets
  private final Map<String, long[]> puls = new HashMap<>();    // Anruf → letztes Lebenszeichen, wann es kam
  private final HashSet<String> fertig = new HashSet<>();
  private String ruf = "", gezeigt = "", nurSeite = "";     // was gerade klingelt · was die Seite schon zeigt · was bisher nur die Seite kennt
  private String rufWer = "";                                  // wer gerade anruft (für „verpasst“)
  private long rufSeit;
  private boolean zittert;
  private BroadcastReceiver taste;                             // am Handy: Die Ein-Taste macht das Klingeln still
  private final Runnable nach = this::nachsehen;
  private MediaPlayer ton;
  private int laut = -1;
  private PowerManager.WakeLock hell;
  private WifiManager.WifiLock wlan;
  private ConnectivityManager.NetworkCallback netz;
  private Wand wand;                                           // nur am Tablet an der Wand
  Ein ein() { return ein; }
  static boolean klingeltGerade() { Wache w = ich; return w != null && !w.ruf.isEmpty(); }
  static String rufJetzt() { Wache w = ich; return w == null ? "" : w.ruf; }

  @Override public IBinder onBind(Intent i) { return null; }

  @Override public void onCreate() {
    super.onCreate(); ich = this; laeuft = true; kanaele();
    if (Build.VERSION.SDK_INT >= 24) try {
      netz = new ConnectivityManager.NetworkCallback() { @Override public void onAvailable(Network n) { trenne(); Wand d = wand; if (d != null) d.trenne(); } };
      ((ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE)).registerDefaultNetworkCallback(netz);
    } catch (Exception e) { netz = null; }
  }

  @Override public int onStartCommand(Intent i, int f, int id) {
    ein = Ein.lies(this);
    try { startForeground(NR, still()); } catch (Exception e) { Log.w(Ein.TAG, "Vordergrund: " + e); }      // darf er gerade nicht (Neustart durch das System ohne die Erlaubnis „wach bleiben“), läuft er still weiter, solange es geht
    if (!ein.bereit()) { stopSelf(); return START_NOT_STICKY; }
    wlanWach(!ein.gast);
    if (faden == null) { ende = false; faden = new Thread(this::hoere, "planer-ruf"); faden.start(); }
    else if (i != null && i.getBooleanExtra("neu", false) || SystemClock.elapsedRealtime() - verbunden > 120000) trenne();
    if (ein.wand && wand == null) { wand = new Wand(this); wand.los(); } else if (!ein.wand && wand != null) { wand.aus(); wand = null; }
    if (wand != null) { if (i == null) wand.start("Dienst neu gestartet", 4000); else if (i.getBooleanExtra("start", false)) wand.start("Tablet eingeschaltet", 5000); }
    wecker();
    return START_STICKY;
  }

  @Override public void onDestroy() {
    ende = true; laeuft = false; ich = null; if (wand != null) wand.aus(); wand = null; trenne(); if (faden != null) faden.interrupt(); aus();
    try { if (wlan != null) wlan.release(); } catch (Exception e) { /* schon frei */ }
    if (Build.VERSION.SDK_INT >= 24 && netz != null) try { ((ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE)).unregisterNetworkCallback(netz); } catch (Exception e) { /* schon weg */ }
    super.onDestroy();
  }

  /** Tablets hängen am Strom: Dort bleibt das WLAN wach. Ein Handy lebt vom Akku, dort weckt der Anruf es selbst */
  private void wlanWach(boolean an) {
    try {
      if (an && wlan == null) { WifiManager w = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE); wlan = w.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "planer:ruf"); wlan.setReferenceCounted(false); wlan.acquire(); }
      else if (!an && wlan != null) { wlan.release(); wlan = null; }
    } catch (Exception e) { Log.w(Ein.TAG, "WLAN: " + e); }
  }

  /** aus der Liste der letzten Apps gewischt */
  @Override public void onTaskRemoved(Intent i) { super.onTaskRemoved(i); if (wand != null) wand.gegangen(); }

  /** Die Seite will nach vorn (Haustür, Wecker, Timer) */
  static void vor(Context c, final String warum) { final Wache w = ich; if (w != null) w.h.post(() -> { if (w.wand != null) w.wand.hole(true, warum, ""); }); }

  /** alle Viertelstunde nachsehen, ob die Leitung noch steht – auch wenn das Tablet tief schläft */
  private void wecker() {
    AlarmManager a = (AlarmManager) getSystemService(ALARM_SERVICE);
    PendingIntent p = PendingIntent.getBroadcast(this, 7, new Intent(this, Start.class).setAction("nachsehen"), PendingIntent.FLAG_UPDATE_CURRENT | fest());
    long t = SystemClock.elapsedRealtime() + 15 * 60000;
    if (Build.VERSION.SDK_INT >= 23) a.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, t, p); else a.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, t, p);
  }

  static int fest() { return Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0; }

  // ---------- Leitung ----------
  private void trenne() { final HttpURLConnection c = leitung; if (c != null) new Thread(c::disconnect).start(); }

  private void hoere() {
    long warte = 1000;
    while (!ende) {
      HttpURLConnection c = null; long auf = SystemClock.elapsedRealtime();
      try {
        c = (HttpURLConnection) new URL(ein.db + "/k/" + ein.fk + "/vc.json").openConnection();
        c.setRequestProperty("Accept", "text/event-stream"); c.setRequestProperty("Cache-Control", "no-cache"); c.setConnectTimeout(15000); c.setReadTimeout(80000); c.setUseCaches(false);
        leitung = c; int code = c.getResponseCode(); if (code != 200) throw new Exception("HTTP " + code);
        long d = c.getHeaderFieldDate("Date", 0); if (d > 0) versatz = d - System.currentTimeMillis();
        vc = new JSONObject(); verbunden = SystemClock.elapsedRealtime(); warte = 1000; Log.i(Ein.TAG, "horcht");
        BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8")); String art = "", z;
        while (!ende && (z = r.readLine()) != null) {
          verbunden = SystemClock.elapsedRealtime();
          if (z.startsWith("event:")) art = z.substring(6).trim();
          else if (z.startsWith("data:")) nimm(art, z.substring(5).trim());
        }
      } catch (Exception e) { if (!ende) Log.i(Ein.TAG, "Leitung: " + e); }
      finally { leitung = null; if (c != null) c.disconnect(); }
      if (ende) break; if (SystemClock.elapsedRealtime() - auf > 60000) warte = 1000;
      try { Thread.sleep(warte); } catch (InterruptedException e) { /* gleich weiter */ }
      warte = Math.min(warte * 2, 60000); ein = Ein.lies(this);
    }
  }

  private void nimm(String art, String daten) throws Exception {
    if (!"put".equals(art) && !"patch".equals(art)) { if ("cancel".equals(art) || "auth_revoked".equals(art)) throw new Exception(art); return; }
    JSONObject j = new JSONObject(daten); String pfad = j.optString("path", "/"); Object d = j.opt("data");
    synchronized (this) {
      if ("put".equals(art)) lege(pfad, d); else if (d instanceof JSONObject) for (Iterator<String> k = ((JSONObject) d).keys(); k.hasNext(); ) { String x = k.next(); lege(pfad + "/" + x, ((JSONObject) d).opt(x)); }
    }
    h.post(this::pruefe);
  }

  /** einen Wert an seinen Platz im kleinen Abbild von „vc“ setzen (null = weg) */
  private void lege(String pfad, Object d) throws Exception {
    boolean weg = d == null || d == JSONObject.NULL; JSONObject o = vc; String[] t = pfad.replaceAll("^/+|/+$", "").split("/+");
    if (t.length == 1 && t[0].isEmpty()) { vc = !weg && d instanceof JSONObject ? (JSONObject) d : new JSONObject(); return; }
    for (int i = 0; i < t.length - 1; i++) { JSONObject n = o.optJSONObject(t[i]); if (n == null) { if (weg) return; n = new JSONObject(); o.put(t[i], n); } o = n; }
    if (weg) o.remove(t[t.length - 1]); else o.put(t[t.length - 1], d);
  }

  // ---------- Klingeln ----------
  private void pruefe() {
    long jetzt = SystemClock.elapsedRealtime(); String wer = null, neu = ""; boolean lebt = false;
    synchronized (this) {
      for (Iterator<String> k = vc.keys(); k.hasNext(); ) {
        String id = k.next(); JSONObject o = vc.optJSONObject(id); if (o == null) continue;
        long hb = o.optLong("hb"); long[] p = puls.get(id); boolean takt = p != null && p[0] != hb; if (p == null) puls.put(id, p = new long[]{hb, jetzt, 0}); else if (takt) { p[0] = hb; p[1] = jetzt; p[2] = 1; }
        boolean frisch = p[2] == 1 || Math.abs(System.currentTimeMillis() + versatz - o.optLong("at")) < 60000;
        if (!ein.fuerUns(o) || !frisch || jetzt - p[1] > 13000) continue;
        if (id.equals(ruf)) { lebt = true; nurSeite = ""; } else if (!fertig.contains(id) && neu.isEmpty()) { neu = id; JSONObject f = o.optJSONObject("f"); wer = f == null ? "" : f.optString("n"); }
      }
      if (puls.size() > 40) puls.clear();
    }
    if (!ruf.isEmpty() && !lebt && !ruf.equals(nurSeite)) { Log.i(Ein.TAG, "Anruf vorbei"); boolean weg; synchronized (this) { JSONObject o = vc.optJSONObject(ruf); weg = o == null || "r".equals(o.optString("st")); } if (weg) verpasst(); fertig.add(ruf); aus(); Haupt a = Haupt.offen; if (a != null) a.sperre(false); }
    if (ruf.isEmpty() && !neu.isEmpty()) klingel(neu, wer);
  }

  /** Der Dienst macht immer den Ton (über den Wecker-Kanal, also auch bei leise gestelltem Tablet), die Seite zeigt groß, wer anruft, und sagt es an */
  private void klingel(final String id, final String wer) {
    final Haupt a = Haupt.offen; boolean vorn = a != null && a.vorn && a.geladen; rufWer = wer == null ? "" : wer;
    /* am Handy zuerst die Mitteilung: Solange der Bildschirm noch dunkel ist, öffnet Android den Anruf damit in voller Größe, auch über dem Sperrbildschirm. Der Bildschirm geht kurz danach an (los) */
    if (ein.gast && !vorn) auf(id, wer);
    beginne(id); if (vorn) a.schau(id); else if (!ein.gast) auf(id, wer); nachVorn(id, wer, 0);
    /* zeigt die Seite nichts, noch einmal anstoßen */
    /* am Handy nur, wenn die App vorn ist: Liegt sie hinten, steht dort die Mitteilung und wartet auf den Tipp */
    h.postDelayed(() -> { Haupt b = Haupt.offen; if (!id.equals(ruf) || id.equals(gezeigt) || ein.gast && (b == null || !b.vorn)) return; if (b == null) auf(id, wer); else if (b.geladen) b.schau(id); }, 6000);
    h.postDelayed(() -> { Haupt b = Haupt.offen; if (id.equals(ruf) && !id.equals(gezeigt) && b != null && b.geladen && (!ein.gast || b.vorn)) b.laden(id); }, 13000);
  }

  private void beginne(final String id) {
    ruf = id; rufSeit = SystemClock.elapsedRealtime(); Log.i(Ein.TAG, "klingelt " + id); los(id); h.postDelayed(() -> { if (id.equals(ruf)) { verpasst(); fertig.add(id); aus(); } }, DAUER); h.removeCallbacks(nach); h.postDelayed(nach, 5000);
  }

  /** Die Seite zeigt diesen Anruf jetzt: Die Mitteilung braucht es nicht mehr. War die Seite schneller als der Dienst, fängt er jetzt an zu klingeln */
  void klingelt(final String id) { h.post(() -> { gezeigt = id; Log.i(Ein.TAG, "Seite zeigt " + id); Haupt v = Haupt.offen; if (!ein.gast || v != null && v.vorn) mitteilungWeg(); if (id.equals(ruf) || fertig.contains(id)) return; if (!ruf.isEmpty()) aus(); nurSeite = id; String wer; synchronized (this) { JSONObject o = vc.optJSONObject(id), f = o == null ? null : o.optJSONObject("f"); wer = f == null ? "" : f.optString("n"); } rufWer = wer; beginne(id); nachVorn(id, wer, 0); }); }

  /** Verlässt jemand den Planer genau in dem Moment, in dem es klingelt, sähe man den Anruf nicht: in den ersten fünf Sekunden dreimal nachsehen, ob er vorn ist, und ihn sonst holen */
  private void nachVorn(final String id, final String wer, final int mal) {
    h.postDelayed(() -> {
      if (!id.equals(ruf)) return; Haupt a = Haupt.offen;
      if (a == null || !a.vorn) { Log.i(Ein.TAG, "nach vorn " + id); if (!ein.gast || !steht()) auf(id, wer); } else if (id.equals(gezeigt)) mitteilungWeg();
      if (mal < (ein.gast ? 0 : 2)) nachVorn(id, wer, mal + 1);
    }, mal == 0 ? 1500 : 2000);
  }
  /** angenommen, abgelehnt oder aufgelegt */
  void ruhe() { h.post(() -> { if (!ruf.isEmpty()) fertig.add(ruf); if (!gezeigt.isEmpty()) fertig.add(gezeigt); aus(); }); }
  /** solange die Seite spricht („Papa ruft an!“), klingelt es leiser */
  static void leiser(final boolean an) { final Wache w = ich; if (w != null) w.h.post(() -> { if (w.ton != null) try { w.ton.setVolume(an ? .2f : 1f, an ? .2f : 1f); } catch (Exception e) { /* gerade aus */ } }); }

  /** solange es klingelt, alle paar Sekunden prüfen, ob der Anrufer noch dran ist */
  private void nachsehen() { if (ruf.isEmpty()) return; pruefe(); h.removeCallbacks(nach); h.postDelayed(nach, 4000); }

  private void los(String id) {
    schreib(id + "/ri/" + ein.id, "1"); final boolean g = ein.gast;
    /* am Handy einen Moment später: Erst soll die Mitteilung den Anruf in voller Größe öffnen (das geht nur, solange der Bildschirm noch dunkel ist). Klappt das nicht, geht er so trotzdem an */
    if (g) h.postDelayed(() -> { if (id.equals(ruf)) licht(); }, 900); else licht();
    try {
      AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE); ton = new MediaPlayer();
      if (g) {
        ton.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()); laut = -1;
        if (am.getRingerMode() != AudioManager.RINGER_MODE_SILENT) zittere(true);
        tasteAn();
      } else {
        int max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM), soll = Math.round(max * .85f); laut = am.getStreamVolume(AudioManager.STREAM_ALARM);
        if (laut < soll) am.setStreamVolume(AudioManager.STREAM_ALARM, soll, 0); else laut = -1;
        ton.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
      }
      android.content.res.AssetFileDescriptor f = getResources().openRawResourceFd(R.raw.klingel); ton.setDataSource(f.getFileDescriptor(), f.getStartOffset(), f.getLength()); f.close(); ton.setLooping(true); ton.prepare(); ton.start(); Log.i(Ein.TAG, "Ton an");
    } catch (Exception e) { Log.w(Ein.TAG, "Ton: " + e); }
  }

  private void licht() {
    try {
      if (hell != null && hell.isHeld()) return; PowerManager p = (PowerManager) getSystemService(POWER_SERVICE);
      hell = p.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP | PowerManager.ON_AFTER_RELEASE, "planer:klingelt"); hell.acquire(DAUER + 3000);
    } catch (Exception e) { Log.w(Ein.TAG, "Bildschirm: " + e); }
  }

  @SuppressWarnings("deprecation")
  private void zittere(boolean an) {
    try {
      Vibrator v = (Vibrator) getSystemService(VIBRATOR_SERVICE); if (v == null || !v.hasVibrator()) return;
      if (!an) { if (zittert) v.cancel(); zittert = false; return; }
      long[] m = {0, 900, 700}; zittert = true;
      if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createWaveform(m, 0), new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()); else v.vibrate(m, 0);
    } catch (Exception e) { Log.i(Ein.TAG, "Vibrieren: " + e); }
  }

  /** wie bei einem Telefon: Wer beim Klingeln die Ein-Taste drückt, hat Ruhe – der Anruf selbst bleibt stehen */
  private void tasteAn() {
    if (taste != null) return;
    taste = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) { if (!ruf.isEmpty() && SystemClock.elapsedRealtime() - rufSeit > 2500) { Log.i(Ein.TAG, "still (Taste)"); tonAus(); } } };
    try { registerReceiver(taste, new IntentFilter(Intent.ACTION_SCREEN_OFF)); } catch (Exception e) { taste = null; }
  }
  private void tasteAus() { if (taste != null) try { unregisterReceiver(taste); } catch (Exception e) { /* schon weg */ } taste = null; }

  /** am Handy: Niemand ist rangegangen – das bleibt als Mitteilung stehen, bis jemand draufschaut */
  private void verpasst() {
    if (!ein.gast || ruf.isEmpty()) return; Haupt a = Haupt.offen; if (a != null && a.vorn) return;
    PendingIntent p = PendingIntent.getActivity(this, 5, new Intent(this, Haupt.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_UPDATE_CURRENT | fest());
    Notification.Builder b = bau("weg").setContentTitle("Verpasster Anruf").setContentText((rufWer.isEmpty() ? "Jemand" : rufWer) + " hat um " + new SimpleDateFormat("HH:mm", Locale.GERMANY).format(new Date()) + " Uhr angerufen").setContentIntent(p).setAutoCancel(true).setCategory(Notification.CATEGORY_MISSED_CALL);
    try { ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).notify(NR_WEG, b.build()); Log.i(Ein.TAG, "verpasst"); } catch (Exception e) { Log.w(Ein.TAG, "Mitteilung: " + e); }
  }
  static void verpasstWeg(Context c) { try { ((NotificationManager) c.getSystemService(NOTIFICATION_SERVICE)).cancel(NR_WEG); } catch (Exception e) { /* keine da */ } }

  /** die App nach vorn holen – direkt, und zur Sicherheit über eine Mitteilung in voller Größe */
  private void auf(String id, String wer) {
    Intent i = new Intent(this, Haupt.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT).putExtra("ruf", id);
    PendingIntent p = PendingIntent.getActivity(this, 3, i, PendingIntent.FLAG_UPDATE_CURRENT | fest());
    Notification.Builder b = bau("ruf").setContentTitle((wer == null || wer.isEmpty() ? "Jemand" : wer) + " ruft an").setContentText("Antippen und annehmen").setContentIntent(p).setFullScreenIntent(p, true).setAutoCancel(true).setCategory(Notification.CATEGORY_CALL);
    if (Build.VERSION.SDK_INT < 26) b.setPriority(Notification.PRIORITY_MAX);
    try { ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).notify(NR_RUF, b.build()); } catch (Exception e) { Log.w(Ein.TAG, "Mitteilung: " + e); }
    try { startActivity(i); } catch (Exception e) { Log.w(Ein.TAG, "Öffnen: " + e); }
  }

  /** große Mitteilung, die den Planer öffnet – für den Fall, dass die App sich nicht selbst nach vorn holen darf */
  void melde(String titel, String text, Intent i, String art) {
    PendingIntent p = PendingIntent.getActivity(this, 4, i, PendingIntent.FLAG_UPDATE_CURRENT | fest()); Notification.Builder b = bau("ruf").setContentTitle(titel).setContentText(text).setContentIntent(p).setFullScreenIntent(p, true).setAutoCancel(true).setCategory(art);
    if (Build.VERSION.SDK_INT < 26) b.setPriority(Notification.PRIORITY_MAX);
    try { ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).notify(NR_VORN, b.build()); } catch (Exception e) { Log.w(Ein.TAG, "Mitteilung: " + e); }
  }
  void meldungWeg() { try { ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).cancel(NR_VORN); } catch (Exception e) { /* keine da */ } }

  private void tonAus() {
    if (ton != null) { try { ton.stop(); } catch (Exception e) { /* lief nicht */ } ton.release(); ton = null; Log.i(Ein.TAG, "Ton aus"); }
    if (laut >= 0) { try { ((AudioManager) getSystemService(AUDIO_SERVICE)).setStreamVolume(AudioManager.STREAM_ALARM, laut, 0); } catch (Exception e) { /* egal */ } laut = -1; }
    zittere(false);
  }

  private void aus() {
    tonAus(); tasteAus(); ruf = nurSeite = ""; if (fertig.size() > 60) fertig.clear();
    try { if (hell != null && hell.isHeld()) hell.release(); } catch (Exception e) { /* schon aus */ } hell = null;
    mitteilungWeg();
  }

  /** steht die Mitteilung „ruft an“ noch da? (am Handy: nicht noch einmal anstoßen, sonst blinkt sie) */
  private boolean steht() {
    if (Build.VERSION.SDK_INT < 23) return false;
    try { for (android.service.notification.StatusBarNotification s : ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).getActiveNotifications()) if (s.getId() == NR_RUF) return true; } catch (Exception e) { /* dann eben noch einmal */ }
    return false;
  }

  private void mitteilungWeg() { try { ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).cancel(NR_RUF); } catch (Exception e) { /* keine da */ } }

  private void schreib(final String pfad, final String wert) {
    new Thread(() -> {
      HttpURLConnection c = null;
      try { c = (HttpURLConnection) new URL(ein.db + "/k/" + ein.fk + "/vc/" + pfad + ".json").openConnection(); c.setRequestMethod("PUT"); c.setDoOutput(true); c.setConnectTimeout(8000); c.setReadTimeout(8000); OutputStream o = c.getOutputStream(); o.write(wert.getBytes("UTF-8")); o.close(); c.getResponseCode(); }
      catch (Exception e) { Log.i(Ein.TAG, "Rückmeldung: " + e); } finally { if (c != null) c.disconnect(); }
    }).start();
  }

  // ---------- Mitteilungen ----------
  private void kanaele() {
    if (Build.VERSION.SDK_INT < 26) return; NotificationManager n = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
    NotificationChannel a = new NotificationChannel("wache", "Bereit für Anrufe", NotificationManager.IMPORTANCE_MIN), b = new NotificationChannel("ruf", "Anrufe der Familie", NotificationManager.IMPORTANCE_HIGH);
    a.setShowBadge(false); b.setSound(null, null); b.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC); n.createNotificationChannel(a); n.createNotificationChannel(b);
    NotificationChannel c = new NotificationChannel("weg", "Verpasste Anrufe", NotificationManager.IMPORTANCE_DEFAULT); c.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC); n.createNotificationChannel(c);
  }

  private Notification.Builder bau(String kanal) { Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, kanal) : new Notification.Builder(this); return b.setSmallIcon(R.drawable.hoerer).setColor(0xFFE0603F); }

  private Notification still() {
    PendingIntent p = PendingIntent.getActivity(this, 1, new Intent(this, Haupt.class), PendingIntent.FLAG_UPDATE_CURRENT | fest());
    Notification.Builder b = bau("wache").setContentTitle(ein.wand ? "Der Familienplaner läuft" : "Bereit für Anrufe").setContentText(ein.wand ? "Er passt auf Anrufe, Wecker und die Haustür auf" : ein.gast ? "Deine Familie kann dich hier anrufen" : "Mama und Papa können hier anrufen").setContentIntent(p).setOngoing(true); if (Build.VERSION.SDK_INT < 26) b.setPriority(Notification.PRIORITY_MIN); return b.build();
  }
}
