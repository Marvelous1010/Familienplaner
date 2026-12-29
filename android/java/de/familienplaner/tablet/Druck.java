package de.familienplaner.tablet;

import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.print.PageRange;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintDocumentInfo;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

/** Gibt ein fertiges PDF an den Druckdienst des Tablets weiter */
final class Druck extends PrintDocumentAdapter {
  private final File f;
  Druck(File f) { this.f = f; }

  @Override public void onLayout(PrintAttributes alt, PrintAttributes neu, CancellationSignal halt, LayoutResultCallback cb, Bundle b) {
    if (halt != null && halt.isCanceled()) { cb.onLayoutCancelled(); return; }
    cb.onLayoutFinished(new PrintDocumentInfo.Builder(f.getName()).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).setPageCount(PrintDocumentInfo.PAGE_COUNT_UNKNOWN).build(), !neu.equals(alt));
  }

  @Override public void onWrite(PageRange[] seiten, final ParcelFileDescriptor ziel, final CancellationSignal halt, final WriteResultCallback cb) {
    new Thread(() -> {
      try (InputStream i = new FileInputStream(f); OutputStream o = new FileOutputStream(ziel.getFileDescriptor())) {
        byte[] b = new byte[16384]; int n; while ((n = i.read(b)) > 0) { if (halt != null && halt.isCanceled()) { cb.onWriteCancelled(); return; } o.write(b, 0, n); } cb.onWriteFinished(new PageRange[]{PageRange.ALL_PAGES});
      } catch (Exception e) { cb.onWriteFailed(String.valueOf(e.getMessage())); }
    }).start();
  }
}
