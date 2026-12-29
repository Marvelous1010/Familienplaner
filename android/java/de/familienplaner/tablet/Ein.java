package de.familienplaner.tablet;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.util.Log;

import org.json.JSONObject;

/** Was die Webseite eingerichtet hat: wohin horchen, für wen klingeln. Bleibt auf dem Gerät. */
final class Ein {
  static final String TAG = "Familienplaner";
  String db = "", fk = "", id = "", m = "";
  boolean wand, an;

  static SharedPreferences p(Context c) { return c.getSharedPreferences("planer", Context.MODE_PRIVATE); }

  static Ein lies(Context c) {
    SharedPreferences p = p(c);
    Ein e = new Ein();
    e.db = p.getString("db", ""); e.fk = p.getString("fk", ""); e.id = p.getString("id", ""); e.m = p.getString("m", "");
    e.wand = p.getBoolean("w", false); e.an = p.getBoolean("an", false);
    return e;
  }

  boolean bereit() { return an && db.startsWith("http") && fk.matches("[A-Za-z0-9_-]{20,80}") && id.length() > 0 && (wand || m.length() > 0); }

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
      .putBoolean("w", j.optInt("w") == 1).putBoolean("an", j.optInt("an") == 1).commit();
    wache(c, true);
  }

  /** den Dienst starten, neu verbinden oder beenden */
  static void wache(Context c, boolean neu) {
    Intent i = new Intent(c, Wache.class).putExtra("neu", neu);
    try {
      if (!lies(c).bereit()) { c.stopService(i); return; }
      /* Solange die App offen ist, reicht der einfache Start – ohne Frist: Ist die Seite beim ersten Öffnen lange beschäftigt, würde Android die App sonst beenden. Aus dem Hintergrund geht nur der andere Weg */
      try { c.startService(i); } catch (IllegalStateException e) { if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); }
    } catch (Exception e) { Log.w(TAG, "Dienst: " + e); }
  }
}
