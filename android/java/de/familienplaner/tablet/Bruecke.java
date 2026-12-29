package de.familienplaner.tablet;

import android.Manifest;
import android.app.NotificationManager;
import android.content.Intent;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.util.Log;
import android.webkit.JavascriptInterface;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;

/** Was die Webseite von der App braucht: Klingeln einrichten, vorlesen, Bildschirm an lassen, Erlaubnisse. In der Seite heißt das „Planer“. Es gibt nichts heraus, was die Seite nicht selbst eingetragen hat. */
final class Bruecke {
  private final Haupt a;
  private TextToSpeech tts;
  private volatile int sprache;           // 0 lädt noch, 1 bereit, -1 geht hier nicht
  private int musik = -1;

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

  void zu() { try { tts.stop(); tts.shutdown(); } catch (Exception e) { /* schon zu */ } tts = null; }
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
        .put("an", e.an).put("dienst", Wache.laeuft).put("seit", Wache.laeuft && Wache.verbunden > 0 ? (SystemClock.elapsedRealtime() - Wache.verbunden) / 1000 : -1).put("sprache", sprache);
    } catch (Exception x) { Log.w(Ein.TAG, "Stand: " + x); }
    return j.toString();
  }

  /** { db, fk, id, m, w, an }: für wen dieses Gerät klingelt */
  @JavascriptInterface public void einrichten(String j) { try { JSONObject o = new JSONObject(j); if (!o.optString("db").startsWith(BuildInfo.PROBE ? "http" : "https://")) return; Ein.setz(a.getApplicationContext(), o); } catch (Exception e) { Log.w(Ein.TAG, "einrichten: " + e); } }

  /** Die Seite zeigt den Anruf: Der Dienst klingelt dazu, und die Ansage („Papa ruft an!“) ist laut genug */
  @JavascriptInterface public void klingelt(String id) { if (id == null || !id.matches("\\w{4,60}")) return; Wache w = Wache.ich; if (w != null) w.klingelt(id); lauter(true); a.sperre(true); }
  /** Anruf angenommen, abgelehnt oder vorbei */
  @JavascriptInterface public void ruhe(boolean gespraech) { Wache w = Wache.ich; if (w != null) w.ruhe(); if (!gespraech) { lauter(false); a.sperre(false); } }

  private synchronized void lauter(boolean an) {
    AudioManager m = (AudioManager) a.getSystemService(Haupt.AUDIO_SERVICE); int max = m.getStreamMaxVolume(AudioManager.STREAM_MUSIC), v = m.getStreamVolume(AudioManager.STREAM_MUSIC), soll = Math.round(max * .8f);
    try { if (an && musik < 0 && v < soll) { musik = v; m.setStreamVolume(AudioManager.STREAM_MUSIC, soll, 0); } else if (!an && musik >= 0) { m.setStreamVolume(AudioManager.STREAM_MUSIC, musik, 0); musik = -1; } } catch (Exception e) { Log.i(Ein.TAG, "Lautstärke: " + e); }
  }

  @JavascriptInterface public void wach(boolean an) { a.wach(an); }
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
      if ("start".equals(was)) i = new Intent(Settings.ACTION_HOME_SETTINGS);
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
    try { if (stimme != null && !stimme.isEmpty() && t.getVoices() != null) for (Voice v : t.getVoices()) if (stimme.equals(v.getName())) { t.setVoice(v); break; } } catch (Exception e) { /* dann die übliche */ }
    t.setSpeechRate(Math.max(.2f, Math.min(3f, tempo))); t.setPitch(Math.max(.3f, Math.min(2f, hoehe))); Bundle b = new Bundle(); b.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, Math.max(0f, Math.min(1f, laut)));
    if (t.speak(text, TextToSpeech.QUEUE_ADD, b, id) != TextToSpeech.SUCCESS) js("window.PlanerApp&&PlanerApp('error','" + id.replaceAll("[^\\w-]", "") + "')");
  }
  @JavascriptInterface public void still() { TextToSpeech t = tts; if (t != null) t.stop(); }
}
