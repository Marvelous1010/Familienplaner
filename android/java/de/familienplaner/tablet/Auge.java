package de.familienplaner.tablet;

import android.graphics.Bitmap;
import android.graphics.SurfaceTexture;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Surface;
import android.view.TextureView;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/** Ein Live-Bild einer Kamera aus dem eigenen WLAN: holen (Rtsp), entpacken lassen (das kann das Tablet selbst) und zeigen. Dazu sieht es nach, ob sich im Bild etwas bewegt */
final class Auge implements Rtsp.Hoerer, TextureView.SurfaceTextureListener {
  interface Melder { void neu(Auge a); }
  private static final byte[] S = {0, 0, 0, 1};
  final String host, name; final int port; private final String code; private final String[] pfade; private final TextureView v; private final Melder m; private final Handler ui = new Handler(Looper.getMainLooper());
  private Rtsp r; private Surface flaeche; private SurfaceTexture stoff; private MediaCodec c; private Thread aus; private volatile boolean zu, offen, wartet; private long los, zuletzt, zaehlSeit; private int zahl, runde;
  volatile String fehler = "", art = ""; volatile int breite, hoehe, erstes = -1, verloren; volatile float proSek; volatile long bewegt; boolean linse2, direkt; volatile boolean geprueft;

  Auge(String host, int port, String name, String code, boolean genau, TextureView v, Melder m) { this.host = host; this.port = port; this.name = name; this.code = code; this.v = v; this.m = m; String g = genau ? "main" : "sub"; pfade = new String[]{"/ch1/" + g, "/h264/ch1/" + g + "/av_stream", "/Streaming/Channels/10" + (genau ? 1 : 2)}; }

  void an() { v.setSurfaceTextureListener(this); if (v.isAvailable()) onSurfaceTextureAvailable(v.getSurfaceTexture(), 0, 0); ui.postDelayed(schau, 1500); }
  void aus() { if (zu) return; zu = true; ui.removeCallbacksAndMessages(null); if (r != null) r.zu(); v.setSurfaceTextureListener(null); new Thread(() -> { Thread t = aus; offen = false; if (t != null) try { t.join(1500); } catch (InterruptedException e) { /* egal */ } weg(); if (flaeche != null) flaeche.release(); if (stoff != null) stoff.release(); }, "planer-auge-zu").start(); }

  @Override public void onSurfaceTextureAvailable(SurfaceTexture s, int w, int h) { if (zu) return; if (flaeche == null) { flaeche = new Surface(s); start(); } }
  @Override public void onSurfaceTextureSizeChanged(SurfaceTexture s, int w, int h) { }
  @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture s) { stoff = s; aus(); return false; }      // erst loslassen, wenn niemand mehr hineinmalt
  @Override public void onSurfaceTextureUpdated(SurfaceTexture s) { }

  private void start() { if (zu) return; fehler = ""; if (erstes < 0) los = SystemClock.elapsedRealtime(); r = new Rtsp(host, port, "admin", code, pfade, this); Thread t = new Thread(r, "planer-auge"); t.setDaemon(true); t.start(); }
  private synchronized void weg() { MediaCodec x = c; c = null; offen = false; if (x != null) { try { x.stop(); } catch (Exception e) { /* war schon aus */ } x.release(); } }

  // ---------- kommt von Rtsp, in dessen eigenem Faden ----------
  @Override public void format(boolean h265, byte[] vps, byte[] sps, byte[] pps) {
    int[] g = Rtsp.groesse(h265, sps); if (g == null || g[0] < 16 || g[1] < 16) g = new int[]{1920, 1080}; breite = g[0]; hoehe = g[1]; art = h265 ? "H.265" : "H.264";
    try {
      synchronized (this) {
        if (zu) return; String mime = h265 ? "video/hevc" : "video/avc"; Exception e = null;
        for (String n : werke(mime)) for (int sparsam = 0; sparsam < 2 && c == null; sparsam++) {      // jedes Tablet hat andere Bausteine dafür: nehmen, was wirklich anläuft
          MediaFormat f = MediaFormat.createVideoFormat(mime, g[0], g[1]); if (sparsam == 0) { f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, Math.max(1 << 20, g[0] * g[1])); if (Build.VERSION.SDK_INT >= 30) f.setInteger(MediaFormat.KEY_LOW_LATENCY, 1); if (Build.VERSION.SDK_INT >= 23) f.setInteger(MediaFormat.KEY_PRIORITY, 0); }
          if (h265) f.setByteBuffer("csd-0", ByteBuffer.wrap(Krypto.zu(S, vps, S, sps, S, pps))); else { f.setByteBuffer("csd-0", ByteBuffer.wrap(Krypto.zu(S, sps))); f.setByteBuffer("csd-1", ByteBuffer.wrap(Krypto.zu(S, pps))); }
          MediaCodec y = null; try { y = n.isEmpty() ? MediaCodec.createDecoderByType(mime) : MediaCodec.createByCodecName(n); y.configure(f, flaeche, null, 0); y.start(); c = y; Log.i(Ein.TAG, "Auge: " + art + " mit " + y.getName()); } catch (Exception x) { e = x; Log.i(Ein.TAG, "Auge: " + n + "/" + sparsam + " geht nicht: " + x.getMessage()); if (y != null) y.release(); }
        }
        if (c == null) throw e == null ? new IllegalStateException("kein Baustein") : e; offen = true; wartet = false;
      }
      final MediaCodec x = c; aus = new Thread(() -> zeige(x), "planer-auge-bild"); aus.setDaemon(true); aus.start();
    } catch (Exception e) { Log.w(Ein.TAG, "Auge: " + e); fehler("nichtspielen"); r.zu(); }
  }

  /** erst der übliche Baustein, dann alle anderen, die dieses Format können */
  private static List<String> werke(String mime) { List<String> l = new ArrayList<>(); l.add(""); try { for (MediaCodecInfo i : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) if (!i.isEncoder()) for (String t : i.getSupportedTypes()) if (t.equalsIgnoreCase(mime) && !i.getName().endsWith(".secure")) l.add(i.getName()); } catch (Exception e) { Log.i(Ein.TAG, "Auge: " + e); } return l; }

  @Override public void bild(byte[] b, long us, boolean voll) {
    MediaCodec x = c; if (x == null || !offen) return; if (wartet && !voll) return;
    try { int i = x.dequeueInputBuffer(300000); if (i < 0) { verloren++; wartet = true; return; } ByteBuffer p = x.getInputBuffer(i); if (p == null || p.capacity() < b.length) { x.queueInputBuffer(i, 0, 0, us, 0); verloren++; wartet = true; return; } wartet = false; p.clear(); p.put(b); x.queueInputBuffer(i, 0, b.length, us, 0); }
    catch (Exception e) { if (offen && !zu) { Log.w(Ein.TAG, "Auge: " + e); offen = false; fehler("nichtspielen"); r.zu(); } }
  }

  private void zeige(MediaCodec x) {
    MediaCodec.BufferInfo n = new MediaCodec.BufferInfo();
    try { while (offen && !zu) { int i = x.dequeueOutputBuffer(n, 100000); if (i < 0) continue; x.releaseOutputBuffer(i, true); long t = SystemClock.elapsedRealtime(); zuletzt = t; runde = 0; if (erstes < 0) { erstes = (int) (t - los); melde(); pruefe(); } if (zaehlSeit == 0) zaehlSeit = t; zahl++; if (t - zaehlSeit >= 3000) { proSek = zahl * 1000f / (t - zaehlSeit); zahl = 0; zaehlSeit = t; } } }
    catch (Exception e) { if (offen && !zu) Log.w(Ein.TAG, "Auge: " + e); }
  }

  @Override public void fehler(String k) {
    if (zu) return; fehler = k; Log.i(Ein.TAG, "Auge: " + k); weg(); melde();
    if (("ende".equals(k) || "weg".equals(k)) && runde < 5) { runde++; ui.postDelayed(this::start, 2000L * runde); }      // von selbst wiederkommen – aber nie mit einem falschen Code
  }
  private void melde() { ui.post(() -> { if (!zu) m.neu(this); }); }

  /** Kann die Kamera mehr? Zweite Linse (eigener Kanal) und Bewegung ohne Umweg melden (ONVIF) – nur fragen, nichts umstellen */
  private void pruefe() { if (geprueft) return; Thread t = new Thread(() -> { linse2 = new Rtsp(host, port, "admin", code, new String[]{"/ch2/sub", "/Streaming/Channels/202"}, this).gibtEs(); direkt = onvif(host); geprueft = true; melde(); }, "planer-auge-mehr"); t.setDaemon(true); t.start(); }
  private static boolean onvif(String host) {
    try (java.net.Socket s = new java.net.Socket()) {
      s.connect(new java.net.InetSocketAddress(host, BuildInfo.PROBE ? 8580 : 80), 2500); s.setSoTimeout(3000); String f = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><s:Envelope xmlns:s=\"http://www.w3.org/2003/05/soap-envelope\"><s:Body><GetSystemDateAndTime xmlns=\"http://www.onvif.org/ver10/device/wsdl\"/></s:Body></s:Envelope>";
      s.getOutputStream().write(Krypto.utf("POST /onvif/device_service HTTP/1.1\r\nHost: " + host + "\r\nContent-Type: application/soap+xml; charset=utf-8\r\nContent-Length: " + f.length() + "\r\nConnection: close\r\n\r\n" + f)); byte[] b = new byte[4096]; StringBuilder a = new StringBuilder(); int n; java.io.InputStream in = s.getInputStream();
      try { while (a.length() < 20000 && (n = in.read(b)) > 0) { a.append(new String(b, 0, n, "ISO-8859-1")); if (a.indexOf("SystemDateAndTime") >= 0) return true; } } catch (java.io.IOException e) { /* reicht nicht */ } return false;
    } catch (Exception e) { return false; }
  }

  // ---------- Bewegt sich etwas? Ein winziges Abbild, dreimal in der Sekunde, verglichen mit dem gewohnten Bild ----------
  private static final int W = 64, H = 36; private final int[] jetzt = new int[W * H]; private float[] gewohnt; private Bitmap klein; private int treffer;
  private final Runnable schau = new Runnable() { @Override public void run() {
    if (zu) return; ui.postDelayed(this, 330); long t = SystemClock.elapsedRealtime(); if (zuletzt == 0 || t - zuletzt > 2000 || !v.isAvailable()) { gewohnt = null; return; }
    try {
      if (klein == null) klein = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888); v.getBitmap(klein); klein.getPixels(jetzt, 0, W, 0, 0, W, H); boolean neu = gewohnt == null; if (neu) gewohnt = new float[W * H * 3]; int n = 0, alle = W * (H - 8);
      for (int i = 0; i < W * H; i++) { int p = jetzt[i], z = i / W; float d = 0; for (int k = 0; k < 3; k++) { int x = p >> 16 - 8 * k & 255; int q = i * 3 + k; if (neu) gewohnt[q] = x; else { d = Math.max(d, Math.abs(x - gewohnt[q])); gewohnt[q] += (x - gewohnt[q]) * .15f; } } if (z >= 5 && z < H - 3 && d > 24) n++; }      // oben und unten stehen Uhr und Name
      if (neu) return; float a = n / (float) alle; if (a > .6f) { gewohnt = null; treffer = 0; return; } treffer = a > .02f ? treffer + 1 : 0; if (treffer >= 2) { boolean frisch = t - bewegt > 3000; bewegt = t; if (frisch) m.neu(Auge.this); }
    } catch (Exception e) { Log.i(Ein.TAG, "Auge: " + e); }
  } };
}
