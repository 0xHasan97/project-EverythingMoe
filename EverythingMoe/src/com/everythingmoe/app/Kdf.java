package com.everythingmoe.app;

import java.nio.charset.StandardCharsets;

import javax.crypto.Mac;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Password-based key derivation shared by the app lock and encrypted backups.
 * SHA-256 is preferred; SHA-1 stays readable for old hashes and old EMB1 backup files.
 * The manual fallback uses HmacSHA256 only, so SHA-256 backups open on Android 6 too.
 */
final class Kdf {

    static final int SHA1 = 1;
    static final int SHA256 = 2;

    static final int LOCK_ROUNDS_SHA1 = 120000;
    static final int LOCK_ROUNDS_SHA256 = 210000;
    static final int BACKUP_ROUNDS_SHA1 = 150000;
    static final int BACKUP_ROUNDS_SHA256 = 210000;

    private Kdf() {
    }

    /** True when a modern or manual PBKDF2-HMAC-SHA256 path is available. */
    static boolean supportsSha256() {
        try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            return true;
        } catch (Exception missing) {
            try {
                Mac.getInstance("HmacSHA256");
                return true;
            } catch (Exception absent) {
                return false;
            }
        }
    }

    static int preferred() {
        return supportsSha256() ? SHA256 : SHA1;
    }

    static int lockRounds(int scheme) {
        return scheme == SHA256 ? LOCK_ROUNDS_SHA256 : LOCK_ROUNDS_SHA1;
    }

    static int backupRounds(int scheme) {
        return scheme == SHA256 ? BACKUP_ROUNDS_SHA256 : BACKUP_ROUNDS_SHA1;
    }

    static String algorithm(int scheme) {
        return scheme == SHA256 ? "PBKDF2WithHmacSHA256" : "PBKDF2WithHmacSHA1";
    }

    /** The derived bytes, or an empty array when the device cannot derive them. */
    static byte[] derive(String value, byte[] salt, int scheme, int rounds, int bits) {
        if (value == null || salt == null || (scheme != SHA1 && scheme != SHA256)
                || rounds < 1 || bits < 8) {
            return new byte[0];
        }
        PBEKeySpec spec = new PBEKeySpec(value.toCharArray(), salt, rounds, bits);
        try {
            return SecretKeyFactory.getInstance(algorithm(scheme))
                    .generateSecret(spec).getEncoded();
        } catch (Exception useFallback) {
            try {
                return manual(value, salt, rounds, bits, scheme);
            } catch (Exception failed) {
                return new byte[0];
            }
        } finally {
            spec.clearPassword();
        }
    }

    /** RFC 8018 PBKDF2 with the platform HMAC, for devices without the SHA-256 factory. */
    static byte[] manual(String value, byte[] salt, int rounds, int bits, int scheme)
            throws Exception {
        String macName = scheme == SHA256 ? "HmacSHA256" : "HmacSHA1";
        int hashLength = scheme == SHA256 ? 32 : 20;
        int keyLength = (bits + 7) / 8;
        int blocks = (keyLength + hashLength - 1) / hashLength;
        Mac mac = Mac.getInstance(macName);
        mac.init(new SecretKeySpec(value.getBytes(StandardCharsets.UTF_8), macName));
        byte[] out = new byte[keyLength];
        int at = 0;
        for (int block = 1; block <= blocks; block++) {
            mac.update(salt);
            mac.update(new byte[]{
                    (byte) (block >>> 24), (byte) (block >>> 16),
                    (byte) (block >>> 8), (byte) block});
            byte[] u = mac.doFinal();
            byte[] mix = u.clone();
            for (int round = 1; round < rounds; round++) {
                u = mac.doFinal(u);
                for (int i = 0; i < hashLength; i++) {
                    mix[i] ^= u[i];
                }
            }
            int take = Math.min(hashLength, keyLength - at);
            System.arraycopy(mix, 0, out, at, take);
            at += take;
        }
        return out;
    }
}
