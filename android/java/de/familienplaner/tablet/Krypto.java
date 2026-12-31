package de.familienplaner.tablet;

import java.math.BigInteger;
import java.security.MessageDigest;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Das Rechnen hinter der Anmeldung an den Lampen (Lampe.java): Prüfsummen, Schlüssel ableiten, verschlüsseln und die Kurve P-256 für SPAKE2+ (RFC 9383). Ohne Android, damit es sich am Rechner gegen die veröffentlichten Prüfwerte testen lässt. */
final class Krypto {
  private Krypto() { }

  static byte[] zu(byte[]... t) { int n = 0; for (byte[] b : t) n += b.length; byte[] r = new byte[n]; n = 0; for (byte[] b : t) { System.arraycopy(b, 0, r, n, b.length); n += b.length; } return r; }
  static byte[] utf(String s) { try { return s.getBytes("UTF-8"); } catch (Exception e) { throw new IllegalStateException(e); } }
  static byte[] zahl(int v) { return new byte[]{(byte) (v >> 24), (byte) (v >> 16), (byte) (v >> 8), (byte) v}; }
  static String hex(byte[] b) { StringBuilder s = new StringBuilder(); for (byte x : b) s.append(Character.forDigit(x >> 4 & 15, 16)).append(Character.forDigit(x & 15, 16)); return s.toString(); }
  static byte[] vonHex(String s) { byte[] r = new byte[s.length() / 2]; for (int i = 0; i < r.length; i++) r[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16); return r; }

  static byte[] hash(String art, byte[]... t) { try { MessageDigest m = MessageDigest.getInstance(art); for (byte[] b : t) m.update(b); return m.digest(); } catch (Exception e) { throw new IllegalStateException(e); } }
  static byte[] md5(byte[]... t) { return hash("MD5", t); }
  static byte[] sha1(byte[]... t) { return hash("SHA-1", t); }
  static byte[] sha256(byte[]... t) { return hash("SHA-256", t); }

  private static Mac mac(byte[] k) { try { Mac m = Mac.getInstance("HmacSHA256"); m.init(new SecretKeySpec(k.length == 0 ? new byte[32] : k, "HmacSHA256")); return m; } catch (Exception e) { throw new IllegalStateException(e); } }
  static byte[] hmac(byte[] k, byte[]... t) { Mac m = mac(k); for (byte[] b : t) m.update(b); return m.doFinal(); }

  /** HKDF mit SHA-256 (RFC 5869) */
  static byte[] hkdf(byte[] geheim, byte[] salz, byte[] wozu, int n) {
    byte[] k = hmac(salz, geheim), t = new byte[0], r = new byte[n]; for (int i = 1, w = 0; w < n; i++) { t = hmac(k, t, wozu, new byte[]{(byte) i}); int z = Math.min(32, n - w); System.arraycopy(t, 0, r, w, z); w += z; } return r;
  }

  /** PBKDF2 mit SHA-256 (RFC 8018) – Android 7 kennt es noch nicht fertig */
  static byte[] pbkdf2(byte[] pw, byte[] salz, int runden, int n) {
    Mac m = mac(pw); byte[] r = new byte[n]; for (int i = 1, w = 0; w < n; i++) { m.update(salz); byte[] u = m.doFinal(zahl(i)), t = u.clone(); for (int k = 1; k < runden; k++) { u = m.doFinal(u); for (int j = 0; j < 32; j++) t[j] ^= u[j]; } int z = Math.min(32, n - w); System.arraycopy(t, 0, r, w, z); w += z; } return r;
  }

  static byte[] cbc(boolean auf, byte[] key, byte[] iv, byte[] d) throws Exception { Cipher c = Cipher.getInstance("AES/CBC/PKCS5Padding"); c.init(auf ? Cipher.DECRYPT_MODE : Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv)); return c.doFinal(d); }

  /** AES-CCM (RFC 3610) mit 12 Byte Zähler-Anfang und 16 Byte Prüfwert, ohne Zusatzdaten. auf: entschlüsseln – null, wenn der Prüfwert nicht stimmt */
  static byte[] ccm(boolean auf, byte[] key, byte[] nonce, byte[] d) throws Exception {
    int n = auf ? d.length - 16 : d.length; if (n < 0) return null; Cipher c = Cipher.getInstance("AES/ECB/NoPadding"); c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"));
    byte[] a = new byte[16], m = new byte[16], r = new byte[n]; a[0] = 2; m[0] = 0x3A; System.arraycopy(nonce, 0, a, 1, 12); System.arraycopy(nonce, 0, m, 1, 12); m[13] = (byte) (n >> 16); m[14] = (byte) (n >> 8); m[15] = (byte) n;
    byte[] s0 = c.doFinal(a); m = c.doFinal(m);
    for (int i = 0; i < n; i += 16) {
      int z = i / 16 + 1; a[13] = (byte) (z >> 16); a[14] = (byte) (z >> 8); a[15] = (byte) z; byte[] s = c.doFinal(a);
      for (int k = 0; k < 16 && i + k < n; k++) { r[i + k] = (byte) (d[i + k] ^ s[k]); m[k] ^= auf ? r[i + k] : d[i + k]; } m = c.doFinal(m);
    }
    for (int k = 0; k < 16; k++) m[k] ^= s0[k];
    return !auf ? zu(r, m) : MessageDigest.isEqual(m, Arrays.copyOfRange(d, n, n + 16)) ? r : null;
  }

  // ---------- Kurve P-256: Punkte als { x, y }, null = der Punkt im Unendlichen ----------
  private static BigInteger z(String h) { return new BigInteger(h, 16); }
  private static final BigInteger P = z("ffffffff00000001000000000000000000000000ffffffffffffffffffffffff"), B = z("5ac635d8aa3a93e7b3ebbd55769886bc651d06b0cc53b0f63bce3c3e27d2604b"), DREI = BigInteger.valueOf(3);
  static final BigInteger N = z("ffffffff00000000ffffffffffffffffbce6faada7179e84f3b9cac2fc632551");
  static final BigInteger[] G = {z("6b17d1f2e12c4247f8bce6e563a440f277037d812deb33a0f4a13945d898c296"), z("4fe342e2fe1a7f9b8ee7eb4a7c0f9e162bce33576b315ececbb6406837bf51f5")};
  private static BigInteger mm(BigInteger a, BigInteger b) { return a.multiply(b).mod(P); }

  /** k mal den Punkt q (Jacobi-Koordinaten) */
  static BigInteger[] mal(BigInteger[] q, BigInteger k) {
    k = k.mod(N); if (q == null || k.signum() == 0) return null; BigInteger x = q[0], y = q[1], w = BigInteger.ONE;
    for (int i = k.bitLength() - 2; i >= 0; i--) {
      if (w.signum() != 0) { BigInteger[] d = doppelt(x, y, w); x = d[0]; y = d[1]; w = d[2]; }
      if (!k.testBit(i)) continue;
      if (w.signum() == 0) { x = q[0]; y = q[1]; w = BigInteger.ONE; continue; }
      BigInteger ww = mm(w, w), h = mm(q[0], ww).subtract(x).mod(P), r = mm(mm(q[1], w), ww).subtract(y).mod(P);
      if (h.signum() == 0) { if (r.signum() != 0) { w = BigInteger.ZERO; continue; } BigInteger[] d = doppelt(x, y, w); x = d[0]; y = d[1]; w = d[2]; continue; }
      BigInteger hh = mm(h, h), hhh = mm(h, hh), v = mm(x, hh), x3 = mm(r, r).subtract(hhh).subtract(v).subtract(v).mod(P); y = mm(r, v.subtract(x3)).subtract(mm(y, hhh)).mod(P); x = x3; w = mm(w, h);
    }
    if (w.signum() == 0) return null; BigInteger i = w.modInverse(P), ii = mm(i, i); return new BigInteger[]{mm(x, ii), mm(y, mm(ii, i))};
  }
  private static BigInteger[] doppelt(BigInteger x, BigInteger y, BigInteger w) {
    BigInteger d = mm(w, w), g = mm(y, y), b = mm(x, g), a = mm(DREI.multiply(x.subtract(d)), x.add(d)), x3 = mm(a, a).subtract(b.shiftLeft(3)).mod(P);
    return new BigInteger[]{x3, mm(a, b.shiftLeft(2).subtract(x3)).subtract(mm(g, g).shiftLeft(3)).mod(P), mm(y, w).shiftLeft(1).mod(P)};
  }
  static BigInteger[] plus(BigInteger[] a, BigInteger[] b) {
    if (a == null) return b; if (b == null) return a; BigInteger s; if (a[0].equals(b[0])) { if (!a[1].equals(b[1]) || a[1].signum() == 0) return null; s = mm(mm(a[0], a[0]).multiply(DREI).subtract(DREI), a[1].shiftLeft(1).modInverse(P)); } else s = mm(b[1].subtract(a[1]), b[0].subtract(a[0]).mod(P).modInverse(P));
    BigInteger x = mm(s, s).subtract(a[0]).subtract(b[0]).mod(P); return new BigInteger[]{x, mm(s, a[0].subtract(x)).subtract(a[1]).mod(P)};
  }
  static BigInteger[] minus(BigInteger[] a) { return a == null ? null : new BigInteger[]{a[0], P.subtract(a[1]).mod(P)}; }

  static byte[] fest(BigInteger v, int n) { byte[] b = v.toByteArray(), r = new byte[n]; int z = Math.min(n, b.length); System.arraycopy(b, b.length - z, r, n - z, z); return r; }
  static byte[] roh(BigInteger[] p) { return zu(new byte[]{4}, fest(p[0], 32), fest(p[1], 32)); }
  /** Punkt aus seinen Bytes (lang oder kurz geschrieben) – null, wenn er nicht auf der Kurve liegt */
  static BigInteger[] punkt(byte[] b) {
    boolean kurz = b.length == 33 && (b[0] == 2 || b[0] == 3); if (!kurz && (b.length != 65 || b[0] != 4)) return null; BigInteger x = new BigInteger(1, Arrays.copyOfRange(b, 1, 33)), y; if (x.compareTo(P) >= 0) return null;
    BigInteger r = mm(mm(x, x).subtract(DREI), x).add(B).mod(P); if (kurz) { y = r.modPow(P.add(BigInteger.ONE).shiftRight(2), P); if (y.testBit(0) != (b[0] == 3)) y = P.subtract(y); } else y = new BigInteger(1, Arrays.copyOfRange(b, 33, 65));
    return y.compareTo(P) < 0 && mm(y, y).equals(r) ? new BigInteger[]{x, y} : null;
  }

  // ---------- SPAKE2+ (RFC 9383): beweisen, dass man das Passwort kennt, ohne es zu schicken ----------
  private static final byte[] M = vonHex("02886e2f97ace46e55ba9dd7242579f2993b64e16ef3dcab95afd497333d8fa12f"), NN = vonHex("03d8bbd6c639c62937b04d997f38c3770719c629d7014d49a24b4f98baa1292b49"), LEER = new byte[0];

  /** Antwort: eigener Anteil, eigener Beweis, gemeinsamer Schlüssel, erwarteter Beweis der Lampe – null, wenn der Anteil der Lampe nicht taugt */
  static byte[][] spake(BigInteger w0, BigInteger w1, BigInteger x, byte[] rahmen, byte[] ich, byte[] du, byte[] anteil) {
    BigInteger[] m = punkt(M), n = punkt(NN), y = punkt(anteil); if (y == null) return null; BigInteger[] s = plus(mal(G, x), mal(m, w0)), u = plus(y, minus(mal(n, w0))), z = mal(u, x), v = mal(u, w1); if (s == null || z == null || v == null) return null;
    byte[] t = LEER; for (byte[] b : new byte[][]{rahmen, ich, du, roh(m), roh(n), roh(s), roh(y), roh(z), roh(v), fest(w0, 32)}) t = zu(t, new byte[]{(byte) b.length, (byte) (b.length >> 8), 0, 0, 0, 0, 0, 0}, b);
    byte[] k = sha256(t), c = hkdf(k, LEER, utf("ConfirmationKeys"), 64); return new byte[][]{roh(s), hmac(Arrays.copyOf(c, 32), roh(y)), hkdf(k, LEER, utf("SharedKey"), 32), hmac(Arrays.copyOfRange(c, 32, 64), roh(s))};
  }
}
