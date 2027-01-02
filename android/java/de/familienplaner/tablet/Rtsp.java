package de.familienplaner.tablet;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Holt das Live-Bild einer Kamera direkt aus dem eigenen WLAN (RTSP, alles über eine einzige Verbindung). Reines Java ohne Android, damit es sich am Rechner prüfen lässt.
 * Der Code der Kamera wird genau einmal versucht: Nach „falsch“ hört die Verbindung auf, sonst sperrt die Kamera die Anmeldung für eine Weile.
 */
final class Rtsp implements Runnable {
  interface Hoerer {
    void format(boolean h265, byte[] vps, byte[] sps, byte[] pps);
    /** ein ganzes Bild mit Startcodes (00 00 00 01) */
    void bild(byte[] b, long us, boolean voll);
    /** pw · rtsp (Schalter aus) · weg · pfad · format · ende · voll */
    void fehler(String k);
  }
  static final class Fehler extends IOException { final String k; Fehler(String k) { super(k); this.k = k; } }
  private static final int MAX = 6 << 20;

  private final String host, name, pass; private final int port; private final String[] pfade; private final Hoerer h;
  private volatile boolean zu; private volatile Socket s; private InputStream in; private OutputStream out;
  private int nr, sitz = 60; private String sitzung = "", realm = "", nonce = "", opaque = "", qop = "", algo = ""; private boolean basic, digest; private int nc;
  private boolean h265, da; private byte[] vps, sps, pps; private int art = -1;
  String server = "", pfad = "";

  Rtsp(String host, int port, String name, String pass, String[] pfade, Hoerer h) { this.host = host; this.port = port; this.name = name; this.pass = pass; this.pfade = pfade; this.h = h; }
  void zu() { zu = true; Socket x = s; if (x != null) try { x.close(); } catch (Exception e) { /* schon zu */ } }

  @Override public void run() {
    try { verbinde(); String url = beschreibe(); spiele(url); lies(); }
    catch (Fehler e) { if (!zu) h.fehler(e.k); }
    catch (SocketTimeoutException e) { if (!zu) h.fehler(da ? "ende" : "weg"); }
    catch (EOFException | java.net.SocketException e) { if (!zu) h.fehler(da ? "ende" : String.valueOf(e.getMessage()).toLowerCase(Locale.ROOT).contains("refused") ? "rtsp" : String.valueOf(e.getMessage()).contains("nreach") || e instanceof ConnectException || e instanceof java.net.NoRouteToHostException ? "weg" : "legtauf"); }
    catch (Exception e) { if (!zu) h.fehler(da ? "ende" : "weg"); }
    finally { zu(); }
  }

  /** Gibt es diesen Pfad an der Kamera? Für die zweite Linse. Braucht eine eigene Verbindung */
  boolean gibtEs() { try { verbinde(); beschreibe(); return true; } catch (Exception e) { return false; } finally { zu(); } }

  private void verbinde() throws IOException { Socket x = new Socket(); s = x; if (zu) throw new Fehler("ende"); x.setTcpNoDelay(true); x.connect(new InetSocketAddress(host, port), 4000); x.setSoTimeout(8000); in = new BufferedInputStream(x.getInputStream(), 1 << 16); out = x.getOutputStream(); }

  // ---------- Fragen und Antworten ----------
  private static final class Antwort { int code; final List<String[]> k = new ArrayList<>(); String text = ""; String kopf(String n) { for (String[] x : k) if (x[0].equalsIgnoreCase(n)) return x[1]; return ""; } }
  private String zeile() throws IOException { ByteArrayOutputStream b = new ByteArrayOutputStream(); for (int c; (c = in.read()) != '\n'; ) { if (c < 0) throw new EOFException(); if (c != '\r') b.write(c); if (b.size() > 8192) throw new Fehler("format"); } return b.toString("UTF-8"); }
  private void voll(byte[] b, int n) throws IOException { for (int o = 0; o < n; ) { int r = in.read(b, o, n - o); if (r < 0) throw new EOFException(); o += r; } }

  private void schick(String was, String url, String mehr) throws IOException {
    StringBuilder b = new StringBuilder(was).append(' ').append(url).append(" RTSP/1.0\r\nCSeq: ").append(++nr).append("\r\nUser-Agent: Familienplaner\r\n"); if (!sitzung.isEmpty()) b.append("Session: ").append(sitzung).append("\r\n");
    if (digest) b.append("Authorization: ").append(digest(was, url)).append("\r\n"); else if (basic) b.append("Authorization: Basic ").append(b64(Krypto.utf(name + ":" + pass))).append("\r\n");
    synchronized (this) { out.write(Krypto.utf(b.append(mehr).append("\r\n").toString())); out.flush(); }
  }
  private String digest(String was, String url) {
    String a = md5(name + ":" + realm + ":" + pass), b = md5(was + ":" + url), c = "", r;
    if (qop.isEmpty()) r = md5(a + ":" + nonce + ":" + b); else { String n = String.format(Locale.ROOT, "%08x", ++nc), cn = md5(System.nanoTime() + "x" + nc).substring(0, 16); r = md5(a + ":" + nonce + ":" + n + ":" + cn + ":auth:" + b); c = ", qop=auth, nc=" + n + ", cnonce=\"" + cn + "\""; }
    return "Digest username=\"" + name + "\", realm=\"" + realm + "\", nonce=\"" + nonce + "\", uri=\"" + url + "\", response=\"" + r + "\"" + (algo.isEmpty() ? "" : ", algorithm=" + algo) + (opaque.isEmpty() ? "" : ", opaque=\"" + opaque + "\"") + c;
  }
  private static String md5(String s) { return Krypto.hex(Krypto.md5(Krypto.utf(s))); }

  private Antwort antwort() throws IOException {
    for (;;) {
      in.mark(1); int c = in.read(); if (c < 0) throw new EOFException(); if (c == '$') { byte[] k = new byte[3]; voll(k, 3); int n = (k[1] & 255) << 8 | k[2] & 255; voll(new byte[n], n); continue; } in.reset(); String z = zeile(); if (z.isEmpty()) continue; return antwort(z);
    }
  }
  private Antwort antwort(String z) throws IOException {
    Antwort a = new Antwort(); Matcher m = Pattern.compile("RTSP/\\d\\.\\d (\\d{3}).*").matcher(z); if (!m.matches()) throw new Fehler("format"); a.code = Integer.parseInt(m.group(1));
    for (String y; !(y = zeile()).isEmpty(); ) { int p = y.indexOf(':'); if (p > 0) a.k.add(new String[]{y.substring(0, p).trim(), y.substring(p + 1).trim()}); if (a.k.size() > 100) throw new Fehler("format"); }
    String l = a.kopf("Content-Length"); if (l.matches("\\d{1,6}")) { byte[] b = new byte[Integer.parseInt(l)]; voll(b, b.length); a.text = new String(b, "UTF-8"); } return a;
  }
  private static String wert(String s, String n) { Matcher m = Pattern.compile("(?:^|[\\s,])" + n + "\\s*=\\s*(?:\"([^\"]*)\"|([^\\s,]+))", Pattern.CASE_INSENSITIVE).matcher(s); return !m.find() ? "" : m.group(1) != null ? m.group(1) : m.group(2); }

  /** fragt; will die Kamera eine Anmeldung, dann einmal mit dem Code (und noch einmal nur, wenn allein ihre Nummer abgelaufen war) */
  private Antwort frage(String was, String url, String mehr) throws IOException {
    boolean schon = digest || basic; Antwort a; try { schick(was, url, mehr); a = antwort(); } catch (EOFException | java.net.SocketException e) { if (!was.equals("DESCRIBE") || zu || schon) throw e; zuUndNeu(); schick(was, url, mehr); a = antwort(); } if (a.code != 401) return a; boolean alt = false;
    String d = "", b = ""; for (String[] x : a.k) if (x[0].equalsIgnoreCase("WWW-Authenticate")) { if (x[1].toLowerCase(Locale.ROOT).startsWith("digest") && (d.isEmpty() || !wert(d, "algorithm").isEmpty() && !wert(d, "algorithm").equalsIgnoreCase("MD5"))) d = x[1]; else if (x[1].toLowerCase(Locale.ROOT).startsWith("basic")) b = x[1]; }
    if (!d.isEmpty()) { alt = "true".equalsIgnoreCase(wert(d, "stale")); realm = wert(d, "realm"); nonce = wert(d, "nonce"); opaque = wert(d, "opaque"); algo = wert(d, "algorithm"); qop = wert(d, "qop"); if (!algo.isEmpty() && !algo.equalsIgnoreCase("MD5")) throw new Fehler("format"); digest = true; basic = false; nc = 0; } else if (!b.isEmpty()) basic = true; else throw new Fehler("pw");
    if (schon && !alt || pass.isEmpty()) throw new Fehler("pw"); if ("close".equalsIgnoreCase(a.kopf("Connection"))) { zuUndNeu(); }
    if (was.equals("DESCRIBE") && aufgelegt()) zuUndNeu(); schick(was, url, mehr); a = antwort();      // manche Kameras legen nach der Frage nach dem Code auf. Der Code selbst geht nur ein einziges Mal hinaus: Zu viele Versuche sperren die Kamera
    if (a.code == 401 || a.code == 403) throw new Fehler("pw"); return a;
  }
  /** hat die Kamera inzwischen aufgelegt? */
  private boolean aufgelegt() { try { s.setSoTimeout(60); in.mark(1); int c = in.read(); if (c < 0) return true; in.reset(); return false; } catch (SocketTimeoutException e) { return false; } catch (IOException e) { return true; } finally { try { s.setSoTimeout(8000); } catch (IOException e) { /* dann eben zu */ } } }
  private void zuUndNeu() throws IOException { try { s.close(); } catch (IOException e) { /* egal */ } verbinde(); }

  // ---------- Was sendet die Kamera? ----------
  private String beschreibe() throws IOException {
    Antwort a = null; String url = "";
    for (String p : pfade) { url = "rtsp://" + host + ":" + port + p; a = frage("DESCRIBE", url, "Accept: application/sdp\r\n"); if (a.code == 200) { pfad = p; break; } if (a.code == 453 || a.code == 503) throw new Fehler("voll"); }
    if (a == null || a.code != 200) throw new Fehler("pfad"); server = a.kopf("Server"); String basis = a.kopf("Content-Base"); if (basis.isEmpty()) basis = a.kopf("Content-Location"); if (basis.isEmpty() || !basis.startsWith("rtsp://")) basis = url;
    boolean bild = false; String spur = "", alles = "";
    for (String z : a.text.split("\r?\n")) {
      if (z.startsWith("m=")) { if (bild) break; bild = z.startsWith("m=video"); continue; }
      if (!bild) { if (z.startsWith("a=control:")) alles = z.substring(10).trim(); continue; }
      if (z.startsWith("a=control:")) spur = z.substring(10).trim();
      Matcher m = Pattern.compile("a=rtpmap:(\\d+) ([\\w-]+)/.*").matcher(z); if (m.matches()) { String n = m.group(2).toUpperCase(Locale.ROOT); if (n.equals("H264") || n.equals("H265") || n.equals("HEVC")) { art = Integer.parseInt(m.group(1)); h265 = !n.equals("H264"); } }
      if (z.startsWith("a=fmtp:")) try {
        Matcher q = Pattern.compile("sprop-parameter-sets=([^;\\s]+)").matcher(z); if (q.find()) for (String x : q.group(1).split(",")) merk(vonB64(x));
        q = Pattern.compile("sprop-(?:vps|sps|pps)=([^;\\s]+)").matcher(z); while (q.find()) for (String x : q.group(1).split(",")) { boolean w = h265; h265 = true; merk(vonB64(x)); h265 = w; }
      } catch (RuntimeException e) { /* dann kommen sie mit dem ersten vollen Bild */ }
    }
    if (art < 0) throw new Fehler("format"); if (spur.isEmpty() || spur.equals("*")) return basis; if (spur.startsWith("rtsp://")) return spur; if (alles.startsWith("rtsp://")) basis = alles; return basis + (basis.endsWith("/") ? "" : "/") + spur;
  }

  private void spiele(String url) throws IOException {
    Antwort a = frage("SETUP", url, "Transport: RTP/AVP/TCP;unicast;interleaved=0-1\r\n"); if (a.code == 453 || a.code == 503) throw new Fehler("voll"); if (a.code != 200) throw new Fehler("pfad");
    String t = a.kopf("Session"); int p = t.indexOf(';'); sitzung = p < 0 ? t : t.substring(0, p).trim(); Matcher m = Pattern.compile("timeout\\s*=\\s*(\\d{1,5})").matcher(t); if (m.find()) sitz = Math.max(10, Integer.parseInt(m.group(1)));
    Matcher k = Pattern.compile("interleaved=(\\d+)").matcher(a.kopf("Transport")); if (k.find()) kanal = Integer.parseInt(k.group(1)); ziel = "rtsp://" + host + ":" + port + pfad; a = frage("PLAY", ziel, "Range: npt=0.000-\r\n"); if (a.code == 453 || a.code == 503) throw new Fehler("voll"); if (a.code != 200) throw new Fehler("pfad");
  }
  private int kanal; private String ziel = "";

  // ---------- Der Strom ----------
  private final ByteArrayOutputStream bau = new ByteArrayOutputStream(1 << 17); private ByteArrayOutputStream teil; private boolean hatBild, hatVoll; private long zeit, erste = -1, hoch; private int letzte = -1; private boolean luecke;

  private void lies() throws IOException {
    long gefragt = System.nanoTime(); byte[] b = new byte[65536], k = new byte[3];
    while (!zu) {
      if ((System.nanoTime() - gefragt) / 1000000000L > sitz / 2 - 2) { gefragt = System.nanoTime(); schick("GET_PARAMETER", ziel, ""); }
      int c = in.read(); if (c < 0) throw new EOFException(); if (c == '$') { voll(k, 3); int n = (k[1] & 255) << 8 | k[2] & 255; voll(b, n); if ((k[0] & 255) == kanal) paket(b, n); }
      else if (c == 'R') antwort("R" + zeile()); else if (c != '\r' && c != '\n') { String z = zeile(); while (!z.isEmpty()) z = zeile(); }      // die Kamera fragt selbst etwas: überlesen
    }
  }

  private void paket(byte[] b, int n) {
    if (n < 13 || (b[0] >> 6 & 3) != 2 || (b[1] & 127) != art) return; int o = 12 + 4 * (b[0] & 15); if ((b[0] & 16) != 0) { if (o + 4 > n) return; o += 4 + 4 * ((b[o + 2] & 255) << 8 | b[o + 3] & 255); } if ((b[0] & 32) != 0) n -= b[n - 1] & 255; if (o >= n) return;
    int folge = (b[2] & 255) << 8 | b[3] & 255; if (letzte >= 0 && folge != (letzte + 1 & 65535)) { luecke = true; teil = null; } letzte = folge; long t = (b[4] & 255L) << 24 | (b[5] & 255) << 16 | (b[6] & 255) << 8 | b[7] & 255;
    if (erste < 0) { erste = zeit = t; } else if (t != zeit) { fertig(); if (t < zeit && zeit - t > 1L << 31) hoch += 1L << 32; zeit = t; }
    if (h265) {
      if (n - o < 3) return; int a = b[o] >> 1 & 63;
      if (a == 48) { for (int p = o + 2; p + 2 < n; ) { int l = (b[p] & 255) << 8 | b[p + 1] & 255; p += 2; if (l < 2 || p + l > n) break; stueck(b, p, l); p += l; } }
      else if (a == 49) { int f = b[o + 2]; if ((f & 128) != 0) { teil = new ByteArrayOutputStream(1 << 16); teil.write(b[o] & 0x81 | (f & 63) << 1); teil.write(b[o + 1]); } if (teil != null) { if (teil.size() < MAX) teil.write(b, o + 3, n - o - 3); if ((f & 64) != 0) { byte[] x = teil.toByteArray(); teil = null; stueck(x, 0, x.length); } } }
      else stueck(b, o, n - o);
    } else {
      int a = b[o] & 31;
      if (a == 24) { for (int p = o + 1; p + 2 < n; ) { int l = (b[p] & 255) << 8 | b[p + 1] & 255; p += 2; if (l < 1 || p + l > n) break; stueck(b, p, l); p += l; } }
      else if (a == 28) { if (n - o < 2) return; int f = b[o + 1]; if ((f & 128) != 0) { teil = new ByteArrayOutputStream(1 << 16); teil.write(b[o] & 0xE0 | f & 31); } if (teil != null) { if (teil.size() < MAX) teil.write(b, o + 2, n - o - 2); if ((f & 64) != 0) { byte[] x = teil.toByteArray(); teil = null; stueck(x, 0, x.length); } } }
      else if (a > 0 && a < 24) stueck(b, o, n - o);
    }
    if ((b[1] & 128) != 0) fertig();
  }
  private void stueck(byte[] b, int o, int n) {
    int a = h265 ? b[o] >> 1 & 63 : b[o] & 31; if (h265 ? a >= 32 && a <= 34 : a == 7 || a == 8) { byte[] x = new byte[n]; System.arraycopy(b, o, x, 0, n); merk(x); }
    boolean bild = h265 ? a < 32 : a >= 1 && a <= 5; hatBild |= bild; hatVoll |= h265 ? a >= 16 && a <= 21 : a == 5; if (bau.size() > MAX) { luecke = true; return; } bau.write(0); bau.write(0); bau.write(0); bau.write(1); bau.write(b, o, n);
  }
  private void merk(byte[] x) { if (x.length < 2) return; int a = h265 ? x[0] >> 1 & 63 : x[0] & 31; if (h265) { if (a == 32) vps = x; else if (a == 33) sps = x; else if (a == 34) pps = x; } else if (a == 7) sps = x; else if (a == 8) pps = x; }

  /** ein Bild ist ganz da. Gezeigt wird erst ab einem vollen Bild – auch nach einer Lücke, sonst gäbe es Klötzchen */
  private void fertig() {
    if (!hatBild) return; byte[] x = bau.toByteArray(); bau.reset(); boolean v = hatVoll; hatBild = hatVoll = false; if (v) luecke = false;
    if (!da) { if (!v || sps == null || pps == null || h265 && vps == null) return; da = true; h.format(h265, vps, sps, pps); } if (!luecke) h.bild(x, (zeit + hoch - erste) * 100 / 9, v);
  }

  // ---------- Breite und Höhe stehen im ersten Teil (SPS) ----------
  private static final class Bits {
    final byte[] b; int p; Bits(byte[] r, int ab) { ByteArrayOutputStream o = new ByteArrayOutputStream(); int z = 0; for (int i = ab; i < r.length; i++) { if (z >= 2 && r[i] == 3) { z = 0; continue; } z = r[i] == 0 ? z + 1 : 0; o.write(r[i]); } b = o.toByteArray(); }
    int f(int n) { int v = 0; while (n-- > 0) { v = v << 1 | b[p >> 3] >> 7 - (p & 7) & 1; p++; } return v; }
    void weg(int n) { p += n; }
    int ue() { int n = 0; while (f(1) == 0) if (++n > 31) throw new IllegalStateException(); return (1 << n) - 1 + f(n); }
    int se() { int v = ue(); return (v & 1) != 0 ? v + 1 >> 1 : -(v >> 1); }
  }
  static int[] groesse(boolean h265, byte[] sps) {
    try {
      int w, h, c = 1, l = 0, r = 0, o = 0, u = 0;
      if (h265) {
        Bits b = new Bits(sps, 2); b.weg(4); int n = b.f(3); b.weg(1); b.weg(88); b.weg(8); boolean[] p = new boolean[8], q = new boolean[8]; for (int i = 0; i < n; i++) { p[i] = b.f(1) == 1; q[i] = b.f(1) == 1; } if (n > 0) b.weg(2 * (8 - n)); for (int i = 0; i < n; i++) { if (p[i]) b.weg(88); if (q[i]) b.weg(8); }
        b.ue(); c = b.ue(); if (c == 3) b.weg(1); w = b.ue(); h = b.ue(); if (b.f(1) == 1) { l = b.ue(); r = b.ue(); o = b.ue(); u = b.ue(); } int x = c == 1 || c == 2 ? 2 : 1, y = c == 1 ? 2 : 1; return new int[]{w - x * (l + r), h - y * (o + u)};
      }
      Bits b = new Bits(sps, 1); int a = b.f(8); b.weg(16); b.ue();
      if (a == 100 || a == 110 || a == 122 || a == 244 || a == 44 || a == 83 || a == 86 || a == 118 || a == 128) { c = b.ue(); if (c == 3) b.weg(1); b.ue(); b.ue(); b.weg(1); if (b.f(1) == 1) for (int i = 0; i < (c != 3 ? 8 : 12); i++) if (b.f(1) == 1) { int alt = 8, neu = 8; for (int j = 0; j < (i < 6 ? 16 : 64); j++) { if (neu != 0) neu = alt + b.se() + 256 & 255; if (neu != 0) alt = neu; } } }
      b.ue(); int t = b.ue(); if (t == 0) b.ue(); else if (t == 1) { b.weg(1); b.se(); b.se(); int n = b.ue(); for (int i = 0; i < n; i++) b.se(); } b.ue(); b.weg(1); w = 16 * (b.ue() + 1); h = b.ue() + 1; int ganz = b.f(1); h *= 16 * (2 - ganz); if (ganz == 0) b.weg(1); b.weg(1);
      if (b.f(1) == 1) { l = b.ue(); r = b.ue(); o = b.ue(); u = b.ue(); } int x = c == 1 || c == 2 ? 2 : 1, y = (c == 1 ? 2 : 1) * (2 - ganz); return new int[]{w - x * (l + r), h - y * (o + u)};
    } catch (RuntimeException e) { return null; }
  }

  /** wie der Abspieler der Webseite das Format nennt: avc1.64001f oder hev1.1.6.L93.B0 */
  static String kennung(boolean h265, byte[] sps) {
    if (!h265) return String.format(Locale.ROOT, "avc1.%02x%02x%02x", sps[1] & 255, sps[2] & 255, sps[3] & 255); byte[] b = new Bits(sps, 2).b; int p = b[1] & 255; long k = 0; for (int i = 0; i < 32; i++) if ((b[2 + i / 8] >> 7 - i % 8 & 1) != 0) k |= 1L << i;
    StringBuilder s = new StringBuilder("hev1."); if (p >> 6 > 0) s.append((char) ('A' + (p >> 6) - 1)); s.append(p & 31).append('.').append(Long.toHexString(k).toUpperCase(Locale.ROOT)).append('.').append((p >> 5 & 1) != 0 ? 'H' : 'L').append(b[12] & 255); int n = 6; while (n > 0 && b[5 + n] == 0) n--; for (int i = 0; i < n; i++) s.append('.').append(Integer.toHexString(b[6 + i] & 255).toUpperCase(Locale.ROOT)); return s.toString();
  }

  // ---------- Base64 (das von Android gibt es am Rechner nicht, das von Java erst ab Android 8) ----------
  private static final String Z = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
  static String b64(byte[] b) { StringBuilder s = new StringBuilder(); for (int i = 0; i < b.length; i += 3) { int v = (b[i] & 255) << 16 | (i + 1 < b.length ? (b[i + 1] & 255) << 8 : 0) | (i + 2 < b.length ? b[i + 2] & 255 : 0); s.append(Z.charAt(v >> 18)).append(Z.charAt(v >> 12 & 63)).append(i + 1 < b.length ? Z.charAt(v >> 6 & 63) : '=').append(i + 2 < b.length ? Z.charAt(v & 63) : '='); } return s.toString(); }
  static byte[] vonB64(String s) { ByteArrayOutputStream o = new ByteArrayOutputStream(); int v = 0, n = 0; for (int i = 0; i < s.length(); i++) { int c = Z.indexOf(s.charAt(i)); if (c < 0) continue; v = v << 6 | c; n += 6; if (n >= 8) { n -= 8; o.write(v >> n & 255); } } return o.toByteArray(); }
}
