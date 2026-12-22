package mclauncher.util;

import com.sun.jna.Function;
import com.sun.jna.Memory;
import com.sun.jna.NativeLibrary;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import mclauncher.AppPaths;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.util.List;

/**
 * Datos protegidos con Windows (DPAPI): solo se pueden descifrar con la misma cuenta de Windows en esta PC.
 * Sirve para la clave que cifra la caché de contenido y, más adelante, para la sesión del administrador.
 *
 * <p>No es infalible: un programa que corra con tu misma cuenta de Windows también puede pedir a DPAPI que lo
 * descifre. Protege frente a copiar los archivos a otra PC o leerlos desde otra cuenta.
 */
public final class LocalSecret {
    private LocalSecret() {}

    private static final int CRYPTPROTECT_UI_FORBIDDEN = 0x1;
    private static byte[] streamKey;

    /** Estructura DATA_BLOB de Windows. */
    public static class Blob extends Structure {
        public int cbData;
        public Pointer pbData;

        public Blob() {}

        Blob(byte[] data) {
            cbData = data.length;
            if (data.length > 0) {
                Memory m = new Memory(data.length);
                m.write(0, data, 0, data.length);
                pbData = m;
            }
        }

        @Override protected List<String> getFieldOrder() { return List.of("cbData", "pbData"); }
    }

    public static boolean available() {
        return System.getProperty("os.name", "").toLowerCase().contains("win");
    }

    public static byte[] protect(byte[] data) throws IOException { return call("CryptProtectData", data); }

    public static byte[] unprotect(byte[] data) throws IOException { return call("CryptUnprotectData", data); }

    private static byte[] call(String name, byte[] data) throws IOException {
        if (!available()) throw new IOException("DPAPI solo existe en Windows");
        try {
            Function f = NativeLibrary.getInstance("crypt32").getFunction(name);
            Blob in = new Blob(data);
            in.write();
            Blob out = new Blob();
            int ok = f.invokeInt(new Object[]{in, null, null, null, null, CRYPTPROTECT_UI_FORBIDDEN, out});
            if (ok == 0) throw new IOException(name + " falló (error " + com.sun.jna.Native.getLastError() + ")");
            out.read();
            byte[] result = out.pbData.getByteArray(0, out.cbData);
            NativeLibrary.getInstance("kernel32").getFunction("LocalFree").invokePointer(new Object[]{out.pbData});
            return result;
        } catch (UnsatisfiedLinkError e) {
            throw new IOException("DPAPI no disponible: " + e.getMessage(), e);
        }
    }

    /** Clave AES de 256 bits para la caché de contenido. Se crea la primera vez y se guarda protegida con DPAPI. */
    public static synchronized byte[] streamKey() throws IOException {
        if (streamKey != null) return streamKey.clone();
        Path file = AppPaths.root().resolve("stream.key");
        if (Files.isRegularFile(file)) {
            try {
                byte[] stored = Files.readAllBytes(file);
                streamKey = available() ? unprotect(stored) : stored;
                if (streamKey.length == 32) return streamKey.clone();
            } catch (IOException e) {
                // Clave de otra cuenta o dañada: se crea otra (la caché anterior deja de servir y se vuelve a bajar).
            }
        }
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling("stream.key.tmp");
        Files.write(tmp, available() ? protect(key) : key);
        if (!available()) {
            try {
                Files.setPosixFilePermissions(tmp, java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));
            } catch (UnsupportedOperationException e) {
                // disco sin permisos de Linux
            }
        }
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        streamKey = key;
        return key.clone();
    }
}
