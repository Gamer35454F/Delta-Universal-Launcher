package mclauncher.vault;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.PSource;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.spec.MGF1ParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Criptografía de la bóveda: AES-256-GCM para el contenido, PBKDF2-SHA256 para las contraseñas y RSA-OAEP
 * (3072 bits) para entregar la clave del contenido a cada jugador sin conocer su contraseña.
 * Todo con las clases estándar de Java.
 */
public final class VaultCrypto {
    private VaultCrypto() {}

    public static final int PBKDF2_ITERATIONS = 310_000;
    private static final SecureRandom RANDOM = new SecureRandom();

    public static byte[] random(int n) {
        byte[] b = new byte[n];
        RANDOM.nextBytes(b);
        return b;
    }

    /** Cifra con AES-256-GCM. Resultado: IV (12 bytes) + texto cifrado + etiqueta. {@code aad} ata el dato a su uso. */
    public static byte[] encrypt(byte[] key, byte[] plain, String aad) throws GeneralSecurityException {
        byte[] iv = random(12);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
        if (aad != null) c.updateAAD(aad.getBytes(StandardCharsets.UTF_8));
        byte[] ct = c.doFinal(plain);
        byte[] out = new byte[12 + ct.length];
        System.arraycopy(iv, 0, out, 0, 12);
        System.arraycopy(ct, 0, out, 12, ct.length);
        return out;
    }

    /** Descifra lo de {@link #encrypt}. Falla si la clave no es la correcta o si alguien modificó el dato. */
    public static byte[] decrypt(byte[] key, byte[] blob, String aad) throws GeneralSecurityException {
        if (blob == null || blob.length < 12 + 16) throw new GeneralSecurityException("Dato cifrado incompleto");
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, blob, 0, 12));
        if (aad != null) c.updateAAD(aad.getBytes(StandardCharsets.UTF_8));
        return c.doFinal(blob, 12, blob.length - 12);
    }

    /** Clave derivada de una contraseña (lenta a propósito: frena los intentos de adivinarla). */
    public static byte[] passwordKey(char[] password, byte[] salt, int iterations) throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(password, salt, iterations, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } finally {
            spec.clearPassword();
        }
    }

    public static byte[] hmac(byte[] key, String data) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
    }

    public static String hmacHex(byte[] key, String data, int bytes) throws GeneralSecurityException {
        return HexFormat.of().formatHex(Arrays.copyOf(hmac(key, data), bytes));
    }

    public static KeyPair newKeyPair() throws GeneralSecurityException {
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(3072, RANDOM);
        return g.generateKeyPair();
    }

    private static Cipher oaep(int mode, java.security.Key key) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("RSA/ECB/OAEPPadding");
        c.init(mode, key, new OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT));
        return c;
    }

    public static byte[] wrap(PublicKey pub, byte[] secret) throws GeneralSecurityException {
        return oaep(Cipher.ENCRYPT_MODE, pub).doFinal(secret);
    }

    public static byte[] unwrap(PrivateKey priv, byte[] wrapped) throws GeneralSecurityException {
        return oaep(Cipher.DECRYPT_MODE, priv).doFinal(wrapped);
    }

    public static PublicKey publicKey(byte[] x509) throws GeneralSecurityException {
        return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(x509));
    }

    public static PrivateKey privateKey(byte[] pkcs8) throws GeneralSecurityException {
        return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(pkcs8));
    }

    public static String b64(byte[] b) { return Base64.getEncoder().encodeToString(b); }

    public static byte[] unb64(String s) { return s == null ? new byte[0] : Base64.getDecoder().decode(s); }
}
