package com.elchanan.smarthome;

import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Keeps the Tuya Access Secret encrypted with an AES-GCM key that lives in the Android Keystore
 * (hardware-backed where the device has it). The key never leaves the Keystore, so a copy of the
 * app's files is not enough to read the secret.
 */
final class SecretStore {

    private static final String ALIAS = "tuya_secret";
    private static final String PROVIDER = "AndroidKeyStore";
    private static final String PREF_ENC = "access_secret_enc";
    private static final String PREF_PLAIN = "access_secret"; // builds before the encryption

    private SecretStore() {}

    /** Returns the stored secret, or "" if there is none or it cannot be decrypted. */
    static String load(SharedPreferences prefs) {
        String enc = prefs.getString(PREF_ENC, null);
        if (enc != null) {
            try {
                return decrypt(enc);
            } catch (Exception e) {
                // Key lost (data restore, wipe, lock-screen change) or blob damaged: ask again.
                prefs.edit().remove(PREF_ENC).commit();
                return "";
            }
        }
        String plain = prefs.getString(PREF_PLAIN, "");
        if (!plain.isEmpty()) {
            try {
                // One editor: the plaintext is removed only together with the encrypted write.
                prefs.edit().putString(PREF_ENC, encrypt(plain)).remove(PREF_PLAIN).commit();
            } catch (Exception ignored) {
                // Could not migrate now; the old value keeps working and we retry on the next start.
            }
        }
        return plain;
    }

    /** Encrypts and stores the secret. Throws if the Keystore fails: it never falls back to plaintext. */
    static void save(SharedPreferences prefs, String secret) throws Exception {
        String enc = encrypt(secret);
        prefs.edit().putString(PREF_ENC, enc).remove(PREF_PLAIN).commit();
    }

    /** Another secret (e.g. the Google client secret), under its own pref key, encrypted with the same Keystore key. */
    static String loadValue(SharedPreferences prefs, String pref) {
        String enc = prefs.getString(pref, null);
        if (enc == null) return "";
        try {
            return decrypt(enc);
        } catch (Exception e) {
            prefs.edit().remove(pref).commit();
            return "";
        }
    }

    /** Stores another secret encrypted; an empty value removes it. Never falls back to plaintext. */
    static void saveValue(SharedPreferences prefs, String pref, String value) throws Exception {
        if (value == null || value.isEmpty()) {
            prefs.edit().remove(pref).commit();
            return;
        }
        prefs.edit().putString(pref, encrypt(value)).commit();
    }

    static boolean has(SharedPreferences prefs) {
        return prefs.contains(PREF_ENC) || prefs.contains(PREF_PLAIN);
    }

    /** Set only by the screenshot tests, where the Android Keystore does not exist. Production code never sets it. */
    static SecretKey testKey;

    private static SecretKey key() throws Exception {
        if (testKey != null) return testKey;
        KeyStore ks = KeyStore.getInstance(PROVIDER);
        ks.load(null);
        if (ks.containsAlias(ALIAS)) {
            KeyStore.Entry e = ks.getEntry(ALIAS, null);
            if (e instanceof KeyStore.SecretKeyEntry) return ((KeyStore.SecretKeyEntry) e).getSecretKey();
        }
        KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER);
        kg.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return kg.generateKey();
    }

    private static String encrypt(String plain) throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, key());
        byte[] iv = c.getIV();
        byte[] ct = c.doFinal(plain.getBytes("UTF-8"));
        byte[] blob = new byte[iv.length + ct.length];
        System.arraycopy(iv, 0, blob, 0, iv.length);
        System.arraycopy(ct, 0, blob, iv.length, ct.length);
        return iv.length + ":" + Base64.encodeToString(blob, Base64.NO_WRAP);
    }

    private static String decrypt(String stored) throws Exception {
        int sep = stored.indexOf(':');
        int ivLen = Integer.parseInt(stored.substring(0, sep));
        byte[] blob = Base64.decode(stored.substring(sep + 1), Base64.NO_WRAP);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, blob, 0, ivLen));
        return new String(c.doFinal(blob, ivLen, blob.length - ivLen), "UTF-8");
    }
}
