package com.everythingmoe.app;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;

/**
 * Builds a fresh TLS key and self-signed certificate for each Wi-Fi transfer session.
 * Nothing is read from the APK, so no copy of the app can impersonate the server.
 */
final class SessionCert {

    private static final String KEY_ALIAS = "wifi-share";
    private static final int KEY_BITS = 2048;

    private SessionCert() {
    }

    /** A TLS server context whose certificate carries the Wi-Fi address as its SAN. */
    static SSLContext context(String ip) throws Exception {
        KeyPair keys = newKeyPair();
        X509Certificate cert = certificate(ip, keys);
        char[] pass = randomPassword();
        KeyStore store = KeyStore.getInstance("PKCS12");
        store.load(null, null);
        store.setKeyEntry(KEY_ALIAS, (PrivateKey) keys.getPrivate(), pass,
                new Certificate[]{cert});
        KeyManagerFactory managers = KeyManagerFactory.getInstance(
                KeyManagerFactory.getDefaultAlgorithm());
        managers.init(store, pass);
        java.util.Arrays.fill(pass, '\0');
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(managers.getKeyManagers(), null, new SecureRandom());
        return context;
    }

    static KeyPair newKeyPair() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(KEY_BITS, new SecureRandom());
        return generator.generateKeyPair();
    }

    /** The DER certificate for the keys, parsed so callers can pass it to a KeyStore. */
    static X509Certificate certificate(String ip, KeyPair keys) throws Exception {
        SecureRandom random = new SecureRandom();
        byte[] algorithm = seq(oid(1, 2, 840, 113549, 1, 1, 11), der(0x05, new byte[0]));
        byte[] name = seq(set(seq(oid(2, 5, 4, 3), utf8("EverythingMoe Wi-Fi"))));
        long now = System.currentTimeMillis();
        byte[] validity = seq(time(new Date(now - 60L * 60L * 1000L)),
                time(new Date(now + 24L * 60L * 60L * 1000L)));
        byte[] serial = integer(new BigInteger(120, random).add(BigInteger.ONE));

        byte[] basic = seq();
        byte[] keyUsage = der(0x03, new byte[]{0x05, (byte) 0xA0});
        byte[] serverAuth = seq(oid(1, 3, 6, 1, 5, 5, 7, 3, 1));
        byte[] sanAddress = der(0x87, java.net.InetAddress.getByName(ip).getAddress());
        byte[] san = seq(sanAddress);
        byte[] extensions = seq(
                extension(new int[]{2, 5, 29, 19}, true, basic),
                extension(new int[]{2, 5, 29, 15}, true, keyUsage),
                extension(new int[]{2, 5, 29, 37}, false, serverAuth),
                extension(new int[]{2, 5, 29, 17}, false, san));

        byte[] tbs = seq(
                explicit(0, integer(BigInteger.valueOf(2))),
                serial,
                algorithm,
                name,
                validity,
                name,
                keys.getPublic().getEncoded(),
                explicit(3, extensions));
        Signature signer = Signature.getInstance("SHA256withRSA");
        signer.initSign(keys.getPrivate());
        signer.update(tbs);
        byte[] signature = signer.sign();
        byte[] encoded = seq(tbs, algorithm, der(0x03, cat(new byte[]{0}, signature)));
        CertificateFactory factory = CertificateFactory.getInstance("X.509");
        return (X509Certificate) factory.generateCertificate(new ByteArrayInputStream(encoded));
    }

    private static byte[] extension(int[] oid, boolean critical, byte[] value) {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        byte[] name = oid(oid);
        body.write(name, 0, name.length);
        if (critical) {
            byte[] flag = der(0x01, new byte[]{(byte) 0xFF});
            body.write(flag, 0, flag.length);
        }
        byte[] wrapped = der(0x04, value);
        body.write(wrapped, 0, wrapped.length);
        return seq(body.toByteArray());
    }

    private static byte[] time(Date when) {
        Calendar calendar = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US);
        calendar.setTime(when);
        int year = calendar.get(Calendar.YEAR);
        SimpleDateFormat format = new SimpleDateFormat(
                year >= 2050 ? "yyyyMMddHHmmss'Z'" : "yyMMddHHmmss'Z'", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        return der(year >= 2050 ? 0x18 : 0x17, format.format(when).getBytes(StandardCharsets.US_ASCII));
    }

    private static char[] randomPassword() {
        String alphabet = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
        SecureRandom random = new SecureRandom();
        char[] pass = new char[24];
        for (int i = 0; i < pass.length; i++) {
            pass[i] = alphabet.charAt(random.nextInt(alphabet.length()));
        }
        return pass;
    }

    private static byte[] integer(BigInteger value) {
        return der(0x02, value.toByteArray());
    }

    private static byte[] oid(int... arcs) {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(arcs[0] * 40 + arcs[1]);
        for (int i = 2; i < arcs.length; i++) {
            int value = arcs[i];
            int[] parts = new int[6];
            int count = 0;
            do {
                parts[count++] = value & 0x7F;
                value >>>= 7;
            } while (value > 0);
            for (int j = count - 1; j >= 0; j--) {
                body.write(parts[j] | (j > 0 ? 0x80 : 0));
            }
        }
        return der(0x06, body.toByteArray());
    }

    private static byte[] utf8(String text) {
        return der(0x0C, text.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] explicit(int tagNumber, byte[] content) {
        return der(0xA0 | tagNumber, content);
    }

    private static byte[] seq(byte[]... parts) {
        return der(0x30, cat(parts));
    }

    private static byte[] set(byte[]... parts) {
        return der(0x31, cat(parts));
    }

    private static byte[] der(int tag, byte[] content) {
        byte[] length = length(content.length);
        byte[] out = new byte[1 + length.length + content.length];
        out[0] = (byte) tag;
        System.arraycopy(length, 0, out, 1, length.length);
        System.arraycopy(content, 0, out, 1 + length.length, content.length);
        return out;
    }

    private static byte[] length(int value) {
        if (value < 128) {
            return new byte[]{(byte) value};
        }
        int size = 0;
        for (int left = value; left > 0; left >>>= 8) {
            size++;
        }
        byte[] out = new byte[size + 1];
        out[0] = (byte) (0x80 | size);
        for (int i = size; i > 0; i--) {
            out[i] = (byte) (value & 0xFF);
            value >>>= 8;
        }
        return out;
    }

    private static byte[] cat(byte[]... parts) {
        int total = 0;
        for (byte[] part : parts) {
            total += part.length;
        }
        byte[] out = new byte[total];
        int at = 0;
        for (byte[] part : parts) {
            System.arraycopy(part, 0, out, at, part.length);
            at += part.length;
        }
        return out;
    }
}
