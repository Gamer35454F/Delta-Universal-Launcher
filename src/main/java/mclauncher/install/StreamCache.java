package mclauncher.install;

import mclauncher.AppPaths;
import mclauncher.model.PackFile;
import mclauncher.util.Hashing;
import mclauncher.util.LocalSecret;

import javax.crypto.Cipher;
import javax.crypto.CipherInputStream;
import javax.crypto.CipherOutputStream;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;

/**
 * Caché del contenido de las sesiones (mods, resource packs, shaders), cifrada con AES y con nombres sin
 * pistas. Así no hay que volver a descargar todo en cada partida, pero lo guardado no se puede usar fuera
 * del launcher ni copiar a otra PC.
 */
final class StreamCache {
    private StreamCache() {}

    static Path dir() { return AppPaths.cache().resolve("stream"); }

    static Path incoming() { return dir().resolve("incoming"); }

    /** Nombre en la caché: huella del contenido, sin extensión ni nombre original. */
    static String id(PackFile f) {
        String basis = f.sha1 != null && !f.sha1.isBlank() ? "sha1:" + f.sha1.toLowerCase()
                : f.url != null ? "url:" + f.url : "local:" + f.localFile + ":" + f.size;
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(basis.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(d, 0, 16);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    static Path file(PackFile f) { return dir().resolve(id(f)); }

    static boolean has(PackFile f) { return Files.isRegularFile(file(f)); }

    /** Cifra {@code plain} dentro de la caché y lo borra. */
    static void put(Path plain, PackFile f) throws IOException {
        Path dest = file(f);
        Files.createDirectories(dest.getParent());
        Path tmp = dest.resolveSibling(dest.getFileName() + ".tmp");
        byte[] iv = new byte[16];
        new SecureRandom().nextBytes(iv);
        try (InputStream in = Files.newInputStream(plain); OutputStream raw = Files.newOutputStream(tmp)) {
            raw.write(iv);
            try (OutputStream out = new CipherOutputStream(raw, cipher(Cipher.ENCRYPT_MODE, iv))) {
                in.transferTo(out);
            }
        }
        Files.move(tmp, dest, StandardCopyOption.REPLACE_EXISTING);
        Files.deleteIfExists(plain);
    }

    /** Descifra el archivo de la caché en {@code target}. Si no coincide con su sha1, se borra de la caché. */
    static void restore(PackFile f, Path target) throws IOException {
        Path src = file(f);
        Files.createDirectories(target.getParent());
        try (InputStream raw = Files.newInputStream(src)) {
            byte[] iv = raw.readNBytes(16);
            if (iv.length != 16) throw new IOException("Archivo de caché dañado");
            try (InputStream in = new CipherInputStream(raw, cipher(Cipher.DECRYPT_MODE, iv));
                 OutputStream out = Files.newOutputStream(target)) {
                in.transferTo(out);
            }
        }
        if (f.sha1 != null && !f.sha1.isBlank() && !f.sha1.equalsIgnoreCase(Hashing.sha1(target))) {
            Files.deleteIfExists(target);
            Files.deleteIfExists(src);
            throw new IOException("Un archivo de la caché no era correcto y se borró. Vuelve a pulsar Jugar.");
        }
    }

    private static Cipher cipher(int mode, byte[] iv) throws IOException {
        try {
            Cipher c = Cipher.getInstance("AES/CTR/NoPadding");
            c.init(mode, new SecretKeySpec(LocalSecret.streamKey(), "AES"), new IvParameterSpec(iv));
            return c;
        } catch (GeneralSecurityException e) {
            throw new IOException("No se pudo cifrar la caché: " + e.getMessage(), e);
        }
    }
}
