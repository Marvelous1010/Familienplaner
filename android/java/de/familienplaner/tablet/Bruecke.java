package de.familienplaner.tablet;

import android.Manifest;
import android.app.KeyguardManager;
import android.app.NotificationManager;
import android.content.ClipData;
import android.content.ContentValues;
import android.content.Intent;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.PowerManager;
import android.os.SystemClock;
import android.print.PrintAttributes;
import android.print.PrintManager;
import android.provider.MediaStore;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.util.Base64;
import android.util.Log;
import android.webkit.JavascriptInterface;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Locale;

/** Was die Webseite von der App braucht: Klingeln einrichten, vorlesen, Bildschirm an lassen, Erlaubnisse. In der Seite heißt das „Planer“. Es gibt nichts heraus, was die Seite nicht selbst eingetragen hat. */
final class Bruecke {
  private final Haupt a;
  private TextToSpeech tts;
  private volatile int sprache;           // 0 lädt noch, 1 bereit, -1 geht hier nicht
  private int musik = -1;
  private Ohr ohr;
  private String hoerSprache = "";       // wartet auf die Erlaubnis fürs Mikrofon

  Bruecke(Haupt a) {
    this.a = a;
    tts = new TextToSpeech(a.getApplicationContext(), s -> {
      if (s != TextToSpeech.SUCCESS || tts == null) { sprache = -1; js("PlanerApp&&PlanerApp('stimmen')"); return; }
      int l = tts.setLanguage(Locale.GERMANY); sprache = l == TextToSpeech.LANG_MISSING_DATA || l == TextToSpeech.LANG_NOT_SUPPORTED ? -1 : 1;
      tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
        @Override public void onStart(String id) { Wache.leiser(true); sag(id, "start"); }
        @Override public void onDone(String id) { Wache.leiser(false); sag(id, "end"); }
        @Override public void onError(String id) { Wache.leiser(false); sag(id, "error"); }
        @Override public void onStop(String id, boolean mitten) { Wache.leiser(false); sag(id, "stop"); }
        private void sag(String id, String w) { if (id != null && id.matches("[\\w-]{1,40}")) js("PlanerApp&&PlanerApp('" + w + "','" + id + "')"); }
      });
      js("window.PlanerApp&&PlanerApp('stimmen')");
    });
  }

  void zu() { try { tts.stop(); tts.shutdown(); } catch (Exception e) { /* schon zu */ } tts = null; if (ohr != null) ohr.weg(); }
  void js(final String s) { a.runOnUiThread(() -> { if (a.web != null) a.web.evaluateJavascript("try{" + s.replaceFirst("^PlanerApp&&", "window.PlanerApp&&") + "}catch(e){}", null); }); }
  /** Erlaubnisse oder Zustand können sich geändert haben */
  void melde() { js("window.PlanerApp&&PlanerApp('stand')"); }

  @JavascriptInterface public String stand() {
    JSONObject j = new JSONObject();
    try {
      PowerManager p = (PowerManager) a.getSystemService(Haupt.POWER_SERVICE); Ein e = Ein.lies(a);
      j.put("nr", BuildInfo.NR).put("sdk", Build.VERSION.SDK_INT).put("geraet", Build.MANUFACTURER + " " + Build.MODEL)
        .put("kamera", a.darf(Manifest.permission.CAMERA)).put("mikro", a.darf(Manifest.permission.RECORD_AUDIO))
        .put("vorn", Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(a)).put("akku", Build.VERSION.SDK_INT < 23 || p.isIgnoringBatteryOptimizations(a.getPackageName()))
        .put("meld", Build.VERSION.SDK_INT < 24 || ((NotificationManager) a.getSystemService(Haupt.NOTIFICATION_SERVICE)).areNotificationsEnabled())
        .put("an", e.an).put("dienst", Wache.laeuft).put("seit", Wache.laeuft && Wache.verbunden > 0 ? (SystemClock.elapsedRealtime() - Wache.verbunden) / 1000 : -1).put("sprache", sprache)
        .put("gast", e.gast).put("voll", Build.VERSION.SDK_INT < 34 || ((NotificationManager) a.getSystemService(Haupt.NOTIFICATION_SERVICE)).canUseFullScreenIntent())
        .put("ohr", Ohr.da(a)).put("sperre", ((KeyguardManager) a.getSystemService(Haupt.KEYGUARD_SERVICE)).isDeviceSecure()).put("ton", ton()).put("wand", a.wand).put("zur", e.zur).put("web", a.fassung()).put("tapo", Lampen.von(a).hatKonto());
    } catch (Exception x) { Log.w(Ein.TAG, "Stand: " + x); }
    return j.toString();
  }

  /** { db, fk, id, m, w, an }: für wen dieses Gerät klingelt. Auf eine andere Familie umstellen kann es nur die Seite selbst (k: Losungswort, siehe Lampen.java) */
  @JavascriptInterface public void einrichten(String j) { try { JSONObject o = new JSONObject(j); if (!o.optString("db").startsWith(BuildInfo.PROBE ? "http" : "https://")) return; Ein alt = Ein.lies(a); if (!alt.fk.isEmpty() && (!alt.fk.equals(o.optString("fk")) || !alt.db.equals(o.optString("db"))) && !Lampen.echt(o.optString("k"))) return; Ein.setz(a.getApplicationContext(), o); } catch (Exception e) { Log.w(Ein.TAG, "einrichten: " + e); } }

  /** Die Seite zeigt den Anruf: Der Dienst klingelt dazu, und die Ansage („Papa ruft an!“) ist laut genug */
  @JavascriptInterface public void klingelt(String id) { if (id == null || !id.matches("\\w{4,60}")) return; Wache w = Wache.ich; if (w != null) w.klingelt(id); if (!leise()) lauter(true); a.sperre(true); }
  /** ein Handy, das auf lautlos oder Vibrieren steht: Dann bleibt auch die App still */
  private boolean leise() { try { return Ein.lies(a).gast && ((AudioManager) a.getSystemService(Haupt.AUDIO_SERVICE)).getRingerMode() != AudioManager.RINGER_MODE_NORMAL; } catch (Exception e) { return false; } }
  /** Anruf angenommen, abgelehnt oder vorbei */
  @JavascriptInterface public void ruhe(boolean gespraech) { Wache w = Wache.ich; if (w != null) w.ruhe(); if (!gespraech) { lauter(false); a.sperre(false); } }

  private synchronized void lauter(boolean an) {
    AudioManager m = (AudioManager) a.getSystemService(Haupt.AUDIO_SERVICE); int max = m.getStreamMaxVolume(AudioManager.STREAM_MUSIC), v = m.getStreamVolume(AudioManager.STREAM_MUSIC), soll = Math.round(max * .8f);
    try { if (an && musik < 0 && v < soll) { musik = v; m.setStreamVolume(AudioManager.STREAM_MUSIC, soll, 0); } else if (!an && musik >= 0) { m.setStreamVolume(AudioManager.STREAM_MUSIC, musik, 0); musik = -1; } } catch (Exception e) { Log.i(Ein.TAG, "Lautstärke: " + e); }
  }

  /** Tapo-Lampen im eigenen WLAN: ein Auftrag der Seite, { i Nummer, a: konto | suche | frage | weg, … }. Die Antwort kommt als PlanerApp('tapo', …) – was die Seite darf und was sie nie zu sehen bekommt, steht in Lampen.java */
  @JavascriptInterface public void tapo(String j) { Lampen.von(a).auftrag(a, j); }

  /** Kameras direkt im eigenen WLAN: öffnet das Testfenster der App, die Codes bleiben dort (Augen.java) */
  @JavascriptInterface public void augen(String j) { Augen.auftrag(a, j); }

  @JavascriptInterface public void wach(boolean an) { a.wach(an); }
  /** Haustür, Wecker, Timer: den Planer nach vorn holen und den Bildschirm einschalten. Gibt es nur am Tablet an der Wand. nurDunkel: nicht, wenn gerade jemand etwas anderes anschaut */
  @JavascriptInterface public void vor(String warum, boolean nurDunkel) { if (nurDunkel && a.bildschirm()) return; Wache.vor(a, String.valueOf(warum).replaceAll("[^\\wäöüÄÖÜß -]", "")); }
  /** Helligkeit, solange der Planer vorn ist: 0 bis 1, -1 = wie am Tablet eingestellt */
  @JavascriptInterface public void hell(float v) { a.hell(v); }
  /** Lautstärke des Tablets in Prozent */
  @JavascriptInterface public void ton(int p) { try { AudioManager m = (AudioManager) a.getSystemService(Haupt.AUDIO_SERVICE); m.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(m.getStreamMaxVolume(AudioManager.STREAM_MUSIC) * Math.max(0, Math.min(100, p)) / 100f), 0); } catch (Exception e) { Log.i(Ein.TAG, "Lautstärke: " + e); } }
  private int ton() { AudioManager m = (AudioManager) a.getSystemService(Haupt.AUDIO_SERVICE); int x = m.getStreamMaxVolume(AudioManager.STREAM_MUSIC); return x > 0 ? Math.round(100f * m.getStreamVolume(AudioManager.STREAM_MUSIC) / x) : 0; }

  // ---------- Zuhören ----------
  @JavascriptInterface public boolean ohrDa() { return Ohr.da(a); }
  @JavascriptInterface public void hoer(String sprache) { final String s = String.valueOf(sprache).matches("[A-Za-z]{2,3}(-[A-Za-z0-9]{2,8})*") ? sprache : "de-DE"; a.runOnUiThread(() -> { if (!a.darf(Manifest.permission.RECORD_AUDIO)) { hoerSprache = s; a.bitte(Manifest.permission.RECORD_AUDIO); return; } if (ohr == null) ohr = new Ohr(this, a); ohr.los(s); }); }
  @JavascriptInterface public void hoerFertig() { a.runOnUiThread(() -> { if (ohr != null) ohr.fertig(); }); }
  @JavascriptInterface public void hoerWeg() { a.runOnUiThread(() -> { hoerSprache = ""; if (ohr != null) ohr.weg(); }); }
  /** eine Frage nach einer Erlaubnis ist beantwortet */
  void erlaubt() { final String s = hoerSprache; hoerSprache = ""; if (s.isEmpty()) return; if (a.darf(Manifest.permission.RECORD_AUDIO)) hoer(s); else js("window.PlanerApp&&PlanerApp('ohr','fehler','not-allowed')"); }

  // ---------- Dateien: drucken, teilen, öffnen, in „Downloads“ sichern ----------
  private File leg(String name, String b64) throws Exception { File f = new File(Ablage.ordner(a), Ablage.sauber(name)); try (FileOutputStream o = new FileOutputStream(f)) { o.write(Base64.decode(b64, Base64.DEFAULT)); } return f; }
  private void fehlt(String was) { js("window.PlanerApp&&PlanerApp('gehtnicht','" + was + "')"); }

  @JavascriptInterface public void drucke(String name, String b64, final boolean quer) {
    try { final File f = leg(name, b64); a.runOnUiThread(() -> { try { PrintAttributes.MediaSize m = PrintAttributes.MediaSize.ISO_A4; ((PrintManager) a.getSystemService(Haupt.PRINT_SERVICE)).print(f.getName(), new Druck(f), new PrintAttributes.Builder().setMediaSize(quer ? m.asLandscape() : m.asPortrait()).build()); } catch (Exception e) { Log.w(Ein.TAG, "drucken: " + e); fehlt("drucken"); } }); }
    catch (Exception e) { Log.w(Ein.TAG, "drucken: " + e); fehlt("drucken"); }
  }

  /** { text, titel, l: [{ n, b }] } */
  @JavascriptInterface public void teile(String j) {
    try {
      JSONObject o = new JSONObject(j); JSONArray l = o.optJSONArray("l"); ArrayList<Uri> u = new ArrayList<>(); String art = "text/plain";
      if (l != null) for (int i = 0; i < l.length(); i++) { File f = leg(l.getJSONObject(i).getString("n"), l.getJSONObject(i).getString("b")); u.add(Ablage.uri(f.getName())); art = i == 0 || art.equals(Ablage.art(f.getName())) ? Ablage.art(f.getName()) : "*/*"; }
      Intent s = new Intent(u.size() > 1 ? Intent.ACTION_SEND_MULTIPLE : Intent.ACTION_SEND).setType(art).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION); String t = o.optString("text"), k = o.optString("titel"); if (!t.isEmpty()) s.putExtra(Intent.EXTRA_TEXT, t); if (!k.isEmpty()) s.putExtra(Intent.EXTRA_SUBJECT, k);
      if (u.size() == 1) s.putExtra(Intent.EXTRA_STREAM, u.get(0)); else if (u.size() > 1) s.putParcelableArrayListExtra(Intent.EXTRA_STREAM, u);
      if (!u.isEmpty()) { ClipData c = ClipData.newRawUri("", u.get(0)); for (int i = 1; i < u.size(); i++) c.addItem(new ClipData.Item(u.get(i))); s.setClipData(c); }
      a.startActivity(Intent.createChooser(s, k.isEmpty() ? "Teilen" : k).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
    } catch (Exception e) { Log.w(Ein.TAG, "teilen: " + e); fehlt("teilen"); }
  }

  @JavascriptInterface public void oeffne(String name, String b64) {
    try { File f = leg(name, b64); Intent i = new Intent(Intent.ACTION_VIEW).setDataAndType(Ablage.uri(f.getName()), Ablage.art(f.getName())).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION); a.startActivity(Intent.createChooser(i, f.getName())); }
    catch (Exception e) { Log.w(Ein.TAG, "öffnen: " + e); fehlt("oeffnen"); }
  }

  /** legt eine Datei in „Downloads“ ab (vor Android 10 geht stattdessen das Teilen-Menü auf). Antwort: 1 = liegt in Downloads, 0 = über das Teilen-Menü, -1 = ging nicht */
  @JavascriptInterface public int sichere(String name, String b64) {
    try {
      if (Build.VERSION.SDK_INT < 29) { teile(new JSONObject().put("l", new JSONArray().put(new JSONObject().put("n", name).put("b", b64))).toString()); return 0; }
      ContentValues v = new ContentValues(); String n = Ablage.sauber(name); v.put(MediaStore.MediaColumns.DISPLAY_NAME, n); v.put(MediaStore.MediaColumns.MIME_TYPE, Ablage.art(n)); v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
      Uri u = a.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v); try (OutputStream o = a.getContentResolver().openOutputStream(u)) { o.write(Base64.decode(b64, Base64.DEFAULT)); } return 1;
    } catch (Exception e) { Log.w(Ein.TAG, "sichern: " + e); return -1; }
  }
  @JavascriptInterface public void kids(boolean an) { a.kinder = an; }

  /** was der Browser vor dem Umzug mitgegeben hat – genau einmal */
  @JavascriptInterface public String uebergabe() { String u = Haupt.uebergabe; Haupt.uebergabe = ""; return u; }

  @JavascriptInterface public void bitte(final String was) {
    a.runOnUiThread(() -> {
      Uri ich = Uri.parse("package:" + a.getPackageName()); Intent i = null;
      if ("kamera".equals(was)) { a.bitte(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO); return; }
      if ("meld".equals(was) && Build.VERSION.SDK_INT >= 33 && !a.darf("android.permission.POST_NOTIFICATIONS")) { a.bitte("android.permission.POST_NOTIFICATIONS"); return; }
      if ("vorn".equals(was) && Build.VERSION.SDK_INT >= 23) i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, ich);
      if ("akku".equals(was) && Build.VERSION.SDK_INT >= 23) i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, ich);
      if ("voll".equals(was) && Build.VERSION.SDK_INT >= 34) i = new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, ich);
      if ("info".equals(was)) i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, ich);
      if ("pin".equals(was)) i = new Intent(Settings.ACTION_SECURITY_SETTINGS);
      if ("netz".equals(was)) i = new Intent(Intent.ACTION_POWER_USAGE_SUMMARY);
      Intent alles = "netz".equals(was) ? new Intent(Settings.ACTION_SETTINGS) : new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, ich);
      try { a.startActivityForResult(i == null ? alles : i, 7); } catch (Exception e) { try { a.startActivityForResult(alles, 7); } catch (Exception x) { js("window.PlanerApp&&PlanerApp('gehtnicht','" + was.replaceAll("\\W", "") + "')"); } }
    });
  }

  // ---------- Vorlesen (die eingebaute Seite kann es nicht selbst) ----------
  @JavascriptInterface public String stimmen() {
    JSONArray l = new JSONArray();
    try { if (sprache == 1 && tts != null && tts.getVoices() != null) for (Voice v : tts.getVoices()) if (v.getLocale() != null && "de".equals(v.getLocale().getLanguage()) && !v.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)) l.put(new JSONObject().put("n", v.getName()).put("l", v.getLocale().toLanguageTag()).put("q", v.getQuality()).put("o", !v.isNetworkConnectionRequired())); } catch (Exception e) { Log.i(Ein.TAG, "Stimmen: " + e); }
    if (l.length() == 0 && sprache == 1) try { l.put(new JSONObject().put("n", "Deutsch").put("l", "de-DE").put("q", 300).put("o", true)); } catch (Exception e) { /* unmöglich */ }
    return l.toString();
  }
  @JavascriptInterface public void sag(String id, String text, float tempo, float hoehe, float laut, String stimme) {
    TextToSpeech t = tts; if (t == null || sprache != 1) { js("window.PlanerApp&&PlanerApp('error','" + id.replaceAll("[^\\w-]", "") + "')"); return; }
    if (Wache.klingeltGerade() && leise()) { js("window.PlanerApp&&PlanerApp('end','" + id.replaceAll("[^\\w-]", "") + "')"); return; }
    try { if (stimme != null && !stimme.isEmpty() && t.getVoices() != null) for (Voice v : t.getVoices()) if (stimme.equals(v.getName())) { t.setVoice(v); break; } } catch (Exception e) { /* dann die übliche */ }
    t.setSpeechRate(Math.max(.2f, Math.min(3f, tempo))); t.setPitch(Math.max(.3f, Math.min(2f, hoehe))); Bundle b = new Bundle(); b.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, Math.max(0f, Math.min(1f, laut)));
    if (t.speak(text, TextToSpeech.QUEUE_ADD, b, id) != TextToSpeech.SUCCESS) js("window.PlanerApp&&PlanerApp('error','" + id.replaceAll("[^\\w-]", "") + "')");
  }
  @JavascriptInterface public void still() { TextToSpeech t = tts; if (t != null) t.stop(); }
}
