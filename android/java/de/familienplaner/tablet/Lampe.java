package de.familienplaner.tablet;

import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;

/**
 * Eine Tapo-Lampe (oder Steckdose) im eigenen WLAN: anmelden, fragen, schalten – direkt von Gerät zu Gerät, ohne Internet.
 * Je nach Stand spricht sie KLAP oder die neuere Sprache TPAP; welche gerade gilt, sagt sie vor jeder Anmeldung selbst. Nachgelesen bei den offenen Projekten „tapo“ (Mihai Dinculescu, MIT) und „python-kasa“.
 */
final class Lampe {
  /** weg = antwortet nicht · pw = E-Mail oder Passwort stimmt nicht · voll = nach zu vielen Fehlversuchen gesperrt · aus = nimmt keine fremde App an · alt = braucht ein Update · neu:… = spricht etwas, das wir noch nicht können · err:… = anderes */
  static final class Fehler extends Exception { final String k; Fehler(String k) { super(k); this.k = k; } }
  private static final class Sitzung extends Exception { }
  private static final class Weg extends IOException { }      // unter dieser Adresse ist niemand

  /** das Konto der Tapo-App, nur als Prüfwerte: SHA-1 der E-Mail und des Passworts, MD5 der E-Mail (so nennt eine Lampe ihren Besitzer) */
  static final class Konto {
    final String p, o; final byte[] auth;
    Konto(String mail, String pass, String besitzer) { p = pass; o = besitzer; auth = Krypto.sha256(Krypto.vonHex(mail), Krypto.vonHex(pass)); }
    static String[] aus(String mail, String passwort) { return new String[]{Krypto.hex(Krypto.sha1(Krypto.utf(mail))), Krypto.hex(Krypto.sha1(Krypto.utf(passwort))), Krypto.hex(Krypto.md5(Krypto.utf(mail)))}; }
  }

  private static final class Antwort { int code; String kopf = ""; byte[] b = new byte[0]; String keks(String n) { for (String z : kopf.split("\r\n")) if (z.toLowerCase().startsWith("set-cookie:")) for (String t : z.substring(11).split(";")) if (t.trim().startsWith(n + "=")) return t.trim().substring(n.length() + 1); return ""; } }

  private static final SecureRandom Z = new SecureRandom();
  private static final String OKTETT = "application/octet-stream", JSON = "application/json";
  static final int WARTE = 6000;

  final String id;
  volatile String ip, sprache = "";
  volatile int port = 80;
  private byte[] key, iv, sig; private int seq; private long bis; private String keks, weg; private boolean neu;      // neu = TPAP

  Lampe(String id, String ip, int port) { this.id = id; this.ip = ip; this.port = port > 0 ? port : 80; }

  static byte[] zufall(int n) { byte[] b = new byte[n]; Z.nextBytes(b); return b; }
  private static String b64(byte[] b) { return Base64.encodeToString(b, Base64.NO_WRAP); }
  private static byte[] vonB64(String s) throws Fehler { try { return Base64.decode(s, Base64.DEFAULT); } catch (Exception e) { throw new Fehler("err:b64"); } }

  /** nur Geräte im eigenen Netz ansprechen */
  static boolean daheim(String ip) { try { if (ip == null || !ip.matches("\\d{1,3}(\\.\\d{1,3}){3}")) return false; InetAddress a = InetAddress.getByName(ip); return a.isSiteLocalAddress() || BuildInfo.PROBE && a.isLoopbackAddress(); } catch (Exception e) { return false; } }

  /** eine Anfrage, von Hand geschrieben: So bleibt unverschlüsseltes HTTP für alles andere in der App verboten */
  private Antwort post(int port, String pfad, String art, String keks, byte[] inhalt) throws Exception {
    if (!daheim(ip)) throw new Fehler("weg"); Antwort a = new Antwort();
    try (Socket s = new Socket()) {
      try { s.connect(new InetSocketAddress(ip, port), 2500); } catch (IOException e) { throw new Weg(); } s.setSoTimeout(WARTE); s.setTcpNoDelay(true);
      s.getOutputStream().write(Krypto.zu(Krypto.utf("POST " + pfad + " HTTP/1.1\r\nHost: " + ip + (port == 80 ? "" : ":" + port) + "\r\nAccept: */*\r\nContent-Type: " + art + "\r\n" + (keks == null ? "" : "Cookie: " + keks + "\r\n") + "Content-Length: " + inhalt.length + "\r\nConnection: close\r\n\r\n"), inhalt)); s.getOutputStream().flush();
      InputStream e = s.getInputStream(); ByteArrayOutputStream k = new ByteArrayOutputStream(); int c, z = 0; while (z < 4 && (c = e.read()) >= 0) { k.write(c); z = c == (z % 2 == 0 ? 13 : 10) ? z + 1 : c == 13 ? 1 : 0; if (k.size() > 16384) throw new IOException("Kopf zu lang"); }
      if (z < 4) throw new IOException("keine Antwort"); a.kopf = k.toString("ISO-8859-1"); String[] t = a.kopf.split("[ \r]", 3); a.code = Integer.parseInt(t[1]); String kl = a.kopf.toLowerCase(); int lang = -1; for (String l : kl.split("\r\n")) if (l.startsWith("content-length:")) lang = Integer.parseInt(l.substring(15).trim());
      if (lang > 1 << 18) throw new IOException("Antwort zu lang"); ByteArrayOutputStream r = new ByteArrayOutputStream(); byte[] p = new byte[4096];
      if (kl.contains("transfer-encoding: chunked")) for (int n; (n = Integer.parseInt(zeile(e).split(";")[0].trim(), 16)) > 0 && r.size() < 1 << 18; zeile(e)) { for (int m; n > 0 && (m = e.read(p, 0, Math.min(n, 4096))) > 0; n -= m) r.write(p, 0, m); if (n > 0) throw new IOException("abgerissen"); }
      else { int n; while ((lang < 0 || r.size() < lang) && r.size() <= 1 << 18 && (n = e.read(p, 0, lang < 0 ? 4096 : Math.min(4096, lang - r.size()))) > 0) r.write(p, 0, n); if (r.size() < lang) throw new IOException("abgerissen"); }
      a.b = r.toByteArray(); return a;
    }
  }
  private static String zeile(InputStream e) throws IOException { StringBuilder s = new StringBuilder(); int c; while ((c = e.read()) >= 0 && c != 10) if (c != 13) s.append((char) c); if (c < 0) throw new IOException("abgerissen"); return s.toString(); }

  // ---------- Anmelden ----------
  private JSONObject login(int port, JSONObject p) throws Exception {
    Antwort a = post(port, "/", JSON, null, Krypto.utf(new JSONObject().put("method", "login").put("params", p).toString())); if (a.code != 200) throw new Fehler("err:l" + a.code); JSONObject j; try { j = new JSONObject(new String(a.b, "UTF-8")); } catch (Exception e) { throw new Fehler("err:json"); }
    int c = j.optInt("error_code", -1); if (c == -2101) throw new Fehler("voll"); if (c == -2203 || c == -1501 || c == -40401) throw new Fehler("pw"); if (c != 0) throw new Fehler("err:" + c); JSONObject r = j.optJSONObject("result"); return r == null ? new JSONObject() : r;
  }

  private void anmelden(Konto k) throws Exception {
    key = null; JSONObject t = null; try { t = login(port, new JSONObject().put("sub_method", "discover")).optJSONObject("tpap"); } catch (Fehler f) { if ("voll".equals(f.k)) throw f; }      // eine Lampe, die TPAP nicht kennt, lehnt die Frage ab
    neu = t != null; sprache = neu ? "TPAP" : "KLAP"; if (neu) tpap(k, t); else klap(k);
  }

  private void klap(Konto k) throws Exception {
    byte[] l = zufall(16); Antwort a = post(port, "/app/handshake1", OKTETT, null, l); if (a.code == 403) throw new Fehler("aus"); if (a.code == 404 || a.code == 200 && a.b.length < 48) throw new Fehler("alt"); if (a.code != 200) throw new Fehler("err:h" + a.code);
    byte[] r = Arrays.copyOf(a.b, 16); if (!MessageDigest.isEqual(Arrays.copyOfRange(a.b, 16, 48), Krypto.sha256(l, r, k.auth))) throw new Fehler("pw");
    keks = "TP_SESSIONID=" + a.keks("TP_SESSIONID"); long t = 86400; try { t = Long.parseLong(a.keks("TIMEOUT")); } catch (Exception e) { /* einen Tag */ }
    a = post(port, "/app/handshake2", OKTETT, keks, Krypto.sha256(r, l, k.auth)); if (a.code != 200) throw new Fehler("err:g" + a.code);
    byte[] v = Krypto.sha256(Krypto.utf("iv"), l, r, k.auth); iv = Arrays.copyOf(v, 12); seq = new BigInteger(Arrays.copyOfRange(v, 28, 32)).intValue(); sig = Arrays.copyOf(Krypto.sha256(Krypto.utf("ldk"), l, r, k.auth), 28);
    bis = System.nanoTime() + Math.max(60, Math.min(86400, t) - 1200) * 1000000000L; key = Arrays.copyOf(Krypto.sha256(Krypto.utf("lsk"), l, r, k.auth), 16);
  }

  private void tpap(Konto k, JSONObject t) throws Exception {
    if (t.optInt("tls") != 0) throw new Fehler("neu:tls" + t.optInt("tls")); String pake = String.valueOf(t.optJSONArray("pake")); if (!pake.contains("2") || pake.contains("0")) throw new Fehler("neu:pake"); int po = t.optInt("port", 80); byte[] z = zufall(32), leer = new byte[0];
    JSONObject r = login(po, new JSONObject().put("sub_method", "pake_register").put("username", Krypto.hex(Krypto.md5(Krypto.utf("admin")))).put("user_random", b64(z)).put("cipher_suites", new JSONArray().put(1)).put("encryption", new JSONArray().put("aes_128_ccm")).put("passcode_type", "userpw"));
    int n = r.optInt("iterations"); if (r.optInt("cipher_suites") != 1 || !"aes_128_ccm".equals(r.optString("encryption")) || n < 1 || n > 100000) throw new Fehler("neu:art"); JSONObject x = r.optJSONObject("extra_crypt"), xp = x == null ? null : x.optJSONObject("params");
    if (xp == null || !"password_shadow".equals(x.optString("type")) || xp.optInt("passwd_id") != 2) throw new Fehler("neu:pw" + (xp == null ? "" : xp.optInt("passwd_id"))); byte[] w = Krypto.pbkdf2(Krypto.utf(k.p), vonB64(r.optString("dev_salt")), n, 80);
    BigInteger w0 = new BigInteger(1, Arrays.copyOf(w, 40)).mod(Krypto.N), w1 = new BigInteger(1, Arrays.copyOfRange(w, 40, 80)).mod(Krypto.N), ich = new BigInteger(1, zufall(40)).mod(Krypto.N.subtract(BigInteger.ONE)).add(BigInteger.ONE);
    byte[][] s = Krypto.spake(w0, w1, ich, Krypto.sha256(Krypto.utf("PAKE V1"), z, vonB64(r.optString("dev_random"))), leer, leer, vonB64(r.optString("dev_share"))); if (s == null) throw new Fehler("err:anteil");
    r = login(po, new JSONObject().put("sub_method", "pake_share").put("user_share", b64(s[0])).put("user_confirm", b64(s[1]))); if (!MessageDigest.isEqual(vonB64(r.optString("dev_confirm")), s[3])) throw new Fehler("pw"); String st = r.optString("stok"); if (!st.matches("[\\w.~+=-]{4,400}")) throw new Fehler("err:stok");
    iv = Arrays.copyOf(Krypto.hkdf(s[2], Krypto.utf("tp-kdf-salt-aes128-iv"), Krypto.utf("tp-kdf-info-aes128-iv"), 12), 8); seq = r.optInt("start_seq"); weg = "/stok=" + st + "/ds"; keks = String.valueOf(po); bis = System.nanoTime() + 23 * 3600L * 1000000000L; key = Krypto.hkdf(s[2], Krypto.utf("tp-kdf-salt-aes128-key"), Krypto.utf("tp-kdf-info-aes128-key"), 16);
  }

  // ---------- Fragen und schalten ----------
  private String sende(String s) throws Exception {
    if (neu) {
      int q = seq++; byte[] z = Krypto.zahl(q), n = Krypto.zu(iv, z); Antwort a = post(Integer.parseInt(keks), weg, OKTETT, null, Krypto.zu(z, Krypto.ccm(false, key, n, Krypto.utf(s)))); if (a.code == 401 || a.code == 403) throw new Sitzung(); if (a.code != 200) throw new Fehler("err:" + a.code);
      byte[] d = a.b.length < 20 || !Arrays.equals(Arrays.copyOf(a.b, 4), z) ? null : Krypto.ccm(true, key, n, Arrays.copyOfRange(a.b, 4, a.b.length)); if (d == null) throw new Sitzung(); return new String(d, "UTF-8");       // kennt sie die Sitzung nicht mehr, antwortet sie unverschlüsselt
    }
    int q = ++seq; byte[] z = Krypto.zahl(q), n = Krypto.zu(iv, z), c = Krypto.cbc(false, key, n, Krypto.utf(s)); Antwort a = post(port, "/app/request?seq=" + q, OKTETT, keks, Krypto.zu(Krypto.sha256(sig, z, c), c)); if (a.code == 401 || a.code == 403) throw new Sitzung(); if (a.code != 200) throw new Fehler("err:" + a.code);
    if (a.b.length < 48 || (a.b.length - 32) % 16 != 0) throw new Sitzung(); c = Arrays.copyOfRange(a.b, 32, a.b.length); if (!MessageDigest.isEqual(Arrays.copyOf(a.b, 32), Krypto.sha256(sig, z, c))) throw new Sitzung(); return new String(Krypto.cbc(true, key, n, c), "UTF-8");
  }

  private static final String ICH = b64(zufall(16));

  /** ein Befehl und seine Antwort. Ist die Anmeldung abgelaufen, meldet sie sich einmal neu an */
  synchronized JSONObject frage(Konto k, String was, JSONObject p) throws Fehler {
    for (int mal = 0; ; mal++) {
      boolean frisch = key == null || System.nanoTime() > bis;
      try {
        if (frisch) anmelden(k); JSONObject q = new JSONObject().put("method", was).put("request_time_milis", System.currentTimeMillis()).put("terminal_uuid", ICH); if (p != null) q.put("params", p);
        JSONObject a = new JSONObject(sende(q.toString())); int c = a.optInt("error_code"); if (c == 9999 || c == -2402 || c == -40401) throw new Sitzung(); if (c != 0) throw new Fehler("err:" + c); JSONObject r = a.optJSONObject("result"); return r == null ? new JSONObject() : r;
      } catch (Sitzung s) { key = null; if (mal > 0) throw new Fehler("err:sitzung"); }
      catch (Fehler f) { if (!f.k.startsWith("err:-")) key = null; throw f; }
      catch (IOException e) { key = null; if (mal > 0 || frisch || e instanceof Weg) throw new Fehler("weg"); }
      catch (Exception e) { key = null; throw new Fehler("err:" + e.getClass().getSimpleName()); }
    }
  }
  synchronized void vergiss() { key = null; }
}
