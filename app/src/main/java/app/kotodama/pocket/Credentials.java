package app.kotodama.pocket;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class Credentials {
  private static final String GROQ_ALIAS = "pocket.groq";
  private static final String T3_ALIAS = "pocket.t3";
  private final SharedPreferences prefs;
  private final SharedPreferences t3Prefs;

  Credentials(Context context) {
    prefs = context.getSharedPreferences("provider", 0);
    t3Prefs = context.getSharedPreferences("t3_auth", 0);
  }

  boolean configured() {
    return prefs.contains("ciphertext");
  }

  private static SecretKey key(String alias, boolean create) throws Exception {
    KeyStore store = KeyStore.getInstance("AndroidKeyStore");
    store.load(null);
    if (store.containsAlias(alias)) return (SecretKey) store.getKey(alias, null);
    if (!create) throw new IllegalStateException("Save your key again.");
    KeyGenerator generator = KeyGenerator.getInstance("AES", "AndroidKeyStore");
    generator.init(
        new KeyGenParameterSpec.Builder(
                alias, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build());
    return generator.generateKey();
  }

  private static void saveEncrypted(
      SharedPreferences target, String alias, String token, String extraKey, String extraValue)
      throws Exception {
    Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
    cipher.init(Cipher.ENCRYPT_MODE, key(alias, true));
    byte[] bytes = cipher.doFinal(token.getBytes(StandardCharsets.UTF_8));
    SharedPreferences.Editor editor =
        target
            .edit()
            .putString("iv", Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP))
            .putString("ciphertext", Base64.encodeToString(bytes, Base64.NO_WRAP));
    if (extraKey != null) editor.putString(extraKey, extraValue);
    editor.apply();
  }

  private static String readEncrypted(SharedPreferences source, String alias) throws Exception {
    Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
    cipher.init(
        Cipher.DECRYPT_MODE,
        key(alias, false),
        new GCMParameterSpec(128, Base64.decode(source.getString("iv", ""), 0)));
    return new String(
        cipher.doFinal(Base64.decode(source.getString("ciphertext", ""), 0)),
        StandardCharsets.UTF_8);
  }

  void save(String token) throws Exception {
    saveEncrypted(prefs, GROQ_ALIAS, token, null, null);
  }

  String read() throws Exception {
    return readEncrypted(prefs, GROQ_ALIAS);
  }

  boolean clear() {
    return prefs.edit().clear().commit();
  }

  boolean t3Configured() {
    return !readT3Url().isEmpty() && t3Prefs.contains("ciphertext");
  }

  String readT3Url() {
    String url = t3Prefs.getString("url", "");
    return url == null ? "" : url.trim();
  }

  void saveT3(String serverUrl, String bearerToken) throws Exception {
    String cleanUrl = normalizeServerUrl(serverUrl);
    saveEncrypted(t3Prefs, T3_ALIAS, bearerToken.trim(), "url", cleanUrl);
  }

  String readT3Token() throws Exception {
    return readEncrypted(t3Prefs, T3_ALIAS);
  }

  boolean clearT3() {
    return t3Prefs.edit().clear().commit();
  }

  static String normalizeServerUrl(String url) {
    if (url == null) return "";
    String trimmed = url.trim();
    while (trimmed.endsWith("/")) {
      trimmed = trimmed.substring(0, trimmed.length() - 1);
    }
    return trimmed;
  }
}
