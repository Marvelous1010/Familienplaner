package de.familienplaner.tablet;

import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.YuvImage;
import android.media.Image;
import android.media.MediaCodec;
import android.net.Uri;
import android.os.SystemClock;
import android.util.Log;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

/**
 * Reicht das Live-Bild einer Kamera aus dem eigenen WLAN an den Planer weiter: Die Seite fragt eine Adresse ab, die es im Internet nicht gibt (kamera.planer.invalid) – die Antwort kommt von hier.
 * Ohne Losungswort (siehe Lampen.java) gibt es nichts, und nur für Kameras, deren Code jemand in der App eingetippt hat. Den Code sieht die Seite nie.
 * Aufbau: [Länge 4][Art 1][Zeit in µs 8][Inhalt]. Art 0 = Format, 1 = volles Bild, 2 = Folgebild, 3 = fertiges JPEG, 4 = Fehler, 5 = Lebenszeichen.
 */
final class Strom extends InputStream implements Rtsp.Hoerer {
  static final String HOST = "kamera.planer.invalid"; private static final byte[] S = {0, 0, 0, 1};

  static WebResourceResponse fuer(Haupt h, WebResourceRequest r) {
    Uri u = r.getUrl(); if (u == null || !HOST.equals(u.getHost())) return null; Uri s = Uri.parse(BuildInfo.SEITE); Map<String, String> k = new HashMap<>(); k.put("Access-Control-Allow-Origin", s.getScheme() + "://" + s.getAuthority()); k.put("Cache-Control", "no-store");
    String id = u.getLastPathSegment(); if (!Lampen.echt(u.getQueryParameter("k")) || id == null || !"GET".equals(r.getMethod())) return new WebResourceResponse("text/plain", "utf-8", 403, "Nein", k, new ByteArrayInputStream(new byte[0]));
    boolean foto = "1".equals(u.getQueryParameter("foto")); return new WebResourceResponse(foto ? "image/jpeg" : "application/octet-stream", null, 200, "OK", k, new Strom(h, id, "main".equals(u.getQueryParameter("g")), "1".equals(u.getQueryParameter("j")), foto));
  }

  private final Haupt h; private final String id; private final boolean jpg, foto; private Rtsp r; private final ArrayDeque<byte[]> q = new ArrayDeque<>(); private byte[] jetzt; private int o; private boolean fertig, zu, warte; private long zuletzt = SystemClock.elapsedRealtime();
  private boolean h265; private byte[] vps, sps, pps; private MediaCodec c; private long letztes;

  private Strom(Haupt h, String id, boolean genau, boolean jpg, boolean foto) {
    this.h = h; this.id = id; this.jpg = jpg; this.foto = foto; JSONObject e = Augen.eintrag(h, id);
    if (e == null) { fehler("fehlt"); return; } if (e.optBoolean("f")) { fehler("pw"); return; }      // falscher Code: nicht noch einmal probieren, sonst sperrt sich die Kamera
    String g = genau ? "main" : "sub"; int n = Augen.linse(id); r = new Rtsp(e.optString("ip"), e.optInt("port"), "admin", e.optString("c"), new String[]{"/ch" + n + "/" + g, "/h264/ch" + n + "/" + g + "/av_stream", "/Streaming/Channels/" + n + "0" + (genau ? 1 : 2)}, this); Thread t = new Thread(r, "planer-strom"); t.setDaemon(true); t.start();
  }

  // ---------- die Seite liest ----------
  @Override public int available() { return 0; }
  @Override public int read() throws IOException { byte[] b = new byte[1]; int n = read(b, 0, 1); return n < 0 ? -1 : b[0] & 255; }
  @Override public synchronized int read(byte[] b, int ab, int n) {
    zuletzt = SystemClock.elapsedRealtime(); if (n == 0) return 0; long bis = zuletzt + 4000;
    while (jetzt == null || o >= jetzt.length) { if (zu) return -1; jetzt = q.poll(); o = 0; if (jetzt != null) break; if (fertig) return -1; long w = bis - SystemClock.elapsedRealtime(); if (w <= 0) { if (foto) { bis += 4000; if (SystemClock.elapsedRealtime() - zuletzt > 20000) { ende(); return -1; } continue; } jetzt = rahmen(5, 0, new byte[0]); break; } try { wait(w); } catch (InterruptedException e) { return -1; } }
    int m = Math.min(n, jetzt.length - o); System.arraycopy(jetzt, o, b, ab, m); o += m; zuletzt = SystemClock.elapsedRealtime(); return m;
  }
  @Override public void close() { ende(); }
  private void ende() { Rtsp x; MediaCodec y; synchronized (this) { if (zu) return; zu = true; q.clear(); x = r; notifyAll(); } if (x != null) new Thread(x::zu, "planer-strom-zu").start(); }

  private static byte[] rahmen(int art, long us, byte[]... t) { int n = 9; for (byte[] x : t) n += x.length; ByteBuffer b = ByteBuffer.allocate(4 + n); b.putInt(n).put((byte) art).putLong(us); for (byte[] x : t) b.put(x); return b.array(); }
  private synchronized void schick(int art, long us, byte[]... t) {
    if (zu) return; if (SystemClock.elapsedRealtime() - zuletzt > 20000) { ende(); return; }      // die Seite holt nichts mehr ab: aufhören
    if (art == 2 && warte) return; if (art == 1) warte = false; if (q.size() > 45 && art != 0 && art != 4) { q.clear(); if (art != 3) { warte = art == 2; if (warte) return; } } q.add(foto && art == 3 ? t[0] : rahmen(art, us, t)); notifyAll();
  }

  // ---------- die Kamera liefert ----------
  @Override public void format(boolean h265, byte[] vps, byte[] sps, byte[] pps) {
    this.h265 = h265; this.vps = vps; this.sps = sps; this.pps = pps; int[] g = Rtsp.groesse(h265, sps); if (g == null || g[0] < 16 || g[1] < 16) g = new int[]{1920, 1080};
    try { if (jpg || foto) c = Werk.bau(h265, vps, sps, pps, g[0], g[1], null); if (!foto) schick(0, 0, Krypto.utf(new JSONObject().put("c", Rtsp.kennung(h265, sps)).put("w", g[0]).put("h", g[1]).put("j", jpg).toString())); } catch (Exception e) { Log.w(Ein.TAG, "Strom: " + e); fehler("nichtspielen"); ende(); }
  }
  @Override public void bild(byte[] b, long us, boolean voll) {
    if (jpg || foto) { male(b, us); return; } int a = h265 ? b[4] >> 1 & 63 : b[4] & 31; boolean dabei = !voll || (h265 ? a >= 32 && a <= 35 : a == 7 || a == 9);
    if (dabei) schick(voll ? 1 : 2, us, b); else if (h265) schick(1, us, S, vps, S, sps, S, pps, b); else schick(1, us, S, sps, S, pps, b);      // ein volles Bild muss für sich allein zu lesen sein
  }
  @Override public void fehler(String k) {
    Log.i(Ein.TAG, "Strom " + id + ": " + k); if ("pw".equals(k)) Augen.falsch(h, id); if (!foto) schick(4, 0, Krypto.utf(k)); synchronized (this) { fertig = true; notifyAll(); } MediaCodec x = c; c = null; if (x != null) { try { x.stop(); } catch (Exception e) { /* war schon aus */ } x.release(); }
  }

  /** selbst entpacken und als JPEG weitergeben: für Tablets, deren Webansicht dieses Format nicht spielt, und für einzelne Fotos */
  private void male(byte[] b, long us) {
    MediaCodec x = c; if (x == null) return; if (zu) { c = null; try { x.stop(); } catch (Exception e) { /* egal */ } x.release(); return; }
    try {
      int i = x.dequeueInputBuffer(200000); if (i >= 0) { ByteBuffer p = x.getInputBuffer(i); if (p != null && p.capacity() >= b.length) { p.clear(); p.put(b); x.queueInputBuffer(i, 0, b.length, us, 0); } else x.queueInputBuffer(i, 0, 0, us, 0); }
      MediaCodec.BufferInfo n = new MediaCodec.BufferInfo(); for (int z; (z = x.dequeueOutputBuffer(n, foto ? 60000 : 0)) != MediaCodec.INFO_TRY_AGAIN_LATER; ) {
        if (z < 0) continue; long t = SystemClock.elapsedRealtime(); boolean nimm = t - letztes >= 95 || foto; if (nimm) { Image m = x.getOutputImage(z); if (m != null) { letztes = t; byte[] j = jpeg(m, foto ? 1920 : 1280); m.close(); schick(3, n.presentationTimeUs, j); } else throw new IllegalStateException("kein lesbares Bild"); } x.releaseOutputBuffer(z, false);
        if (foto && nimm) { synchronized (this) { fertig = true; notifyAll(); } c = null; x.stop(); x.release(); new Thread(r::zu, "planer-strom-zu").start(); return; }
      }
    } catch (Exception e) { if (c == null) return; Log.w(Ein.TAG, "Strom: " + e); fehler("nichtspielen"); ende(); }
  }
  private static byte[] jpeg(Image m, int max) {
    Rect k = m.getCropRect(); int s = 1; while (k.width() / s > max) s++; int w = k.width() / s & ~1, h = k.height() / s & ~1; byte[] d = new byte[w * h * 3 / 2]; Image.Plane[] p = m.getPlanes(); byte[] z;
    ByteBuffer y = p[0].getBuffer(); int ys = p[0].getRowStride(), yp = p[0].getPixelStride(); z = new byte[ys]; for (int i = 0; i < h; i++) { int a = (k.top + i * s) * ys; y.position(a); y.get(z, 0, Math.min(ys, y.remaining())); for (int j = 0; j < w; j++) d[i * w + j] = z[(k.left + j * s) * yp]; }
    for (int f = 0; f < 2; f++) { Image.Plane q = p[2 - f]; ByteBuffer u = q.getBuffer(); int us = q.getRowStride(), up = q.getPixelStride(); z = new byte[us]; for (int i = 0; i < h / 2; i++) { int a = (k.top / 2 + i * s) * us; u.position(a); u.get(z, 0, Math.min(us, u.remaining())); for (int j = 0; j < w / 2; j++) d[w * h + i * w + j * 2 + f] = z[(k.left / 2 + j * s) * up]; } }
    ByteArrayOutputStream o = new ByteArrayOutputStream(w * h / 6); new YuvImage(d, ImageFormat.NV21, w, h, null).compressToJpeg(new Rect(0, 0, w, h), 78, o); return o.toByteArray();
  }
}
