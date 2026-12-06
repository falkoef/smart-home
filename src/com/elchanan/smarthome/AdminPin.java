package com.elchanan.smarthome;

import java.security.SecureRandom;
import java.security.spec.KeySpec;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** The 4-digit admin code: only a salted PBKDF2 hash is stored ("salt:hash", hex). No default code exists. */
final class AdminPin {
    private static final int ITER = 20_000;
    /** After this many wrong tries in a row the code is refused for {@link #LOCKOUT_MS}. */
    static final int MAX_TRIES = 5;
    static final long LOCKOUT_MS = 60_000;

    private AdminPin() {}

    static boolean valid(String pin) {
        if (pin == null || pin.length() != 4) return false;
        for (int i = 0; i < 4; i++) if (pin.charAt(i) < '0' || pin.charAt(i) > '9') return false;
        return true;
    }

    static String hash(String pin) {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        return hex(salt) + ":" + hex(derive(pin, salt));
    }

    static boolean verify(String pin, String stored) {
        if (stored == null || !valid(pin)) return false;
        int i = stored.indexOf(':');
        if (i < 0) return false;
        try {
            byte[] salt = unhex(stored.substring(0, i)), want = unhex(stored.substring(i + 1)), got = derive(pin, salt);
            int diff = want.length ^ got.length;
            for (int k = 0; k < Math.min(want.length, got.length); k++) diff |= want[k] ^ got[k];
            return diff == 0;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static byte[] derive(String pin, byte[] salt) {
        try {
            KeySpec spec = new PBEKeySpec(pin.toCharArray(), salt, ITER, 256);
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).getEncoded();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format("%02x", x & 0xff));
        return s.toString();
    }

    private static byte[] unhex(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        return b;
    }
}
