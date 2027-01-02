package de.familienplaner.tablet;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.KeyguardManager;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.ConsoleMessage;
import android.webkit.PermissionRequest;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebViewRenderProcess;
import android.widget.FrameLayout;
import android.window.OnBackInvokedDispatcher;

import java.io.File;
import java.util.ArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Der Familienplaner in voller Größe: ohne Adressleiste und Reiter, ohne Zoomen. Der Inhalt ist dieselbe Webseite wie überall und hält sich selbst aktuell. */
public class Haupt extends Activity {
  static volatile Haupt offen;
  volatile boolean vorn, geladen, kinder, wachAn;
  volatile boolean wachVor;                                    // wollte die Seite den Bildschirm anlassen, als er ausging? Dann war es jemand mit der Taste
  volatile boolean oben;                                       // der Planer liegt obenauf, nur der Bildschirm ist aus
  boolean wand;                                                // Tablet an der Wand: Die Seite läuft auch im Hintergrund weiter und liegt über dem Sperrbildschirm
  boolean gast;                                                // ein Handy (Oma): Die Leisten des Handys bleiben stehen, damit man wie gewohnt hinaus- und zurückfindet
  private boolean gegangen, fotoWartet;
  private volatile long antwort;                               // letztes Lebenszeichen der Seite
  private long ladeSeit, absturzSeit;
  private int abstuerze;
  private String einmal = "";                                  // Zusatz zur Adresse, nur für das nächste Laden
  private File foto;
  private WebChromeClient.FileChooserParams wahl;
  WebView web;
  FrameLayout rahmen;
  Bruecke br;
  private PermissionRequest frage;
  private ValueCallback<Uri[]> dateien;
  private View gross;
  private WebChromeClient.CustomViewCallback grossZu;
  static String uebergabe = "";
  private boolean egal;
  static final int MIN = 80;                                   // so neu muss die eingebaute Webansicht mindestens sein

  @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
  @Override protected void onCreate(Bundle b) {
    super.onCreate(b); offen = this; Ein e = Ein.lies(this); wand = e.wand && e.an; gast = e.gast; if (wand) sperre(false); Ablage.raeume(this);
    if (Build.VERSION.SDK_INT >= 28) getWindow().getAttributes().layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
    rahmen = new FrameLayout(this); rahmen.setBackgroundColor(0xFFF6F2EC); setContentView(rahmen); baue();
    if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false); else getWindow().getDecorView().setOnSystemUiVisibilityChangeListener(v -> { if ((v & View.SYSTEM_UI_FLAG_FULLSCREEN) == 0) rahmen.postDelayed(this::voll, 1200); });
    /* die Seite selbst erfährt von der Tastatur nichts mehr, sonst würde sie zweimal kürzer */
    rahmen.setOnApplyWindowInsetsListener((v, i) -> {
      int l = 0, o = 0, r = 0, u = tasten(i);
      if (gast && Build.VERSION.SDK_INT >= 30) { Insets s = i.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()); l = s.left; o = s.top; r = s.right; u = Math.max(u, s.bottom); }
      v.setPadding(l, o, r, u); return Build.VERSION.SDK_INT >= 30 ? new WindowInsets.Builder(i).setInsets(WindowInsets.Type.ime(), Insets.NONE).build() : i;
    });
    if (Build.VERSION.SDK_INT >= 33) getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::zurueck);
    String r = nimm(getIntent()); laden(r);
    Ein.wache(this, false);
  }

  @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
  private void baue() {
    if (web != null) { rahmen.removeView(web); web.destroy(); } antwort = SystemClock.elapsedRealtime();
    web = new WebView(this); web.setBackgroundColor(0xFFF6F2EC); web.setOverScrollMode(View.OVER_SCROLL_NEVER); web.setHapticFeedbackEnabled(false); web.setOnLongClickListener(v -> kinder); web.setLongClickable(true);
    WebSettings s = web.getSettings(); s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true); s.setDatabaseEnabled(true); s.setMediaPlaybackRequiresUserGesture(false); s.setSupportZoom(false); s.setBuiltInZoomControls(false); s.setDisplayZoomControls(false);
    s.setTextZoom(100); s.setUseWideViewPort(true); s.setLoadWithOverviewMode(true); s.setMixedContentMode(BuildInfo.PROBE ? WebSettings.MIXED_CONTENT_ALWAYS_ALLOW : WebSettings.MIXED_CONTENT_NEVER_ALLOW); s.setAllowFileAccess(false); s.setCacheMode(WebSettings.LOAD_DEFAULT);
    s.setUserAgentString(s.getUserAgentString() + " FamilienplanerApp/" + BuildInfo.NR);
    if (BuildInfo.PROBE) WebView.setWebContentsDebuggingEnabled(true);
    if (br == null) br = new Bruecke(this); web.addJavascriptInterface(br, "Planer");
    /* eine neue Fassung dieser App: Das Laden übernimmt der Browser des Tablets */
    web.setDownloadListener((u, ua, cd, mt, n) -> { Uri z = Uri.parse(u); if (!unsere(z)) return; try { startActivity(new Intent(Intent.ACTION_VIEW, z).addCategory(Intent.CATEGORY_BROWSABLE)); } catch (Exception e) { Log.w(Ein.TAG, "laden: " + e); } });
    web.setWebViewClient(new Seite()); web.setWebChromeClient(new Rahmen());
    rahmen.addView(web, 0, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
  }

  void laden(final String ruf) {
    if (Looper.myLooper() != Looper.getMainLooper()) { runOnUiThread(() -> laden(ruf)); return; } geladen = false; ladeSeit = SystemClock.elapsedRealtime(); int f = fassung();
    if (f < MIN && !egal && !BuildInfo.PROBE && !getSharedPreferences("planer", MODE_PRIVATE).getBoolean("egal", false)) { Log.w(Ein.TAG, "Webansicht " + f); web.loadDataWithBaseURL(null, blatt("🔄", "Das Tablet braucht erst ein Update", "Seine Webansicht ist noch auf dem Stand " + f + ", der Planer braucht " + MIN + ".<br>Einstellungen → Geräteoptionen → Systemupdates → Jetzt prüfen. Danach diese App neu öffnen.", "familienplaner://trotzdem", "Trotzdem öffnen"), "text/html", "UTF-8", null); return; }
    String zu = ruf.isEmpty() ? einmal : "?ruf=" + ruf; einmal = ""; web.loadUrl(BuildInfo.SEITE + zu);
  }

  /** Stand der eingebauten Webansicht (Chrome-Nummer) */
  int fassung() { try { Matcher m = Pattern.compile("Chrome/(\\d+)").matcher(WebSettings.getDefaultUserAgent(this)); return m.find() ? Integer.parseInt(m.group(1)) : 0; } catch (Exception e) { return 0; } }

  private static String blatt(String bild, String titel, String text, String ziel, String knopf) { return "<meta name=viewport content='width=device-width'><body style='margin:0;min-height:100vh;box-sizing:border-box;padding:24px;display:flex;flex-direction:column;align-items:center;justify-content:center;background:#F6F2EC;font-family:sans-serif;color:#1D1F24;text-align:center'><div style='font-size:74px'>" + bild + "</div><b style='font-size:24px;margin:14px 0 8px'>" + titel + "</b><div style='font-size:17px;line-height:1.5;color:#5d594f;max-width:520px'>" + text + "</div><a href='" + ziel + "' style='margin-top:26px;padding:16px 30px;border-radius:18px;background:#E0603F;color:#fff;font-size:20px;font-weight:700;text-decoration:none'>" + knopf + "</a></body>"; }

  /** Anruf oder Umzug aus dem Browser? Gibt die Nummer des Anrufs zurück */
  private String nimm(Intent i) {
    if (i == null) return ""; String r = i.getStringExtra("ruf"); Uri u = i.getData();
    if (u != null && "familienplaner".equals(u.getScheme()) && "umzug".equals(u.getHost()) && u.getQueryParameter("d") != null) uebergabe = u.getQueryParameter("d");
    if (i.getBooleanExtra("hell", false)) licht(true); if ("bell".equals(i.getStringExtra("was"))) { if (geladen) web.evaluateJavascript("try{Bell.open()}catch(e){}", null); else einmal = "?bell=1"; } Wache d = Wache.ich; if (d != null) d.meldungWeg();
    if (r == null || !r.matches("\\w{4,60}")) return ""; sperre(true); return r;
  }

  @Override protected void onNewIntent(Intent i) {
    super.onNewIntent(i); setIntent(i); an(); String r = nimm(i); if (!r.isEmpty()) { if (geladen) schau(r); else laden(r); } else if (!uebergabe.isEmpty()) laden("");
  }

  /** der Webseite sagen, dass jemand anruft */
  void schau(final String id) { if (!id.matches("\\w{4,60}")) return; runOnUiThread(() -> web.evaluateJavascript("(function(){try{Ruf.schau('" + id + "');return 1}catch(e){return 0}})()", v -> { if (!"1".equals(v)) laden(id); })); }

  /** beim Anruf über den Sperrbildschirm legen und den Bildschirm einschalten; danach gilt die Sperre wieder */
  @SuppressWarnings("deprecation")
  void sperre(final boolean auf) {
    runOnUiThread(() -> {
      boolean ueber = auf || wand; if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(ueber); setTurnScreenOn(auf); }
      int f = WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED, g = WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON | WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD;
      if (ueber) getWindow().addFlags(f); else getWindow().clearFlags(f); if (auf) getWindow().addFlags(g); else getWindow().clearFlags(g);
      if (auf && Build.VERSION.SDK_INT >= 26) { KeyguardManager k = (KeyguardManager) getSystemService(KEYGUARD_SERVICE); if (k != null && k.isKeyguardLocked() && !k.isKeyguardSecure()) k.requestDismissKeyguard(this, null); }
    });
  }

  /** geht der Planer gleich nach vorn, soll dabei auch der Bildschirm angehen – danach gilt das nicht mehr */
  void licht(boolean an) { if (!an) return; sperre(true); rahmen.postDelayed(() -> { if (!Wache.klingeltGerade()) sperre(false); }, 12000); }

  void wand(final Ein e) { runOnUiThread(() -> { if (e.gast != gast) { gast = e.gast; voll(); rahmen.requestApplyInsets(); } boolean neu = e.wand && e.an; if (neu == wand) return; wand = neu; if (!Wache.klingeltGerade()) sperre(false); }); }

  /** Helligkeit nur für den Planer: 0 bis 1, darunter = wie am Tablet eingestellt */
  void hell(final float v) { runOnUiThread(() -> { WindowManager.LayoutParams p = getWindow().getAttributes(); p.screenBrightness = v < 0 ? WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE : Math.max(.004f, Math.min(1f, v)); getWindow().setAttributes(p); }); }

  boolean bildschirm() { return ((PowerManager) getSystemService(POWER_SERVICE)).isInteractive(); }

  // ---------- Lebt die Seite noch? (nur an der Wand, alle zehn Sekunden) ----------
  boolean lebt() { return geladen && SystemClock.elapsedRealtime() - antwort < 40000; }

  /** zugleich der Takt der Seite, wenn sie im Hintergrund liegt: Dort laufen ihre eigenen Uhren nur noch selten */
  void lebst() {
    long t = SystemClock.elapsedRealtime(); if (!geladen) { if (t - ladeSeit > 180000) { Log.w(Ein.TAG, "lädt zu lange"); laden(""); } return; }
    if (t - antwort > 150000) { Log.w(Ein.TAG, "Seite antwortet nicht"); neuStarten(); return; }
    web.evaluateJavascript("(function(){try{window.PlanerApp&&PlanerApp('takt')}catch(e){}return 1})()", v -> antwort = SystemClock.elapsedRealtime());
  }

  /** Die Seite hängt: den Teil beenden, der sie zeichnet, und neu aufbauen */
  void neuStarten() {
    runOnUiThread(() -> {
      geladen = false; antwort = SystemClock.elapsedRealtime(); if (Build.VERSION.SDK_INT < 29) { android.os.Process.killProcess(android.os.Process.myPid()); return; }
      WebViewRenderProcess p = web.getWebViewRenderProcess(); if (p != null && p.terminate()) return; baue(); laden("");
    });
  }

  void wach(final boolean an) { runOnUiThread(() -> { wachAn = an; if (an) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); }); }

  /** Bildschirmtastatur: Die Seite wird so viel kürzer, dass das Feld, in das man schreibt, darüber zu sehen ist */
  @SuppressWarnings("deprecation")
  private int tasten(WindowInsets i) { if (Build.VERSION.SDK_INT >= 30) return i.getInsets(WindowInsets.Type.ime()).bottom; int u = i.getSystemWindowInsetBottom(); return u > getResources().getDisplayMetrics().density * 100 ? u : 0; }

  @SuppressWarnings("deprecation")
  void voll() {
    if (gast) {      // am Handy bleiben Uhr, Akku und die Tasten unten stehen (dunkle Zeichen auf hellem Grund)
      if (Build.VERSION.SDK_INT >= 30) { WindowInsetsController c = getWindow().getInsetsController(); if (c != null) { c.show(WindowInsets.Type.systemBars()); int hellm = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS; c.setSystemBarsAppearance(hellm, hellm); } }
      else getWindow().getDecorView().setSystemUiVisibility(Build.VERSION.SDK_INT >= 26 ? View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
      return;
    }
    if (Build.VERSION.SDK_INT >= 30) { WindowInsetsController c = getWindow().getInsetsController(); if (c != null) { c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE); c.hide(WindowInsets.Type.systemBars()); } return; }
    getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
  }

  @Override public void onWindowFocusChanged(boolean da) { super.onWindowFocusChanged(da); if (da) voll(); }
  @Override protected void onResume() { super.onResume(); offen = this; vorn = true; oben = gegangen = false; an(); voll(); br.melde(); if (gast) { Wache.verpasstWeg(this); final String r = Wache.rufJetzt(); if (!r.isEmpty()) rahmen.postDelayed(() -> { if (vorn && geladen && r.equals(Wache.rufJetzt())) schau(r); }, 1500); } }      // am Handy kommt die App oft erst durch den Tipp auf die Mitteilung nach vorn: Dann den Anruf gleich zeigen
  @Override protected void onUserLeaveHint() { super.onUserLeaveHint(); gegangen = true; }
  @Override protected void onPause() { vorn = false; wachVor = wachAn; oben = !gegangen && !bildschirm(); super.onPause(); }
  /* im Hintergrund ruht die Seite (auf Anrufe passt der Dienst auf) – außer mitten in einem Gespräch und am Tablet an der Wand */
  @Override protected void onStop() { super.onStop(); if (!gegangen && !bildschirm()) oben = true; if (!wachAn && !wand) { web.onPause(); web.pauseTimers(); } }
  @Override protected void onStart() { super.onStart(); an(); }
  private void an() { if (web != null) { web.resumeTimers(); web.onResume(); } }
  @Override protected void onDestroy() { Augen.weg(); if (offen == this) offen = null; br.zu(); rahmen.removeAllViews(); web.destroy(); super.onDestroy(); }

  /** Zurück: schließt in der Seite das oberste Fenster. Aus dem Kids-Modus und am Tablet an der Wand führt der Knopf nicht hinaus */
  @Override public void onBackPressed() { zurueck(); }
  private void zurueck() { if (gross != null) grossWeg(); else if (web.canGoBack()) web.goBack(); else if (!kinder && !wand) moveTaskToBack(true); }

  // ---------- Erlaubnisse ----------
  boolean darf(String p) { return Build.VERSION.SDK_INT < 23 || checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED; }

  void bitte(final String... p) { runOnUiThread(() -> { if (Build.VERSION.SDK_INT >= 23) requestPermissions(p, 5); }); }

  private void beantworte() {
    final PermissionRequest r = frage; if (r == null) return; frage = null; ArrayList<String> ja = new ArrayList<>();
    for (String x : r.getResources()) if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(x) && darf(Manifest.permission.CAMERA) || PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(x) && darf(Manifest.permission.RECORD_AUDIO)) ja.add(x);
    if (ja.isEmpty()) r.deny(); else r.grant(ja.toArray(new String[0]));
  }

  @Override public void onRequestPermissionsResult(int n, String[] p, int[] e) { super.onRequestPermissionsResult(n, p, e); beantworte(); if (fotoWartet) { fotoWartet = false; waehle(); } br.erlaubt(); br.melde(); voll(); }

  @Override protected void onActivityResult(int n, int e, Intent d) {
    super.onActivityResult(n, e, d);
    if (n == 6 && dateien != null) {
      ArrayList<Uri> l = new ArrayList<>(); ClipData c = d == null ? null : d.getClipData();
      if (e == RESULT_OK) { if (c != null && c.getItemCount() > 0) { for (int i = 0; i < c.getItemCount(); i++) if (c.getItemAt(i).getUri() != null) l.add(c.getItemAt(i).getUri()); } else if (d != null && d.getData() != null) l.add(d.getData()); if (l.isEmpty() && foto != null && foto.length() > 0) l.add(Ablage.uri(foto.getName())); }
      dateien.onReceiveValue(l.isEmpty() ? null : l.toArray(new Uri[0])); dateien = null; foto = null;
    }
    br.melde(); voll();
  }

  // ---------- Bild oder Datei auswählen ----------
  private static boolean bild(WebChromeClient.FileChooserParams p) { for (String t : p.getAcceptTypes()) if (t != null && t.startsWith("image/")) return true; return false; }

  /** Will die Seite ein Bild, steht die Kamera mit zur Wahl (oder geht gleich auf). Mehrere Bilder auf einmal gehen auch */
  private void waehle() {
    final WebChromeClient.FileChooserParams p = wahl; if (p == null || dateien == null) return; foto = null; Intent k = null;
    if (bild(p) && darf(Manifest.permission.CAMERA) && getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) {
      foto = new File(Ablage.ordner(this), "Foto_" + System.currentTimeMillis() + ".jpg"); Uri u = Ablage.uri(foto.getName());
      k = new Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, u).addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION); k.setClipData(ClipData.newRawUri("", u));
    }
    Intent i = new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE); ArrayList<String> arten = new ArrayList<>(); for (String t : p.getAcceptTypes()) if (t != null && t.indexOf('/') > 0) arten.add(t.trim());
    i.setType(arten.size() == 1 ? arten.get(0) : "*/*"); if (arten.size() > 1) i.putExtra(Intent.EXTRA_MIME_TYPES, arten.toArray(new String[0])); if (p.getMode() == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
    if (k != null && p.isCaptureEnabled()) try { startActivityForResult(k, 6); return; } catch (Exception e) { k = null; }
    try { startActivityForResult(k == null ? i : Intent.createChooser(i, "Bild auswählen").putExtra(Intent.EXTRA_INITIAL_INTENTS, new Intent[]{k}), 6); }
    catch (Exception e) { Log.w(Ein.TAG, "auswählen: " + e); dateien.onReceiveValue(null); dateien = null; }
  }

  private void grossWeg() { if (gross == null) return; rahmen.removeView(gross); gross = null; web.setVisibility(View.VISIBLE); if (grossZu != null) grossZu.onCustomViewHidden(); grossZu = null; voll(); }

  static boolean unsere(Uri u) { Uri s = Uri.parse(BuildInfo.SEITE); return u != null && s.getScheme().equals(u.getScheme()) && s.getAuthority().equals(u.getAuthority()); }

  private class Seite extends WebViewClient {
    /* das Live-Bild einer Kamera aus dem eigenen WLAN (Strom.java); alles andere lädt die Seite wie immer */
    @Override public android.webkit.WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) { return Strom.fuer(Haupt.this, r); }
    @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
      if (Build.VERSION.SDK_INT >= 24 && !r.isForMainFrame()) return false; Uri u = r.getUrl(); if (unsere(u)) return false;
      if ("familienplaner".equals(u.getScheme())) { if ("trotzdem".equals(u.getHost())) { egal = true; getSharedPreferences("planer", MODE_PRIVATE).edit().putBoolean("egal", true).apply(); laden(""); } return true; }
      if (kinder) return true; try { startActivity(new Intent(Intent.ACTION_VIEW, u).addCategory(Intent.CATEGORY_BROWSABLE)); } catch (Exception e) { Log.i(Ein.TAG, "öffnen: " + e); } return true;
    }
    @Override public void onPageFinished(WebView v, String u) { if (unsere(Uri.parse(u))) { geladen = true; antwort = SystemClock.elapsedRealtime(); } }
    @Override public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
      if (!r.isForMainFrame()) return; geladen = false; Log.w(Ein.TAG, "Seite: " + (Build.VERSION.SDK_INT >= 23 ? e.getDescription() : ""));
      v.loadDataWithBaseURL(null, blatt("📶", "Gerade kein Internet", "", BuildInfo.SEITE, "Noch einmal versuchen"), "text/html", "UTF-8", null);
      rahmen.postDelayed(() -> { if (!geladen && !isFinishing()) laden(""); }, 20000);
    }
    /* Der Teil, der die Seite zeichnet, ist abgestürzt oder wurde vom System beendet: neu aufbauen statt mit abzustürzen */
    @Override public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
      if (v != web) return true; long t = SystemClock.elapsedRealtime(); if (t - absturzSeit > 600000) abstuerze = 0; absturzSeit = t; abstuerze++; geladen = false; ladeSeit = t;
      Log.w(Ein.TAG, "Seite neu aufgebaut (" + abstuerze + ")"); baue(); rahmen.postDelayed(() -> laden(""), abstuerze < 3 ? 100 : Math.min(60000, abstuerze * 5000)); return true;
    }
  }

  private class Rahmen extends WebChromeClient {
    @Override public void onPermissionRequest(final PermissionRequest r) {
      runOnUiThread(() -> {
        if (!unsere(r.getOrigin())) { r.deny(); return; } ArrayList<String> f = new ArrayList<>();
        for (String x : r.getResources()) { if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(x) && !darf(Manifest.permission.CAMERA)) f.add(Manifest.permission.CAMERA); if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(x) && !darf(Manifest.permission.RECORD_AUDIO)) f.add(Manifest.permission.RECORD_AUDIO); }
        if (frage != null) frage.deny(); frage = r; if (f.isEmpty()) beantworte(); else bitte(f.toArray(new String[0]));
      });
    }
    @Override public void onPermissionRequestCanceled(PermissionRequest r) { if (frage == r) frage = null; }
    @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
      if (dateien != null) dateien.onReceiveValue(null); dateien = cb; wahl = p;
      if (bild(p) && !darf(Manifest.permission.CAMERA) && getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) { fotoWartet = true; bitte(Manifest.permission.CAMERA); } else waehle();
      return true;
    }
    @Override public void onShowCustomView(View v, CustomViewCallback cb) { if (gross != null) { cb.onCustomViewHidden(); return; } gross = v; grossZu = cb; rahmen.addView(v, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)); web.setVisibility(View.INVISIBLE); voll(); }
    @Override public void onHideCustomView() { grossWeg(); }
    @Override public Bitmap getDefaultVideoPoster() { return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888); }
    @Override public boolean onConsoleMessage(ConsoleMessage m) { if (BuildInfo.PROBE || m.messageLevel() == ConsoleMessage.MessageLevel.ERROR) Log.i(Ein.TAG, "Seite: " + m.message() + " (" + m.lineNumber() + ")"); return true; }
  }
}
