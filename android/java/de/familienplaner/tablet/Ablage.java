package de.familienplaner.tablet;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.FileNotFoundException;

/** Ein kleiner Ordner der App für Dateien, die an eine andere App gehen (teilen, öffnen) oder von der Kamera kommen. Andere sehen nur die eine Datei, die ihnen gegeben wird. Nach zwei Tagen ist sie weg. */
public class Ablage extends ContentProvider {
  static final String WO = "de.familienplaner.tablet.ablage";

  static File ordner(Context c) { File f = new File(c.getCacheDir(), "ablage"); if (!f.isDirectory()) f.mkdirs(); return f; }
  static Uri uri(String name) { return new Uri.Builder().scheme("content").authority(WO).appendPath(name).build(); }
  static String sauber(String n) { n = String.valueOf(n).replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", " ").replaceAll("\\s+", " ").trim(); if (n.isEmpty() || n.startsWith(".")) n = "Datei" + n; return n.length() > 90 ? n.substring(n.length() - 90) : n; }
  static String art(String name) { int p = name.lastIndexOf('.'); String t = p < 0 ? null : MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substring(p + 1).toLowerCase()); return t == null ? "application/octet-stream" : t; }
  static void raeume(final Context c) { final File o = ordner(c); new Thread(() -> { File[] l = o.listFiles(); if (l != null) for (File f : l) if (System.currentTimeMillis() - f.lastModified() > 2 * 864e5) f.delete(); }).start(); }

  private File datei(Uri u) throws FileNotFoundException {
    String n = u.getLastPathSegment(); if (n == null || !n.equals(sauber(n)) || u.getPathSegments().size() != 1) throw new FileNotFoundException(); return new File(ordner(getContext()), n);
  }

  @Override public boolean onCreate() { return true; }
  @Override public ParcelFileDescriptor openFile(Uri u, String wie) throws FileNotFoundException { return ParcelFileDescriptor.open(datei(u), ParcelFileDescriptor.parseMode(wie)); }
  @Override public String getType(Uri u) { return art(String.valueOf(u.getLastPathSegment())); }
  @Override public Cursor query(Uri u, String[] spalten, String wo, String[] w, String sort) {
    try { File f = datei(u); MatrixCursor c = new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}); c.addRow(new Object[]{f.getName(), f.length()}); return c; } catch (FileNotFoundException e) { return null; }
  }
  @Override public Uri insert(Uri u, ContentValues v) { return null; }
  @Override public int delete(Uri u, String w, String[] a) { return 0; }
  @Override public int update(Uri u, ContentValues v, String w, String[] a) { return 0; }
}
