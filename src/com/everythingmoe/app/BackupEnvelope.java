package com.everythingmoe.app;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.security.SecureRandom;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * The encrypted wrapper around a backup JSON body. New files carry EMB2 and use
 * PBKDF2-HMAC-SHA256; old EMB1 files with PBKDF2-HMAC-SHA1 still open.
 */
final class BackupEnvelope {

    private static final byte[] MAGIC_SHA1 = {(byte) 'E', (byte) 'M', (byte) 'B', (byte) '1'};
    private static final byte[] MAGIC_SHA256 = {(byte) 'E', (byte) 'M', (byte) 'B', (byte) '2'};
    private static final int SALT = 16;
    private static final int IV = 12;
    private static final int TAG = 16;

    private BackupEnvelope() {
    }

    /** Seals with the best scheme this device can open and write. */
    static byte[] seal(byte[] plain, String passphrase) throws Exception {
        return sealWith(plain, passphrase, Kdf.preferred());
    }

    /** Seals with a chosen scheme; package-private so tests can build old-format files. */
    static byte[] sealWith(byte[] plain, String passphrase, int scheme) throws Exception {
        byte[] salt = new byte[SALT];
        byte[] iv = new byte[IV];
        SecureRandom random = new SecureRandom();
        random.nextBytes(salt);
        random.nextBytes(iv);
        byte[] body = cipher(Cipher.ENCRYPT_MODE, passphrase, salt, iv, plain, scheme);
        byte[] magic = scheme == Kdf.SHA256 ? MAGIC_SHA256 : MAGIC_SHA1;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(magic);
        out.write(salt);
        out.write(iv);
        out.write(body);
        return out.toByteArray();
    }

    /** The plain JSON body; an old EMB1 file or a current EMB2 file opens here. */
    static byte[] open(byte[] file, String passphrase) throws Exception {
        if (file == null || file.length < MAGIC_SHA1.length + SALT + IV + TAG) {
            throw new IOException("That is not an EverythingMoe backup");
        }
        int scheme;
        byte[] magic;
        if (startsWith(file, MAGIC_SHA256)) {
            scheme = Kdf.SHA256;
            magic = MAGIC_SHA256;
        } else if (startsWith(file, MAGIC_SHA1)) {
            scheme = Kdf.SHA1;
            magic = MAGIC_SHA1;
        } else {
            throw new IOException("That is not an EverythingMoe backup");
        }
        int head = magic.length + SALT + IV;
        byte[] salt = new byte[SALT];
        byte[] iv = new byte[IV];
        System.arraycopy(file, magic.length, salt, 0, SALT);
        System.arraycopy(file, magic.length + SALT, iv, 0, IV);
        byte[] body = new byte[file.length - head];
        System.arraycopy(file, head, body, 0, body.length);
        return cipher(Cipher.DECRYPT_MODE, passphrase, salt, iv, body, scheme);
    }

    private static byte[] cipher(int mode, String passphrase, byte[] salt, byte[] iv,
            byte[] input, int scheme) throws Exception {
        byte[] keyBytes = Kdf.derive(passphrase, salt, scheme, Kdf.backupRounds(scheme), 256);
        if (keyBytes.length != 32) {
            throw new IOException("Could not open the backup key");
        }
        SecretKeySpec key = new SecretKeySpec(keyBytes, "AES");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, key, new GCMParameterSpec(128, iv));
        return cipher.doFinal(input);
    }

    private static boolean startsWith(byte[] data, byte[] prefix) {
        if (data == null || data.length < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (data[i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }
}
