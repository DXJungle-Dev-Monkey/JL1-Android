package nl.dxjungle.jl1;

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

/**
 * Remembered JungleBBS password (v0.2.23), only when the
 * operator ticked "remember" in the BBS tab.
 *
 * The password is encrypted with AES-256-GCM under a key
 * that lives in the Android Keystore (hardware-backed where
 * the phone supports it) and never leaves the device; only
 * ciphertext + IV (Base64) go into SharedPreferences. A
 * backup therefore never contains the plaintext password —
 * and the ciphertext is useless without the Keystore key,
 * which Android does not back up. Without "remember" the
 * password is memory-only and nothing is stored at all.
 * The BBS session cookie is always memory-only
 * (BbsClient) and is dropped on logout, together with any
 * remembered password (clear()).
 *
 * Every failure degrades to "no remembered password" —
 * never a crash, never a plaintext fallback.
 */
final class BbsSecretStore {

    private static final String KEY_ALIAS = "jl1-bbs-password";
    private static final String PREF_CIPHER = "bbsPassEnc";
    private static final String PREF_IV = "bbsPassIv";
    private static final int GCM_TAG_BITS = 128;

    private final SharedPreferences prefs;

    BbsSecretStore(SharedPreferences prefs) {
        this.prefs = prefs;
    }

    boolean hasRemembered() {
        return prefs.contains(PREF_CIPHER)
                && prefs.contains(PREF_IV);
    }

    /** Encrypt + store; false when the Keystore refused. */
    boolean remember(String password) {
        if (password == null || password.isEmpty()) return false;
        try {
            Cipher cipher = Cipher.getInstance(
                    "AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key());
            byte[] iv = cipher.getIV();
            byte[] encrypted = cipher.doFinal(
                    password.getBytes(StandardCharsets.UTF_8));
            prefs.edit()
                    .putString(PREF_CIPHER, Base64.encodeToString(
                            encrypted, Base64.NO_WRAP))
                    .putString(PREF_IV, Base64.encodeToString(
                            iv, Base64.NO_WRAP))
                    .apply();
            return true;
        } catch (Exception e) {
            clear();
            return false;
        }
    }

    /** Decrypted remembered password, or "" when none/broken. */
    String remembered() {
        try {
            String cipherText = prefs.getString(PREF_CIPHER, "");
            String ivText = prefs.getString(PREF_IV, "");
            if (cipherText.isEmpty() || ivText.isEmpty()) {
                return "";
            }
            Cipher cipher = Cipher.getInstance(
                    "AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key(),
                    new GCMParameterSpec(GCM_TAG_BITS,
                            Base64.decode(ivText, Base64.NO_WRAP)));
            byte[] plain = cipher.doFinal(
                    Base64.decode(cipherText, Base64.NO_WRAP));
            return new String(plain, StandardCharsets.UTF_8);
        } catch (Exception e) {
            // Key gone (factory reset, lock change) or data
            // corrupt: forget it instead of failing forever.
            clear();
            return "";
        }
    }

    /** Forget the remembered password (logout / untick). */
    void clear() {
        prefs.edit().remove(PREF_CIPHER).remove(PREF_IV).apply();
    }

    private SecretKey key() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (store.containsAlias(KEY_ALIAS)) {
            return (SecretKey) store.getKey(KEY_ALIAS, null);
        }
        KeyGenerator generator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES,
                "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT
                        | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(
                        KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return generator.generateKey();
    }
}
