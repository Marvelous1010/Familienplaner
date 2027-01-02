package de.familienplaner.tablet;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.os.Build;
import android.util.Log;
import android.view.Surface;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/** Der Baustein des Tablets, der ein Kamera-Bild entpackt. Jedes Tablet hat andere: nehmen, was wirklich anläuft */
final class Werk {
  private static final byte[] S = {0, 0, 0, 1};
  /** erst der übliche Baustein, dann alle anderen, die dieses Format können */
  private static List<String> alle(String mime) { List<String> l = new ArrayList<>(); l.add(""); try { for (MediaCodecInfo i : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) if (!i.isEncoder()) for (String t : i.getSupportedTypes()) if (t.equalsIgnoreCase(mime) && !i.getName().endsWith(".secure")) l.add(i.getName()); } catch (Exception e) { Log.i(Ein.TAG, "Werk: " + e); } return l; }

  /** flaeche = null: Die Bilder kommen zum Lesen heraus (für Fotos) statt auf den Bildschirm */
  static MediaCodec bau(boolean h265, byte[] vps, byte[] sps, byte[] pps, int b, int h, Surface flaeche) throws Exception {
    String mime = h265 ? "video/hevc" : "video/avc"; Exception e = null;
    for (String n : alle(mime)) for (int sparsam = 0; sparsam < 2; sparsam++) {
      MediaFormat f = MediaFormat.createVideoFormat(mime, b, h); if (sparsam == 0) { f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, Math.max(1 << 20, b * h)); if (Build.VERSION.SDK_INT >= 30) f.setInteger(MediaFormat.KEY_LOW_LATENCY, 1); if (Build.VERSION.SDK_INT >= 23) f.setInteger(MediaFormat.KEY_PRIORITY, 0); }
      if (flaeche == null) f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
      if (h265) f.setByteBuffer("csd-0", ByteBuffer.wrap(Krypto.zu(S, vps, S, sps, S, pps))); else { f.setByteBuffer("csd-0", ByteBuffer.wrap(Krypto.zu(S, sps))); f.setByteBuffer("csd-1", ByteBuffer.wrap(Krypto.zu(S, pps))); }
      MediaCodec y = null; try { y = n.isEmpty() ? MediaCodec.createDecoderByType(mime) : MediaCodec.createByCodecName(n); y.configure(f, flaeche, null, 0); y.start(); Log.i(Ein.TAG, "Werk: " + mime + " mit " + y.getName()); return y; } catch (Exception x) { e = x; Log.i(Ein.TAG, "Werk: " + n + "/" + sparsam + " geht nicht: " + x.getMessage()); if (y != null) y.release(); }
    }
    throw e == null ? new IllegalStateException("kein Baustein") : e;
  }
}
