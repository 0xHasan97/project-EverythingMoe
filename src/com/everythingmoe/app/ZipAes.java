package com.everythingmoe.app;

import java.io.IOException;
import java.io.InputStream;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * WinZip AES (AE-1, AE-2) decoder for ZIP entries. Commons Compress reads the container,
 * and this class turns the raw entry bytes into the plain compressed stream:
 * salt, 2-byte password check, AES-CTR ciphertext, 10-byte HMAC-SHA1.
 */
final class ZipAes {

    static final class Spec {
        int strength;
        int method;
        int saltLength;
        int keyLength;

        Spec(int strength, int method) {
            this.strength = strength;
            this.method = method;
            this.keyLength = strength == 1 ? 16 : (strength == 2 ? 24 : 32);
            this.saltLength = this.keyLength / 2;
        }
    }

    static final class PasswordException extends Exception {
        PasswordException() {
            super("wrong password");
        }
    }

    private static final int EXTRA_ID = 0x9901;
    private static final int MAC_BYTES = 10;

    private ZipAes() {
    }

    /** Reads the 0x9901 extra field from the extra bytes of a ZIP header. */
    static Spec parseExtra(byte[] extra) {
        if (extra == null) {
            return null;
        }
        int at = 0;
        while (at + 4 <= extra.length) {
            int id = (extra[at] & 0xFF) | ((extra[at + 1] & 0xFF) << 8);
            int size = (extra[at + 2] & 0xFF) | ((extra[at + 3] & 0xFF) << 8);
            at += 4;
            if (size < 0 || at + size > extra.length) {
                return null;
            }
            if (id == EXTRA_ID && size >= 7) {
                int version = (extra[at] & 0xFF) | ((extra[at + 1] & 0xFF) << 8);
                int vendor = (extra[at + 2] & 0xFF) | ((extra[at + 3] & 0xFF) << 8);
                int strength = extra[at + 4] & 0xFF;
                int method = (extra[at + 5] & 0xFF) | ((extra[at + 6] & 0xFF) << 8);
                if (version != 1 && version != 2) {
                    return null;
                }
                if (vendor != 0x4541 || strength < 1 || strength > 3) {
                    return null;
                }
                return new Spec(strength, method);
            }
            at += size;
        }
        return null;
    }

    /** Opens the plain compressed stream from the raw AES entry stream. */
    static InputStream open(InputStream raw, String password, Spec spec) throws Exception {
        if (password == null || password.length() == 0) {
            throw new PasswordException();
        }
        byte[] salt = new byte[spec.saltLength];
        readFully(raw, salt);
        int verifier = ((raw.read() & 0xFF) << 8) | (raw.read() & 0xFF);
        byte[] material = Kdf.derive(password, salt, Kdf.SHA1, 1000,
                (spec.keyLength * 2 + 2) * 8);
        if (material.length != spec.keyLength * 2 + 2) {
            throw new IOException("Could not read the AES key");
        }
        byte[] encKey = new byte[spec.keyLength];
        byte[] authKey = new byte[spec.keyLength];
        System.arraycopy(material, 0, encKey, 0, spec.keyLength);
        System.arraycopy(material, spec.keyLength, authKey, 0, spec.keyLength);
        int check = ((material[spec.keyLength * 2] & 0xFF) << 8)
                | (material[spec.keyLength * 2 + 1] & 0xFF);
        if (check != verifier) {
            throw new PasswordException();
        }
        AesInputStream plain = new AesInputStream(raw, encKey, authKey);
        if (spec.method == 0) {
            return plain;
        }
        if (spec.method == 8) {
            return new InflaterInputStream(plain, new Inflater(true), 65536);
        }
        plain.close();
        throw new IOException("This ZIP uses a packing method this app cannot open");
    }

    private static void readFully(InputStream in, byte[] target) throws IOException {
        int at = 0;
        while (at < target.length) {
            int got = in.read(target, at, target.length - at);
            if (got <= 0) {
                throw new IOException("The encrypted ZIP is too short");
            }
            at += got;
        }
    }

    /** AES-CTR with the WinZip little-endian counter, plus the HMAC check at the end. */
    private static final class AesInputStream extends InputStream {
        private final InputStream raw;
        private final Cipher aes;
        private final Mac mac;
        private final byte[] counter = new byte[16];
        private final byte[] stream = new byte[16];
        private final byte[] pending = new byte[MAC_BYTES];
        private int pendingLength;
        private int streamAt = 16;
        private final byte[] cipherBuf = new byte[8192];
        private final byte[] plainBuf = new byte[8200];
        private int plainAt;
        private int plainLength;
        private boolean finished;

        AesInputStream(InputStream raw, byte[] encKey, byte[] authKey) throws Exception {
            this.raw = raw;
            this.aes = Cipher.getInstance("AES/ECB/NoPadding");
            this.aes.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(encKey, "AES"));
            this.mac = Mac.getInstance("HmacSHA1");
            this.mac.init(new SecretKeySpec(authKey, "HmacSHA1"));
            this.counter[0] = 1;
        }

        private int fill() throws IOException {
            while (plainLength == 0) {
                if (finished) {
                    return -1;
                }
                int got = raw.read(cipherBuf);
                if (got < 0) {
                    finished = true;
                    if (pendingLength != MAC_BYTES) {
                        throw new IOException("The encrypted ZIP has no authentication code");
                    }
                    byte[] expected = mac.doFinal();
                    int diff = 0;
                    for (int i = 0; i < MAC_BYTES; i++) {
                        diff |= (expected[i] ^ pending[i]) & 0xFF;
                    }
                    if (diff != 0) {
                        throw new IOException("The encrypted ZIP failed its authentication check");
                    }
                    return -1;
                }
                int total = pendingLength + got;
                byte[] all = new byte[total];
                System.arraycopy(pending, 0, all, 0, pendingLength);
                System.arraycopy(cipherBuf, 0, all, pendingLength, got);
                int process = total - MAC_BYTES;
                if (process <= 0) {
                    System.arraycopy(all, 0, pending, 0, total);
                    pendingLength = total;
                    continue;
                }
                System.arraycopy(all, process, pending, 0, MAC_BYTES);
                pendingLength = MAC_BYTES;
                mac.update(all, 0, process);
                try {
                    for (int i = 0; i < process; i++) {
                        if (streamAt == 16) {
                            byte[] block = aes.doFinal(counter);
                            System.arraycopy(block, 0, stream, 0, 16);
                            streamAt = 0;
                            for (int c = 0; c < 16; c++) {
                                counter[c] = (byte) (counter[c] + 1);
                                if (counter[c] != 0) {
                                    break;
                                }
                            }
                        }
                        all[i] = (byte) (all[i] ^ stream[streamAt++]);
                    }
                } catch (Exception bad) {
                    throw new IOException("The encrypted ZIP could not be decrypted");
                }
                System.arraycopy(all, 0, plainBuf, 0, process);
                plainAt = 0;
                plainLength = process;
            }
            return plainLength;
        }

        @Override
        public int read() throws IOException {
            if (fill() < 0) {
                return -1;
            }
            int value = plainBuf[plainAt++] & 0xFF;
            plainLength--;
            return value;
        }

        @Override
        public int read(byte[] target, int offset, int count) throws IOException {
            if (count == 0) {
                return 0;
            }
            if (fill() < 0) {
                return -1;
            }
            int take = Math.min(count, plainLength);
            System.arraycopy(plainBuf, plainAt, target, offset, take);
            plainAt += take;
            plainLength -= take;
            return take;
        }

        @Override
        public void close() throws IOException {
            raw.close();
        }
    }
}
