package de.familienplaner.tablet;

import android.app.Notification;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Das Tablet an der Wand: Dort soll der Planer immer vorn sein und der Bildschirm an.
 * – Nach dem Einschalten geht er von selbst auf, nach einem Absturz auch.
 * – Hat jemand eine andere App geöffnet, kommt er nach ein paar Minuten zurück. Vorher steht unten ein Hinweis mit „Noch nicht“.
 * – Lebt die Seite nicht mehr, wird sie neu aufgebaut.
 * – Ist jemand an der Haustür (oder klingelt ein Wecker), holt die Seite sich selbst nach vorn. Ist der Planer ganz zu, passt dieser Teil auf „cam/ring“ auf.
 * Was genau passiert, entscheidet die Webseite. Hier steht nur, was sie nicht selbst kann.
 */
final class Wand {
  static final int TAKT = 10000, HINWEIS = 20;
  private final Wache w;
  private final Handler h = new Handler(Looper.getMainLooper());
  private final Runnable uhr = this::takt, zaehl = this::zaehle;
  private PowerManager.WakeLock kern, licht;
  private long weg, ruheBis, dunkel;                      // seit wann etwas anderes vorn ist · „Noch nicht“ gilt bis · seit wann der Bildschirm über dem Planer dunkel ist
  private boolean nachtWar, an;
  private View hinweis;
  private TextView zeile;
  private int rest;
  private Thread faden;
  private volatile HttpURLConnection leitung;
  private volatile boolean ende;
  private String tuer = "";
  private long versatz;

  Wand(Wache w) { this.w = w; }

  void los() {
    if (an) return; an = true; ende = false; nachtWar = w.ein().nachts();
    try { kern = strom().newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "planer:wand"); kern.setReferenceCounted(false); kern.acquire(); } catch (Exception e) { Log.w(Ein.TAG, "wach: " + e); }      // das Tablet hängt am Strom; so laufen Wecker und Haustür auch bei dunklem Bildschirm
    faden = new Thread(this::hoere, "planer-tuer"); faden.start(); h.post(uhr);
  }

  void aus() {
    an = false; ende = true; h.removeCallbacksAndMessages(null); hinweisWeg(); trenne(); if (faden != null) faden.interrupt(); faden = null;
    try { if (kern != null && kern.isHeld()) kern.release(); } catch (Exception e) { /* schon frei */ } kern = null;
  }

  private PowerManager strom() { return (PowerManager) w.getSystemService(Context.POWER_SERVICE); }
  void trenne() { final HttpURLConnection c = leitung; if (c != null) new Thread(c::disconnect).start(); }

  /** nach dem Einschalten oder wenn das System den Dienst neu gestartet hat */
  void start(final String warum, long ms) { h.postDelayed(() -> { Haupt a = Haupt.offen; if (an && (a == null || !a.vorn)) { boolean nacht = w.ein().nachts(); hole(w.ein().hell && !nacht, warum, ""); } }, ms); }

  // ---------- alle zehn Sekunden ----------
  private void takt() {
    h.removeCallbacks(uhr); if (!an) return; h.postDelayed(uhr, TAKT);
    final Ein e = w.ein(); final Haupt a = Haupt.offen; final long t = SystemClock.elapsedRealtime(); final boolean hell = strom().isInteractive(), nacht = e.nachts();
    if (a != null) a.lebst();
    boolean morgen = nachtWar && !nacht; nachtWar = nacht;
    if (morgen && !hell && e.hell) { hole(true, "Morgen", ""); return; }
    if (a != null && a.vorn && hell) { weg = dunkel = 0; hinweisWeg(); return; }
    if (a != null && a.oben) {                                    // der Planer liegt obenauf, nur der Bildschirm ist aus: Das war jemand mit der Taste – oder die Nachtruhe
      weg = 0; hinweisWeg(); if (hell || nacht || !e.hell || a.wachVor) { dunkel = 0; return; }
      if (dunkel == 0) dunkel = t; else if (t - dunkel > 30000) { dunkel = 0; hole(true, "Bildschirm soll an bleiben", ""); }
      return;
    }
    if (weg == 0) weg = t;
    if (e.zur <= 0 || t < ruheBis || t - weg < e.zur * 60000L || Wache.klingeltGerade()) return;
    if (!hell) { if (!nacht) hole(e.hell, "zurück (Bildschirm war aus)", ""); return; }
    zeig();
  }

  /** etwas anderes ist jetzt vorn */
  void gegangen() { h.post(() -> { if (weg == 0) weg = SystemClock.elapsedRealtime(); }); frei(); }

  /** Der Planer ist zu und fragt die Haustür nicht mehr ab: Die Zwischenstation soll sofort übernehmen und nicht erst warten, bis sein Lebenszeichen alt ist */
  private void frei() {
    new Thread(() -> { HttpURLConnection c = null; try { Ein e = w.ein(); c = (HttpURLConnection) new URL(e.db + "/k/" + e.fk + "/cam/bell/tp.json").openConnection(); c.setRequestMethod("DELETE"); c.setConnectTimeout(8000); c.setReadTimeout(8000); c.getResponseCode(); } catch (Exception e) { Log.i(Ein.TAG, "Tür: " + e); } finally { if (c != null) c.disconnect(); } }).start();
  }

  // ---------- nach vorn holen ----------
  /** hell = auch den Bildschirm einschalten · was = „bell“: die Kamera der Haustür zeigen */
  void hole(final boolean hell, final String warum, final String was) {
    hinweisWeg(); weg = 0; Log.i(Ein.TAG, "holt den Planer: " + warum);
    if (hell) mach(9000);
    Haupt a = Haupt.offen; if (a != null) a.licht(hell);
    Intent i = new Intent(w, Haupt.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT).putExtra("hell", hell); if (!was.isEmpty()) i.putExtra("was", was);
    if (Build.VERSION.SDK_INT >= 29 && !darfUeber()) w.melde("Der Familienplaner ist zu", "Antippen, dann ist er wieder da", i, Notification.CATEGORY_REMINDER);
    try { w.startActivity(i); } catch (Exception e) { Log.w(Ein.TAG, "Öffnen: " + e); }
  }

  @SuppressWarnings("deprecation")
  private void mach(long ms) {
    try {
      if (licht != null && licht.isHeld()) licht.release();
      licht = strom().newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP | PowerManager.ON_AFTER_RELEASE, "planer:licht"); licht.setReferenceCounted(false); licht.acquire(ms);
    } catch (Exception e) { Log.w(Ein.TAG, "Bildschirm: " + e); }
  }

  boolean darfUeber() { return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(w); }

  // ---------- Hinweis „kommt gleich zurück“ ----------
  private int dp(float v) { return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, w.getResources().getDisplayMetrics())); }

  private TextView knopf(String t, int farbe, int schrift, View.OnClickListener l) {
    TextView k = new TextView(w); k.setText(t); k.setTextColor(schrift); k.setTextSize(17); k.setTypeface(Typeface.DEFAULT_BOLD); k.setGravity(Gravity.CENTER); k.setPadding(dp(18), dp(12), dp(18), dp(12)); k.setSingleLine(true);
    GradientDrawable g = new GradientDrawable(); g.setColor(farbe); g.setCornerRadius(dp(16)); k.setBackground(g); k.setOnClickListener(l);
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT); p.leftMargin = dp(10); k.setLayoutParams(p); return k;
  }

  @SuppressWarnings("deprecation")
  private void zeig() {
    if (hinweis != null) return; if (!darfUeber()) { hole(w.ein().hell, "zurück", ""); return; }
    LinearLayout l = new LinearLayout(w); l.setOrientation(LinearLayout.HORIZONTAL); l.setGravity(Gravity.CENTER_VERTICAL); l.setPadding(dp(20), dp(12), dp(14), dp(12));
    GradientDrawable g = new GradientDrawable(); g.setColor(0xF21D1F24); g.setCornerRadius(dp(24)); l.setBackground(g);
    zeile = new TextView(w); zeile.setTextColor(Color.WHITE); zeile.setTextSize(17); zeile.setMaxWidth(Math.max(dp(130), w.getResources().getDisplayMetrics().widthPixels - dp(300))); l.addView(zeile);      // auf schmalen Tablets lieber zwei Zeilen Text als ein gequetschter Knopf
    l.addView(knopf("Noch nicht", 0xFF4A4E57, Color.WHITE, v -> { ruheBis = SystemClock.elapsedRealtime() + Math.max(30, w.ein().zur) * 60000L; hinweisWeg(); Log.i(Ein.TAG, "noch nicht"); }));
    l.addView(knopf("Jetzt", 0xFFE0603F, Color.WHITE, v -> hole(w.ein().hell, "Jetzt getippt", "")));
    WindowManager.LayoutParams p = new WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE,
      WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT);
    p.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL; p.y = dp(40); p.setTitle("Familienplaner Hinweis");
    try { ((WindowManager) w.getSystemService(Context.WINDOW_SERVICE)).addView(l, p); hinweis = l; } catch (Exception e) { Log.w(Ein.TAG, "Hinweis: " + e); hole(w.ein().hell, "zurück", ""); return; }
    rest = HINWEIS; Log.i(Ein.TAG, "Hinweis: kommt gleich zurück"); zaehle();
  }

  private void zaehle() {
    if (hinweis == null) return; Haupt a = Haupt.offen; if (a != null && a.vorn) { hinweisWeg(); return; }
    if (rest <= 0) { hole(w.ein().hell, "zurück", ""); return; }
    zeile.setText("📅 Der Planer kommt in " + rest + " Sekunden zurück"); rest--; h.postDelayed(zaehl, 1000);
  }

  private void hinweisWeg() { h.removeCallbacks(zaehl); if (hinweis == null) return; try { ((WindowManager) w.getSystemService(Context.WINDOW_SERVICE)).removeView(hinweis); } catch (Exception e) { /* schon weg */ } hinweis = null; zeile = null; }

  // ---------- Haustür, falls der Planer ganz zu ist ----------
  private void hoere() {
    long warte = 2000;
    while (!ende) {
      HttpURLConnection c = null; long auf = SystemClock.elapsedRealtime();
      try {
        Ein e = w.ein(); c = (HttpURLConnection) new URL(e.db + "/k/" + e.fk + "/cam/ring.json").openConnection();
        c.setRequestProperty("Accept", "text/event-stream"); c.setRequestProperty("Cache-Control", "no-cache"); c.setConnectTimeout(15000); c.setReadTimeout(80000); c.setUseCaches(false);
        leitung = c; if (c.getResponseCode() != 200) throw new Exception("HTTP " + c.getResponseCode()); long d = c.getHeaderFieldDate("Date", 0); if (d > 0) versatz = d - System.currentTimeMillis();
        BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8")); String art = "", z; warte = 2000;
        while (!ende && (z = r.readLine()) != null) {
          if (z.startsWith("event:")) art = z.substring(6).trim(); else if (z.startsWith("data:") && "put".equals(art)) { JSONObject j = new JSONObject(z.substring(5).trim()); if ("/".equals(j.optString("path"))) melde(j.optJSONObject("data")); }
          else if (z.startsWith("data:") && ("cancel".equals(art) || "auth_revoked".equals(art))) throw new Exception(art);
        }
      } catch (Exception e) { if (!ende) Log.i(Ein.TAG, "Tür-Leitung: " + e); }
      finally { leitung = null; if (c != null) c.disconnect(); }
      if (ende) break; if (SystemClock.elapsedRealtime() - auf > 60000) warte = 2000;
      try { Thread.sleep(warte); } catch (InterruptedException e) { /* gleich weiter */ } warte = Math.min(warte * 2, 60000);
    }
  }

  private void melde(JSONObject r) {
    if (r == null) return; String id = r.optString("id"); if (id.isEmpty() || id.equals(tuer)) return; tuer = id;
    if (System.currentTimeMillis() + versatz - r.optLong("w") > 90000) return;                              // beim Verbinden liegt noch die letzte Meldung da
    h.postDelayed(() -> { Haupt a = Haupt.offen; if (!an || a != null && a.lebt()) return; hole(true, "Haustür", "bell"); }, 300);      // lebt die Seite, macht sie das selbst
  }
}
