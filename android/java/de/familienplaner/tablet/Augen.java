package de.familienplaner.tablet;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputFilter;
import android.text.InputType;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * „Kameras im WLAN testen“: sucht die Kameras im eigenen Netz, zeigt ihr Bild ohne Umweg über das Internet und misst, wie schnell es kommt.
 * Den Code jeder Kamera tippt man hier ein, in einem Fenster der App. Er bleibt verschlossen auf diesem Tablet und geht nur an diese eine Kamera – die Webseite, die Familiendaten und das Internet sehen ihn nie.
 */
final class Augen {
  private static final String AL = "planer-augen"; private static final int PORT = BuildInfo.PROBE ? 8654 : 554; private static Augen offen;
  private final Haupt h; private final SharedPreferences sp; private final Handler ui = new Handler(Looper.getMainLooper()); private final float d; private Dialog x; private LinearLayout liste; private TextView oben; private Button suchen, guete; private boolean genau, sucht, weg; private final Map<String, Kachel> da = new LinkedHashMap<>();

  /** Auftrag der Seite: { k: Losungswort (siehe Lampen.java), a: "test" mit cams: [{ i Kennung, n Name }] – Fenster öffnen · "stand" – für welche Kameras ist ein Code da? } */
  static void auftrag(final Haupt h, String j) { try { JSONObject o = new JSONObject(j); if (!Lampen.echt(o.optString("k"))) return; if ("stand".equals(o.optString("a"))) { stand(h); return; } if (!"test".equals(o.optString("a"))) return; JSONArray l = o.optJSONArray("cams"); List<String[]> n = new ArrayList<>(); for (int i = 0; l != null && i < l.length(); i++) n.add(new String[]{l.getJSONObject(i).getString("i"), l.getJSONObject(i).getString("n")}); kameras = n; } catch (Exception e) { return; } h.runOnUiThread(() -> { try { if (offen != null) offen.x.dismiss(); offen = new Augen(h); offen.auf(); } catch (Exception e) { Log.w(Ein.TAG, "Augen: " + e); offen = null; } }); }
  private static volatile List<String[]> kameras = new ArrayList<>();
  /** sagt der Seite, was eingerichtet ist – nie den Code */
  private static void stand(Haupt h) { JSONArray l = new JSONArray(); SharedPreferences p = h.getSharedPreferences("augen", Context.MODE_PRIVATE); for (String id : p.getAll().keySet()) try { JSONObject e = new JSONObject(Tresor.auf(AL, p.getString(id, ""))); l.put(new JSONObject().put("i", e.optString("i")).put("n", e.optString("n")).put("ip", id.replaceAll(":\\d+$", "")).put("f", e.optBoolean("f"))); } catch (Exception e) { /* nicht lesbar: zählt nicht */ } if (h.br != null) h.br.js("window.PlanerApp&&PlanerApp('augen'," + JSONObject.quote(l.toString()) + ")"); }
  /** Kennung im Planer: Gerät_Linse. Kameras mit zwei Linsen haben einen Code für beide */
  private static String geraet(String cam) { return cam.replaceAll("_\\d+$", ""); }
  static int linse(String cam) { return cam.matches(".*_[2-9]$") ? cam.charAt(cam.length() - 1) - '0' : 1; }
  /** Adresse und Code zu einer Kamera des Planers – nur für Strom.java */
  static JSONObject eintrag(Context x, String cam) { SharedPreferences p = x.getSharedPreferences("augen", Context.MODE_PRIVATE); for (String id : p.getAll().keySet()) try { JSONObject e = new JSONObject(Tresor.auf(AL, p.getString(id, ""))); if (!cam.isEmpty() && geraet(cam).equals(geraet(e.optString("i")))) { String[] t = id.split(":"); return e.put("ip", t[0]).put("port", Integer.parseInt(t[1])); } } catch (Exception e) { Log.w(Ein.TAG, "Augen: " + e); } return null; }
  /** Der Code stimmt nicht (mehr): merken, damit ihn niemand ständig weiter probiert */
  static void falsch(Haupt h, String cam) { JSONObject e = eintrag(h, cam); if (e == null) return; try { String id = e.optString("ip") + ":" + e.optInt("port"); e.remove("ip"); e.remove("port"); h.getSharedPreferences("augen", Context.MODE_PRIVATE).edit().putString(id, Tresor.zu(AL, e.put("f", true).toString())).apply(); stand(h); } catch (Exception x) { Log.w(Ein.TAG, "Augen: " + x); } }
  static void weg() { Augen a = offen; if (a != null) a.x.dismiss(); }

  private Augen(Haupt h) { this.h = h; sp = h.getSharedPreferences("augen", Context.MODE_PRIVATE); d = h.getResources().getDisplayMetrics().density; }
  private int dp(float v) { return Math.round(v * d); }
  private TextView text(String s, float sp, int farbe) { TextView t = new TextView(h); t.setText(s); t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp); t.setTextColor(farbe); return t; }
  private Button knopf(String s, Runnable r) { Button b = new Button(h); b.setText(s); b.setAllCaps(false); b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16); b.setMinHeight(dp(52)); b.setPadding(dp(16), 0, dp(16), 0); b.setOnClickListener(v -> r.run()); return b; }

  private void auf() {
    x = new Dialog(h, android.R.style.Theme_Material_Light_NoActionBar); LinearLayout l = new LinearLayout(h); l.setOrientation(LinearLayout.VERTICAL); l.setBackgroundColor(0xFFF6F2EC); l.setPadding(dp(18), dp(12), dp(18), dp(8));
    LinearLayout k = new LinearLayout(h); k.setGravity(Gravity.CENTER_VERTICAL); TextView t = text("📷 Kameras im WLAN", 22, 0xFF1D1F24); t.setTypeface(Typeface.DEFAULT_BOLD); k.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1)); k.addView(knopf("Schließen", () -> x.dismiss())); l.addView(k);
    oben = text("", 16, 0xFF5B5F68); oben.setPadding(0, dp(2), 0, dp(6)); l.addView(oben); ScrollView s = new ScrollView(h); liste = new LinearLayout(h); liste.setOrientation(LinearLayout.VERTICAL); s.addView(liste); l.addView(s, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
    LinearLayout u = new LinearLayout(h); suchen = knopf("🔎 Noch einmal suchen", this::suche); u.addView(suchen); u.addView(knopf("Adresse eintippen", this::adresse)); guete = knopf("", () -> { genau = !genau; gueteText(); for (Kachel q : da.values()) q.neuStart(); }); u.addView(guete); gueteText(); l.addView(u);
    FrameLayout aussen = new FrameLayout(h); aussen.setBackgroundColor(0xFFF6F2EC); aussen.setFitsSystemWindows(true); aussen.addView(l); x.setContentView(aussen); Window w = x.getWindow(); if (w != null) { w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT); w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); }
    x.setOnDismissListener(q -> { weg = true; ui.removeCallbacksAndMessages(null); for (Kachel c : da.values()) c.stopp(); if (offen == this) offen = null; if (h.web != null) h.web.requestFocus(); h.voll(); stand(h); }); x.show(); suche(); ui.postDelayed(takt, 500);
  }
  private void gueteText() { guete.setText(genau ? "Bild: scharf" : "Bild: flüssig"); }
  private final Runnable takt = new Runnable() { @Override public void run() { if (weg) return; for (Kachel c : da.values()) c.zeig(); ui.postDelayed(this, 500); } };

  // ---------- Suche: Wer hat im eigenen WLAN die Tür für das Bild offen? ----------
  private static List<InterfaceAddress> netze() { List<InterfaceAddress> l = new ArrayList<>(); try { for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) if (n.isUp() && !n.isLoopback() && !n.isPointToPoint() && !n.getName().startsWith("rmnet")) for (InterfaceAddress a : n.getInterfaceAddresses()) if (a.getAddress() instanceof Inet4Address && a.getAddress().isSiteLocalAddress()) l.add(a); } catch (Exception e) { Log.w(Ein.TAG, "Netze: " + e); } return l; }
  private void suche() {
    if (sucht) return; sucht = true; suchen.setEnabled(false); oben.setText("Ich suche im WLAN …");
    new Thread(() -> {
      final List<String> l = Collections.synchronizedList(new ArrayList<>()); List<InterfaceAddress> n = netze(); final boolean[] gesperrt = {false}; ExecutorService p = Executors.newFixedThreadPool(48);
      for (InterfaceAddress a : n) { int w = Math.max(23, a.getNetworkPrefixLength()), ich = java.nio.ByteBuffer.wrap(a.getAddress().getAddress()).getInt(), anfang = ich & -1 << 32 - w; if (w < 31) for (int i = 1; i < (1 << 32 - w) - 1; i++) { final int z = anfang + i; if (z != ich) p.execute(() -> { for (int ms : new int[]{500, 1200}) try (Socket s = new Socket()) { InetAddress q = InetAddress.getByAddress(Krypto.zahl(z)); s.connect(new InetSocketAddress(q, PORT), ms); l.add(q.getHostAddress()); return; } catch (java.net.SocketTimeoutException e) { /* niemand da oder langsam: noch einmal */ } catch (Exception e) { if (String.valueOf(e).contains("EPERM")) gesperrt[0] = true; return; } }); } }
      p.shutdown(); try { p.awaitTermination(40, TimeUnit.SECONDS); } catch (InterruptedException e) { /* dann eben die bisherigen */ }
      List<String> r = new ArrayList<>(l); Collections.sort(r, (a, b) -> Integer.compare(ende(a), ende(b))); ui.post(() -> { if (weg) return; sucht = false; suchen.setEnabled(true); neu(r, PORT); hinweis(gesperrt[0] ? "Android lässt die App nicht ins WLAN. Bitte in den Einstellungen der App „Geräte in der Nähe“ erlauben." : n.isEmpty() ? "Das Tablet ist gerade nicht im WLAN." : ""); });
    }, "planer-augen-suche").start();
  }
  private static int ende(String ip) { try { String[] t = ip.split("\\."); return Integer.parseInt(t[2]) * 256 + Integer.parseInt(t[3]); } catch (Exception e) { return 0; } }
  private void hinweis(String s) { int n = da.size(); oben.setText(!s.isEmpty() ? s : n == 0 ? "Keine Kamera gefunden. In der EZVIZ-App muss RTSP an sein: LAN-Live-Ansicht → Kamera → Zahnrad → Lokale Dienst-Einstellungen → RTSP → Speichern." : (n == 1 ? "1 Gerät" : n + " Geräte") + " gefunden. Tipp auf ein Feld und gib den Code dieser Kamera ein. Läuft das Bild, geh oder wink davor: Der Rahmen wird grün, sobald das Tablet die Bewegung sieht."); }

  /** der Anfang, den alle Geräte zu Hause gemeinsam haben, steht schon da */
  private static String anfang() { for (InterfaceAddress a : netze()) return a.getAddress().getHostAddress().replaceAll("\\d+$", ""); return ""; }
  private void adresse() {
    final EditText e = new EditText(h); e.setHint("192.168.178.…"); e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI); e.setSingleLine(true); e.setText(anfang()); FrameLayout f = new FrameLayout(h); f.setPadding(dp(22), dp(8), dp(22), 0); f.addView(e);
    e.setSelection(e.length()); AlertDialog z = new AlertDialog.Builder(h, android.R.style.Theme_DeviceDefault_Light_Dialog_Alert).setTitle("Adresse der Kamera").setMessage("Steht in der FRITZ!Box unter Heimnetz → Netzwerk.").setView(f).setNegativeButton("Abbrechen", null).setPositiveButton("Weiter", (q, w) -> { String[] t = e.getText().toString().trim().split(":"); if (!Lampe.daheim(t[0])) { hinweis("Das ist keine Adresse aus eurem WLAN."); return; } neu(Collections.singletonList(t[0]), t.length > 1 && t[1].matches("\\d{2,5}") ? Integer.parseInt(t[1]) : PORT); hinweis(""); }).create(); if (z.getWindow() != null) z.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE | WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE); z.show(); e.requestFocus();
  }
  private void neu(List<String> l, int port) { List<Kachel> n = new ArrayList<>(); for (String ip : l) { String id = ip + ":" + port; if (da.containsKey(id)) continue; Kachel k = new Kachel(id, ip, port); da.put(id, k); n.add(k); } if (n.isEmpty()) return; ordne(); for (Kachel k : n) k.neuStart(); }
  /** zwei nebeneinander, auf schmalen Geräten eine */
  private void ordne() {
    int w = h.getResources().getDisplayMetrics().widthPixels - dp(36), sp = w > dp(620) ? 2 : 1, b = w / sp - dp(8); for (int i = 0; i < liste.getChildCount(); i++) ((ViewGroup) liste.getChildAt(i)).removeAllViews(); liste.removeAllViews(); LinearLayout z = null; int i = 0;
    for (Kachel k : da.values()) { if (i++ % sp == 0) { z = new LinearLayout(h); liste.addView(z); } k.bild.getLayoutParams().height = b * 9 / 16; LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(b, ViewGroup.LayoutParams.WRAP_CONTENT); p.setMargins(dp(4), dp(4), dp(4), dp(4)); z.addView(k.rand, p); k.haenge(); }
  }

  private static String wort(String k) {
    switch (k) { case "pw": return "Der Code passt nicht. Antippen und neu eingeben. Nicht zu oft probieren, sonst sperrt sich die Kamera eine Weile."; case "rtsp": return "RTSP ist an dieser Kamera aus."; case "weg": return "Die Kamera antwortet nicht."; case "legtauf": return "Die Kamera legt gleich wieder auf. Nimm sie 10 Sekunden vom Strom und versuch es nach 2 Minuten noch einmal."; case "pfad": return "Das Gerät sendet kein Bild, das ich kenne. Vielleicht ist es keine Kamera."; case "voll": return "Die Kamera zeigt ihr Bild schon zu vielen Geräten."; case "nichtspielen": return "Dieses Tablet kann das Bild nicht abspielen. Versuch es unten mit „Bild: flüssig“."; case "ende": return "Verbindung weg, ich versuche es noch einmal …"; default: return "Das Bild hat ein Format, das ich nicht kenne."; }
  }

  private final class Kachel {
    final String id, ip; final int port; final LinearLayout rand; final FrameLayout bild; final TextView kopf, unten, mitte; private final GradientDrawable g = new GradientDrawable(); private Auge a;
    Kachel(String id, String ip, int port) {
      this.id = id; this.ip = ip; this.port = port; rand = new LinearLayout(h); rand.setOrientation(LinearLayout.VERTICAL); rand.setPadding(dp(6), dp(6), dp(6), dp(6)); g.setColor(0xFFFFFFFF); g.setCornerRadius(dp(12)); rand.setBackground(g); bild = new FrameLayout(h); bild.setBackgroundColor(0xFF22252B);
      mitte = text("", 17, 0xFFFFFFFF); mitte.setGravity(Gravity.CENTER); mitte.setPadding(dp(14), 0, dp(14), 0); bild.addView(mitte, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)); kopf = text("", 17, 0xFF1D1F24); kopf.setTypeface(Typeface.DEFAULT_BOLD); unten = text("", 15, 0xFF3C4048); unten.setMinLines(3);
      rand.addView(kopf); rand.addView(bild, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(200))); rand.addView(unten); rand.setOnClickListener(v -> code());
    }
    private JSONObject gemerkt() { String s = sp.getString(id, ""); if (s.isEmpty()) return null; try { return new JSONObject(Tresor.auf(AL, s)); } catch (Exception e) { sp.edit().remove(id).apply(); return null; } }
    private TextureView flaeche;
    void haenge() { /* beim Umordnen verliert das Bild seine Fläche: dann neu anfangen */ if (a != null) neuStart(); }
    void stopp() { if (a != null) a.aus(); a = null; if (flaeche != null) { bild.removeView(flaeche); flaeche = null; } }
    void neuStart() { stopp(); JSONObject o = gemerkt(); if (o == null) { zeig(); return; } flaeche = new TextureView(h); bild.addView(flaeche, 0, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)); a = new Auge(ip, port, o.optString("n"), o.optString("c"), genau, flaeche, q -> { if (q == a && "pw".equals(q.fehler)) sp.edit().remove(id).apply(); zeig(); }); a.an(); zeig(); }

    private void setz(TextView t, String s) { if (!s.contentEquals(t.getText())) t.setText(s); }      // nur, wenn sich etwas geändert hat
    void zeig() {
      boolean gruen = a != null && a.bewegt > 0 && SystemClock.elapsedRealtime() - a.bewegt < 2500; g.setStroke(dp(gruen ? 5 : 1), gruen ? 0xFF2E9E5B : 0xFFD8D2C8); setz(kopf, (a != null && !a.name.isEmpty() ? a.name : "Gerät") + "  ·  " + ip + (gruen ? "   ⚡ Bewegung" : ""));
      if (a == null) { setz(mitte, "🔑 Antippen und Code eingeben"); setz(unten, ""); return; } if (!a.fehler.isEmpty()) { setz(mitte, wort(a.fehler)); mitte.setBackgroundColor(0xCC22252B); setz(unten, ""); return; } mitte.setBackground(null);
      if (a.erstes < 0) { setz(mitte, "Verbinde …"); return; } setz(mitte, "");
      setz(unten, String.format(Locale.GERMANY, "✅ Erstes Bild nach %.1f Sekunden\n%d × %d · %s · %.0f Bilder je Sekunde%s\n%s", a.erstes / 1000f, a.breite, a.hoehe, a.art, a.proSek, a.verloren > 0 ? " · " + a.verloren + " ausgelassen" : "", !a.geprueft ? "Ich frage nach, was sie noch kann …" : "Meldet Bewegung selbst im WLAN: " + (a.direkt ? "ja" : "nein") + " · zweite Linse einzeln: " + (a.linse2 ? "ja" : "nein")) + (ohneName() ? "\n👉 Antippen und auswählen, welche Kamera das ist. Sonst kann der Planer sie nicht benutzen." : ""));
    }

    private boolean ohneName() { if (kameras.isEmpty()) return false; if (zuletzt != a) { zuletzt = a; JSONObject o = gemerkt(); ohne = o != null && o.optString("i").isEmpty(); } return ohne; }
    private Auge zuletzt; private boolean ohne;
    private void code() {
      final JSONObject o = gemerkt(); LinearLayout l = new LinearLayout(h); l.setOrientation(LinearLayout.VERTICAL); l.setPadding(dp(24), dp(8), dp(24), 0); l.addView(text("Der Code sind die 6 Großbuchstaben, die zu genau dieser Kamera gehören. Er bleibt auf diesem Tablet.", 16, 0xFF3C4048));
      final EditText n = new EditText(h); n.setHint("Name, zum Beispiel Garten"); n.setSingleLine(true); n.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES); n.setFilters(new InputFilter[]{new InputFilter.LengthFilter(24)}); if (o != null) n.setText(o.optString("n")); if (kameras.isEmpty()) l.addView(n); final Spinner w0 = new Spinner(h); if (!kameras.isEmpty()) { List<String> m = new ArrayList<>(); m.add("Welche Kamera ist das?"); int da = 0; for (String[] k : kameras) { if (o != null && k[0].equals(o.optString("i"))) da = m.size(); m.add(k[1]); } ArrayAdapter<String> ad = new ArrayAdapter<>(h, android.R.layout.simple_spinner_item, m); ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item); w0.setAdapter(ad); w0.setSelection(da); w0.setMinimumHeight(dp(52)); l.addView(w0); }
      final EditText c = new EditText(h); c.setHint("Code"); c.setSingleLine(true); c.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS); c.setFilters(new InputFilter[]{new InputFilter.LengthFilter(40)}); l.addView(c); ScrollView s = new ScrollView(h); s.addView(l);
      AlertDialog.Builder b = new AlertDialog.Builder(h, android.R.style.Theme_DeviceDefault_Light_Dialog_Alert).setTitle("Kamera " + ip).setView(s).setNegativeButton("Abbrechen", null).setPositiveButton("Verbinden", (q, w) -> { String k = c.getText().toString().trim(); if (k.matches("[A-Za-z]{6}")) k = k.toUpperCase(Locale.ROOT); if (k.isEmpty() && o != null) k = o.optString("c"); if (k.isEmpty()) return; try { int w1 = w0.getSelectedItemPosition(); String cam = w1 > 0 ? kameras.get(w1 - 1)[0] : "", name = w1 > 0 ? kameras.get(w1 - 1)[1] : n.getText().toString().trim(); SharedPreferences.Editor ed = sp.edit(); if (!cam.isEmpty()) for (String alt : sp.getAll().keySet()) if (!alt.equals(id)) { JSONObject e1 = new JSONObject(Tresor.auf(AL, sp.getString(alt, ""))); if (cam.equals(e1.optString("i"))) ed.putString(alt, Tresor.zu(AL, e1.put("i", "").toString())); } ed.putString(id, Tresor.zu(AL, new JSONObject().put("i", cam).put("n", name).put("c", k).toString())).apply(); neuStart(); } catch (Exception e) { Log.w(Ein.TAG, "Augen merken: " + e); } });
      if (o != null) b.setNeutralButton("Code vergessen", (q, w) -> { sp.edit().remove(id).apply(); neuStart(); }); AlertDialog z = b.create(); if (z.getWindow() != null) z.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE | WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE); z.show(); c.requestFocus();
    }
  }
}
