package de.familienplaner.tablet;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Verschließt etwas mit einem Schlüssel, den nur dieses Tablet hat und der es nie verlässt */
final class Tresor {
  private static SecretKey key(String al) throws Exception {
    KeyStore s = KeyStore.getInstance("AndroidKeyStore"); s.load(null);
    if (!s.containsAlias(al)) { KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore"); g.init(new KeyGenParameterSpec.Builder(al, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build()); g.generateKey(); }
    return (SecretKey) s.getKey(al, null);
  }
  static String zu(String al, String t) throws Exception { Cipher x = Cipher.getInstance("AES/GCM/NoPadding"); x.init(Cipher.ENCRYPT_MODE, key(al)); byte[] b = x.doFinal(Krypto.utf(t)), iv = x.getIV(); return Base64.encodeToString(Krypto.zu(new byte[]{(byte) iv.length}, iv, b), Base64.NO_WRAP); }
  static String auf(String al, String t) throws Exception { byte[] b = Base64.decode(t, Base64.DEFAULT); Cipher x = Cipher.getInstance("AES/GCM/NoPadding"); x.init(Cipher.DECRYPT_MODE, key(al), new GCMParameterSpec(128, b, 1, b[0])); return new String(x.doFinal(b, 1 + b[0], b.length - 1 - b[0]), "UTF-8"); }
}
