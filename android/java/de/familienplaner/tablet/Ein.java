package de.familienplaner.tablet;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.util.Log;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Was die Webseite eingerichtet hat: wohin horchen, für wen klingeln. Bleibt auf dem Gerät. */
final class Ein {
  static final String TAG = "Familienplaner";
  String db = "", fk = "", id = "", m = "";
  boolean wand, an;
  /* das Handy von jemandem, der nur anrufen kann (Oma): klingelt wie ein Telefon – in der Lautstärke für Anrufe, mit den Leisten des Handys, und meldet verpasste Anrufe */
  boolean gast;
  /* nur an der Wand: nach wie vielen Minuten der Planer von selbst zurückkommt (0 = nie), Bildschirm anlassen, Bildschirm nachts aus und von wann bis wann */
  int zur = 5;
  boolean hell = true, aus;
  String von = "22:00", bis = "06:00";

  static SharedPreferences p(Context c) { return c.getSharedPreferences("planer", Context.MODE_PRIVATE); }

  static Ein lies(Context c) {
    SharedPreferences p = p(c);
    Ein e = new Ein();
    e.db = p.getString("db", ""); e.fk = p.getString("fk", ""); e.id = p.getString("id", ""); e.m = p.getString("m", "");
    e.wand = p.getBoolean("w", false); e.an = p.getBoolean("an", false); e.gast = p.getBoolean("g", false) && !e.wand;
    e.zur = p.getInt("zur", 5); e.hell = p.getBoolean("hell", true); e.aus = p.getBoolean("aus", false); e.von = p.getString("von", "22:00"); e.bis = p.getString("bis", "06:00");
    return e;
  }

  boolean bereit() { return an && db.startsWith("http") && fk.matches("[A-Za-z0-9_-]{20,80}") && id.length() > 0 && (wand || m.length() > 0); }

  /** gerade Nachtruhe mit dunklem Bildschirm? */
  boolean nachts() {
    if (!wand || !aus) return false; String t = new SimpleDateFormat("HH:mm", Locale.ROOT).format(new Date());
    return von.compareTo(bis) < 0 ? t.compareTo(von) >= 0 && t.compareTo(bis) < 0 : t.compareTo(von) >= 0 || t.compareTo(bis) < 0;
  }

  /** gilt dieser Anruf uns? */
  boolean fuerUns(JSONObject o) {
    if (o == null || !"r".equals(o.optString("st")) || o.optJSONObject("o") == null) return false;
    JSONObject f = o.optJSONObject("f"), no = o.optJSONObject("no");
    if (f == null || id.equals(f.optString("d")) || (no != null && no.has(id)) || o.has("win")) return false;
    String t = o.optString("t");
    return wand ? "wall".equals(t) : m.equals(t);
  }

  static void setz(Context c, JSONObject j) {
    p(c).edit().putString("db", j.optString("db")).putString("fk", j.optString("fk")).putString("id", j.optString("id")).putString("m", j.optString("m"))
      .putBoolean("w", j.optInt("w") == 1).putBoolean("an", j.optInt("an") == 1).putBoolean("g", j.optInt("g") == 1)
      .putInt("zur", Math.max(0, Math.min(240, j.optInt("zur", 5)))).putBoolean("hell", j.optInt("hell", 1) == 1).putBoolean("aus", j.optInt("aus") == 1)
      .putString("von", uhr(j.optString("von"), "22:00")).putString("bis", uhr(j.optString("bis"), "06:00")).commit();
    Haupt a = Haupt.offen; if (a != null) a.wand(lies(c)); wache(c, true);
  }

  private static String uhr(String t, String sonst) { return t.matches("([01]\\d|2[0-3]):[0-5]\\d") ? t : sonst; }

  static void wache(Context c, boolean neu) { wache(c, neu, false); }
  /** den Dienst starten, neu verbinden oder beenden; start = das Tablet ist eben angegangen oder die App wurde erneuert */
  static void wache(Context c, boolean neu, boolean start) {
    Intent i = new Intent(c, Wache.class).putExtra("neu", neu).putExtra("start", start);
    try {
      if (!lies(c).bereit()) { c.stopService(i); return; }
      /* Solange die App offen ist, reicht der einfache Start – ohne Frist: Ist die Seite beim ersten Öffnen lange beschäftigt, würde Android die App sonst beenden. Aus dem Hintergrund geht nur der andere Weg */
      try { c.startService(i); } catch (IllegalStateException e) { if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); }
    } catch (Exception e) { Log.w(TAG, "Dienst: " + e); }
  }
}
