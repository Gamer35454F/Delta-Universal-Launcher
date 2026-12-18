package mclauncher.util;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public final class Hashing {
    private Hashing() {}

    public static String sha1(Path file) throws IOException {
        return hash(file, "SHA-1");
    }

    public static String sha512(Path file) throws IOException {
        return hash(file, "SHA-512");
    }

    /** sha1 de unos bytes en memoria. */
    public static String sha1(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** sha1 de un texto (para nombres de archivos de caché). */
    public static String sha1(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1")
                    .digest(text.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String hash(Path file, String algorithm) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            MessageDigest md = MessageDigest.getInstance(algorithm);
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** true si el archivo existe y (si se conoce) coincide el sha1. */
    public static boolean matches(Path file, String sha1) {
        if (!Files.isRegularFile(file)) return false;
        if (sha1 == null || sha1.isBlank()) return true;
        try {
            return sha1.equalsIgnoreCase(sha1(file));
        } catch (IOException e) {
            return false;
        }
    }
}
