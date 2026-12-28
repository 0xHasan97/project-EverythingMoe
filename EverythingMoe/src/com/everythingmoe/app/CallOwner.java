package com.everythingmoe.app;

import android.security.keystore.KeyProperties;
import android.security.keystore.KeyProtection;
import android.util.Base64;

import java.io.InputStream;
import java.security.KeyFactory;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;

/**
 * The creator badge from the Air app: the owner imports a private key once, and a
 * connected phone can prove who it is by signing the shared session id. The public
 * half is the same key Air uses, so Air and EverythingMoe recognise each other.
 */
final class CallOwner {

    private static final String PUB =
            "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEwt8Pib9kOaPhw569nttNaBNUuhsJmYiHRrej0tPYqIg4"
            + "XqIHbyFtfdntLp+KfQLB8RF2eYd41ap3nHClC4Fnqw==";

    private CallOwner() {
    }

    private static KeyStore store() throws Exception {
        KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
        keyStore.load(null);
        return keyStore;
    }

    static void load(InputStream input, char[] password) throws Exception {
        KeyStore source = KeyStore.getInstance("PKCS12");
        source.load(input, password);
        KeyStore.PrivateKeyEntry entry =
                (KeyStore.PrivateKeyEntry) source.getEntry("owner", new KeyStore.PasswordProtection(password));
        if (entry == null) {
            throw new IllegalStateException("No owner key in the file");
        }
        store().setEntry("owner", entry,
                new KeyProtection.Builder(KeyProperties.PURPOSE_SIGN)
                        .setDigests(KeyProperties.DIGEST_SHA256).build());
    }

    static byte[] prove(byte[] data) {
        try {
            PrivateKey key = (PrivateKey) store().getKey("owner", null);
            if (key == null) {
                return null;
            }
            Signature signature = Signature.getInstance("SHA256withECDSA");
            signature.initSign(key);
            signature.update(data);
            return signature.sign();
        } catch (Exception e) {
            return null;
        }
    }

    static boolean check(byte[] data, byte[] signature) {
        try {
            Signature verifier = Signature.getInstance("SHA256withECDSA");
            verifier.initVerify(KeyFactory.getInstance("EC").generatePublic(
                    new X509EncodedKeySpec(Base64.decode(PUB, Base64.DEFAULT))));
            verifier.update(data);
            return verifier.verify(signature);
        } catch (Exception e) {
            return false;
        }
    }
}
