package de.familienplaner.tablet;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.text.InputType;
import android.util.Base64;
import android.util.Log;
import android.util.TypedValue;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketTimeoutException;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.zip.CRC32;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Die Tapo-Lampen der Familie: das Konto (nur Prüfwerte, verschlüsselt, bleibt auf diesem Tablet), die Suche im eigenen WLAN und die Aufträge der Seite.
 * Die Seite sieht weder Passwort noch Prüfwerte noch Adressen, und sie kann nur, was hier erlaubt ist: den Zustand lesen und schalten.
 * Eingebettete fremde Seiten (zum Beispiel ein Prospekt) sehen die Brücke ebenfalls. Darum braucht jeder Auftrag das Losungswort K: Es geht auf Anfrage nur an die oberste Seite, also an den Planer selbst.
 */
final class Lampen {
  private static final Set<String> LESEN = new HashSet<>(Arrays.asList("get_device_info", "get_lighting_effect", "get_dynamic_light_effect_rules", "get_child_device_list")), WERTE = new HashSet<>(Arrays.asList("device_on", "brightness", "hue", "saturation", "color_temp"));
  private static final List<String> PRIVAT = Arrays.asList("ssid", "latitude", "longitude", "mac", "ip", "hw_id", "fw_id", "oem_id", "region", "lang", "specs", "time_diff", "has_set_location_info", "default_states");
  private static final String AL = "planer-lampen", K = Krypto.hex(Lampe.zufall(16));
  static boolean echt(String k) { return K.equals(k); }
  private static Lampen eine;
  static synchronized Lampen von(Context c) { if (eine == null) eine = new Lampen(c.getApplicationContext()); return eine; }

  private final Context c;
  private final SharedPreferences sp;
  private final Map<String, Lampe> da = new ConcurrentHashMap<>();
  private final Map<String, String> besitzer = new ConcurrentHashMap<>();
  private final Map<String, Long> gerufen = new ConcurrentHashMap<>();
  private final ThreadPoolExecutor pool = new ThreadPoolExecutor(6, 6, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), r -> { Thread t = new Thread(r, "planer-lampe"); t.setDaemon(true); return t; });
  private Lampe.Konto konto;
  private byte[] ruf;
  private static volatile boolean gesperrt;                    // Android lässt die App nicht ins Heimnetz

  private Lampen(Context c) {
    this.c = c; sp = c.getSharedPreferences("lampen", Context.MODE_PRIVATE); pool.allowCoreThreadTimeOut(true);
    try { JSONObject l = new JSONObject(sp.getString("l", "{}")); for (Iterator<String> k = l.keys(); k.hasNext(); ) { String id = k.next(); JSONObject x = l.optJSONObject(id); if (x != null) { da.put(id, new Lampe(id, x.optString("ip"), x.optInt("p"))); besitzer.put(id, x.optString("o")); } } } catch (Exception e) { Log.w(Ein.TAG, "Lampen: " + e); }
  }
  boolean hatKonto() { return sp.contains("k"); }

  // ---------- Konto ----------
  private static SecretKey schluessel() throws Exception {
    KeyStore s = KeyStore.getInstance("AndroidKeyStore"); s.load(null);
    if (!s.containsAlias(AL)) { KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore"); g.init(new KeyGenParameterSpec.Builder(AL, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build()); g.generateKey(); }
    return (SecretKey) s.getKey(AL, null);
  }
  private synchronized void merk(JSONObject o) throws Exception { Cipher x = Cipher.getInstance("AES/GCM/NoPadding"); x.init(Cipher.ENCRYPT_MODE, schluessel()); byte[] b = x.doFinal(Krypto.utf(o.toString())), iv = x.getIV(); sp.edit().putString("k", Base64.encodeToString(Krypto.zu(new byte[]{(byte) iv.length}, iv, b), Base64.NO_WRAP)).apply(); konto = null; }
  private synchronized JSONObject gemerkt() {
    String s = sp.getString("k", ""); if (s.isEmpty()) return null;
    try { byte[] b = Base64.decode(s, Base64.DEFAULT); Cipher x = Cipher.getInstance("AES/GCM/NoPadding"); x.init(Cipher.DECRYPT_MODE, schluessel(), new GCMParameterSpec(128, b, 1, b[0])); return new JSONObject(new String(x.doFinal(b, 1 + b[0], b.length - 1 - b[0]), "UTF-8")); }
    catch (Exception e) { Log.w(Ein.TAG, "Lampen-Konto unlesbar: " + e); sp.edit().remove("k").apply(); return null; }      // hat das Tablet seinen Schlüssel verloren (Zurücksetzen, Reparatur), hilft nur neu eintragen
  }
  private synchronized Lampe.Konto konto() { if (konto == null) { JSONObject o = gemerkt(); if (o != null) konto = new Lampe.Konto(o.optString("a"), o.optString("p"), o.optString("o")); } return konto; }
  private static JSONObject werte(String mail, String pass) throws Exception { String[] h = Lampe.Konto.aus(mail, pass); return new JSONObject().put("m", mail).put("a", h[0]).put("p", h[1]).put("o", h[2]); }

  /** Das Passwort wird hier eingetippt, in einem Fenster der App – die Seite bekommt es nie zu sehen. Gespeichert werden nur Prüfwerte */
  private void fenster(final Haupt h, final String i) {
    final float d = h.getResources().getDisplayMetrics().density; final JSONObject alt = gemerkt(); final LinearLayout l = new LinearLayout(h); l.setOrientation(LinearLayout.VERTICAL); int r = Math.round(24 * d); l.setPadding(r, Math.round(12 * d), r, 0);
    TextView t = new TextView(h); t.setText("Trag die E-Mail und das Passwort ein, mit denen du dich in der Tapo-App anmeldest. Groß- und Kleinschreibung zählt.\n\nBeides bleibt auf diesem Tablet. Es geht nicht ins Internet und steht nicht in euren Familiendaten."); t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16); l.addView(t);
    final EditText m = feld(h, "E-Mail", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, "emailAddress"), p = feld(h, "Passwort", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, "password"); m.setImeOptions(EditorInfo.IME_ACTION_NEXT | EditorInfo.IME_FLAG_NO_EXTRACT_UI); p.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
    if (alt != null) m.setText(alt.optString("m")); l.addView(m); l.addView(p); CheckBox z = new CheckBox(h); z.setText("Passwort zeigen"); z.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
    z.setOnCheckedChangeListener((b, an) -> { p.setInputType(InputType.TYPE_CLASS_TEXT | (an ? InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD : InputType.TYPE_TEXT_VARIATION_PASSWORD)); p.setSelection(p.length()); }); l.addView(z);
    final TextView f = new TextView(h); f.setTextColor(0xFFB3261E); f.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15); f.setVisibility(View.GONE); l.addView(f); ScrollView s = new ScrollView(h); s.addView(l);
    final AlertDialog x = new AlertDialog.Builder(h, android.R.style.Theme_DeviceDefault_Light_Dialog_Alert).setTitle("Tapo-Konto").setView(s).setNegativeButton("Abbrechen", null).setPositiveButton("Verbinden", null).create(); final boolean[] fertig = {false};
    x.setOnDismissListener(q -> { if (!fertig[0]) sag(i, antwort("e", "ab")); if (h.web != null) h.web.requestFocus(); });
    x.setOnShowListener(q -> x.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(b -> {
      final String mail = m.getText().toString().trim(), pass = p.getText().toString(); String fehlt = !mail.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+") ? "Bitte die ganze E-Mail-Adresse eintragen." : pass.isEmpty() ? "Bitte das Passwort eintragen." : ""; if (!fehlt.isEmpty()) { f.setText(fehlt); f.setVisibility(View.VISIBLE); return; }
      fertig[0] = true; x.dismiss(); pool.execute(() -> { try { merk(werte(mail, pass)); for (Lampe y : da.values()) y.vergiss(); sag(i, antwort("ok", 1)); } catch (Exception e) { Log.w(Ein.TAG, "Lampen-Konto: " + e); sag(i, antwort("e", "speicher")); } });
    }));
    if (x.getWindow() != null) x.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE | WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE); x.show(); (alt == null ? m : p).requestFocus();
  }
  private static EditText feld(Context h, String name, int art, String wofuer) { EditText e = new EditText(h); e.setHint(name); e.setInputType(art); e.setSingleLine(true); e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18); if (Build.VERSION.SDK_INT >= 26) e.setAutofillHints(wofuer); return e; }

  // ---------- Suche im eigenen WLAN ----------
  /** die Frage „Wer ist da?“, wie sie auch die Tapo-App stellt */
  private synchronized byte[] ruf() throws Exception {
    if (ruf != null) return ruf; KeyPairGenerator g = KeyPairGenerator.getInstance("RSA"); g.initialize(1024); String s = Base64.encodeToString(g.generateKeyPair().getPublic().getEncoded(), Base64.NO_WRAP).replaceAll("(.{64})", "$1\n");
    byte[] j = Krypto.utf(new JSONObject().put("params", new JSONObject().put("rsa_key", "-----BEGIN PUBLIC KEY-----\n" + s.trim() + "\n-----END PUBLIC KEY-----\n")).toString()), k = Krypto.zu(new byte[]{2, 0, 0, 1, (byte) (j.length >> 8), (byte) j.length, 17, 0}, Lampe.zufall(4), Krypto.zahl(0x5A6B7C8D), j);
    CRC32 p = new CRC32(); p.update(k); System.arraycopy(Krypto.zahl((int) p.getValue()), 0, k, 12, 4); return ruf = k;
  }

  private static List<InterfaceAddress> netze() {
    List<InterfaceAddress> l = new ArrayList<>(); try { for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) if (n.isUp() && !n.isLoopback() && !n.isPointToPoint()) for (InterfaceAddress a : n.getInterfaceAddresses()) if (a.getAddress() instanceof Inet4Address && a.getAddress().isSiteLocalAddress()) l.add(a); } catch (Exception e) { Log.w(Ein.TAG, "Netze: " + e); } return l;
  }
  private static void schick(DatagramSocket s, byte[] f, InetAddress an) { try { if (an != null) s.send(new DatagramPacket(f, f.length, an, 20002)); } catch (Exception e) { if (String.valueOf(e).contains("EPERM")) gesperrt = true; } }

  /** Ruft ins WLAN und sammelt, wer antwortet: erst an alle zugleich, dann jede Adresse einzeln (manche Router lassen den Ruf an alle nicht durch). nur: aufhören, sobald diese Lampe da ist */
  private Map<String, JSONObject> rufe(String nur, String dort, int ms) {
    Map<String, JSONObject> r = new LinkedHashMap<>(); long t0 = System.nanoTime(); int runde = 0; gesperrt = false;
    try (DatagramSocket s = new DatagramSocket()) {
      s.setBroadcast(true); s.setSoTimeout(150); byte[] f = ruf(), b = new byte[8192]; List<InterfaceAddress> netze = netze(); long t; if (netze.isEmpty()) Log.i(Ein.TAG, "Lampen: kein WLAN");
      while ((t = (System.nanoTime() - t0) / 1000000) < ms && !(nur != null && r.containsKey(nur))) {
        if (t >= runde * 1300) {
          runde++; schick(s, f, InetAddress.getByName("255.255.255.255")); for (InterfaceAddress a : netze) schick(s, f, a.getBroadcast()); if (Lampe.daheim(dort)) schick(s, f, InetAddress.getByName(dort));
          if (runde == 2 || runde == 4) for (InterfaceAddress a : netze) { int w = Math.max(22, a.getNetworkPrefixLength()), ich = zahl(a.getAddress()), anfang = ich & -1 << 32 - w; if (w < 31) for (int i = 1; i < (1 << 32 - w) - 1; i++) { if (anfang + i != ich) schick(s, f, InetAddress.getByAddress(Krypto.zahl(anfang + i))); if (i % 32 == 0) Thread.sleep(4); } }
        }
        try {
          DatagramPacket p = new DatagramPacket(b, b.length); s.receive(p); if (p.getLength() <= 16) continue; JSONObject x = new JSONObject(new String(b, 16, p.getLength() - 16, "UTF-8")).optJSONObject("result"); String id = x == null ? "" : x.optString("device_id").toLowerCase();
          if (id.matches("[0-9a-f]{8,64}") && x.optString("device_type").matches("SMART\\.(TAPO|KASA)(BULB|PLUG|SWITCH|HUB)") && !x.optBoolean("factory_default") && Lampe.daheim(p.getAddress().getHostAddress()) && !r.containsKey(id)) r.put(id, x.put("ip", p.getAddress().getHostAddress()));
        } catch (SocketTimeoutException e) { /* weiter lauschen */ } catch (org.json.JSONException e) { /* keine Lampe */ }
      }
    } catch (Exception e) { Log.w(Ein.TAG, "Suche: " + e); }
    for (Map.Entry<String, JSONObject> e : r.entrySet()) { String id = e.getKey(); JSONObject x = e.getValue(), v = x.optJSONObject("mgt_encrypt_schm"); int p = v == null ? 80 : v.optInt("http_port", 80); Lampe l = da.get(id); if (l == null) da.put(id, new Lampe(id, x.optString("ip"), p)); else { l.ip = x.optString("ip"); l.port = p > 0 ? p : 80; } besitzer.put(id, x.optString("owner").toLowerCase()); }
    if (!r.isEmpty()) sichere(); return r;
  }
  private static int zahl(InetAddress a) { byte[] b = a.getAddress(); return (b[0] & 255) << 24 | (b[1] & 255) << 16 | (b[2] & 255) << 8 | b[3] & 255; }
  private void sichere() { try { JSONObject o = new JSONObject(); for (Lampe l : da.values()) o.put(l.id, new JSONObject().put("ip", l.ip).put("p", l.port).put("o", besitzer.get(l.id))); sp.edit().putString("l", o.toString()).apply(); } catch (Exception e) { Log.w(Ein.TAG, "Lampen sichern: " + e); } }

  /** Die Lampen verraten, zu welcher E-Mail sie gehören (als Prüfwert). Ist sie nur anders groß oder klein geschrieben, wird das still berichtigt */
  private synchronized void schreibweise() {
    try {
      JSONObject o = gemerkt(); if (o == null) return; String m = o.optString("m"); for (String b : besitzer.values()) { if (b.length() != 32) continue; if (b.equals(o.optString("o"))) return; for (String v : new String[]{m.toLowerCase(), m.substring(0, 1).toUpperCase() + m.substring(1), m.toUpperCase()}) { String[] h = Lampe.Konto.aus(v, ""); if (h[2].equals(b)) { merk(o.put("m", v).put("a", h[0]).put("o", h[2])); return; } } }
    } catch (Exception e) { Log.w(Ein.TAG, "Schreibweise: " + e); }
  }

  private void suche(final String i) {
    Map<String, JSONObject> r = rufe(null, null, 5600); schreibweise(); final JSONArray l = new JSONArray(); final CountDownLatch offen = new CountDownLatch(r.size()); final Lampe.Konto k = konto(); final Map<String, JSONObject> erg = new ConcurrentHashMap<>();
    for (final Map.Entry<String, JSONObject> e : r.entrySet()) pool.execute(() -> {
      try { String mo = e.getValue().optString("device_model"); JSONObject x = new JSONObject().put("id", e.getKey()).put("mo", mo.replaceAll("\\(.*", "")).put("ty", e.getValue().optString("device_type").replaceAll(".*(TAPO|KASA)", "")); if (k == null) x.put("e", "konto"); else try { x.put("z", sauber(da.get(e.getKey()).frage(k, "get_device_info", null))); } catch (Lampe.Fehler f) { x.put("e", fehler(f, e.getKey(), k)); } erg.put(e.getKey(), x); }
      catch (Exception x) { Log.w(Ein.TAG, "Suche: " + x); } finally { offen.countDown(); }
    });
    try { offen.await(25, TimeUnit.SECONDS); for (String id : r.keySet()) if (erg.containsKey(id)) l.put(erg.get(id)); sag(i, new JSONObject().put("l", l).put("w", gesperrt && r.isEmpty() ? -1 : netze().size())); } catch (Exception e) { sag(i, antwort("e", "err:suche")); }
  }
  private String fehler(Lampe.Fehler f, String id, Lampe.Konto k) { String b = besitzer.get(id); Log.i(Ein.TAG, "Lampe " + id.substring(0, 4) + ": " + f.k); return "pw".equals(f.k) && b != null && b.length() == 32 && !b.equals(k.o) ? "mail" : f.k; }

  // ---------- Aufträge der Seite ----------
  private static boolean erlaubt(String was, JSONObject p) {
    if (LESEN.contains(was)) return true; if (p == null || p.toString().length() > 4000) return false; if ("set_lighting_effect".equals(was) || "set_dynamic_light_effect_rule_enable".equals(was)) return true;
    if ("control_child".equals(was)) { JSONObject q = p.optJSONObject("requestData"); return q != null && ("get_device_info".equals(q.optString("method")) || "set_device_info".equals(q.optString("method")) && erlaubt("set_device_info", q.optJSONObject("params"))); }
    if (!"set_device_info".equals(was) || p.length() == 0) return false; for (Iterator<String> k = p.keys(); k.hasNext(); ) if (!WERTE.contains(k.next())) return false; return true;
  }
  /** WLAN-Name, Standort und Gerätenummern gehen niemanden etwas an */
  private static JSONObject sauber(JSONObject o) throws Exception {
    for (String k : PRIVAT) o.remove(k); if (o.has("nickname")) try { o.put("nickname", new String(Base64.decode(o.optString("nickname"), Base64.DEFAULT), "UTF-8")); } catch (Exception e) { o.remove("nickname"); }
    for (Iterator<String> k = o.keys(); k.hasNext(); ) { Object x = o.opt(k.next()); if (x instanceof JSONObject) sauber((JSONObject) x); else if (x instanceof JSONArray) for (int i = 0; i < ((JSONArray) x).length(); i++) if (((JSONArray) x).opt(i) instanceof JSONObject) sauber(((JSONArray) x).getJSONObject(i)); } return o;
  }

  private void frage(String i, JSONObject o) {
    String id = o.optString("id"), was = o.optString("m"); JSONObject p = o.optJSONObject("p"); Lampe.Konto k = konto(); if (!erlaubt(was, p)) { sag(i, antwort("e", "verboten")); return; } if (k == null) { sag(i, antwort("e", "konto")); return; }
    try {
      Lampe l = da.get(id); JSONObject r;
      try { if (l == null) throw new Lampe.Fehler("weg"); r = l.frage(k, was, p); }
      catch (Lampe.Fehler f) {      // hat sie eine neue Adresse bekommen oder schläft ihr Netzteil noch? Einmal nach ihr rufen – im Hintergrund (leise) nur alle fünf Minuten
        long t = System.nanoTime() / 1000000000L; Long z = gerufen.get(id); if (!"weg".equals(f.k) || z != null && t - z < (o.optBoolean("leise") ? 300 : 10)) throw f; gerufen.put(id, t); if (!rufe(id, l == null ? null : l.ip, 2600).containsKey(id)) throw f;
        for (int n = 0; ; n++) try { r = da.get(id).frage(k, was, p); break; } catch (Lampe.Fehler g) { if (!"weg".equals(g.k) || n > 2) throw g; Thread.sleep(500); }      // manche öffnen ihre Tür erst nach dem Ruf
      }
      sag(i, new JSONObject().put("id", id).put("r", sauber(r)));
    } catch (Lampe.Fehler f) { sag(i, antwort("e", fehler(f, id, k))); } catch (Exception e) { sag(i, antwort("e", "err:" + e.getClass().getSimpleName())); }
  }

  void auftrag(final Haupt h, String j) {
    final JSONObject o; try { o = new JSONObject(j); } catch (Exception e) { return; } final String i = o.optString("i"), a = o.optString("a"); if (!i.matches("\\w{1,40}")) return;
    if ("hallo".equals(a)) { sag(i, antwort("k", K)); return; } if (!echt(o.optString("k"))) return;
    if ("konto".equals(a)) h.runOnUiThread(() -> { try { fenster(h, i); } catch (Exception e) { Log.w(Ein.TAG, "Fenster: " + e); sag(i, antwort("e", "err:fenster")); } });
    else if ("weg".equals(a)) { sp.edit().clear().apply(); da.clear(); besitzer.clear(); synchronized (this) { konto = null; } sag(i, antwort("ok", 1)); }
    else if ("suche".equals(a)) pool.execute(() -> suche(i));
    else if ("frage".equals(a)) pool.execute(() -> frage(i, o));
    else sag(i, antwort("e", "unbekannt"));
  }
  private static JSONObject antwort(String k, Object v) { try { return new JSONObject().put(k, v); } catch (Exception e) { return new JSONObject(); } }
  private static void sag(String i, JSONObject o) { Haupt h = Haupt.offen; try { o.put("i", i); } catch (Exception e) { return; } if (h != null && h.br != null) h.br.js("window.PlanerApp&&PlanerApp('tapo'," + JSONObject.quote(o.toString()) + ")"); }
}
