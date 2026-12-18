package mclauncher.vault;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Token de GitHub de <b>solo lectura</b> con el que leen los jugadores (sin cuenta), por ejemplo si el repositorio es
 * privado. Va dentro del ejecutable, en {@code /mclauncher/reader.token}: no está en el código ni en el repositorio
 * ({@code .gitignore}). Solo debe poder leer ({@code Contents: Read-only}) ese repositorio: quien lo saque del
 * ejecutable no puede cambiar nada. Sin ese archivo se lee sin token (repositorio público).
 *
 * <p>Para pruebas, {@code -Dlauncher.readerToken=<archivo>} usa otro archivo.
 */
public final class ReaderToken {
    private static volatile String loaded;
    private static volatile boolean done;

    private ReaderToken() {}

    /** El token de lectura, o null si este launcher no lleva ninguno. */
    public static String get() {
        if (done) return loaded;
        synchronized (ReaderToken.class) {
            if (done) return loaded;
            String text = null;
            try {
                String override = System.getProperty("launcher.readerToken");
                if (override != null && !override.isBlank()) {
                    text = Files.readString(Path.of(override), StandardCharsets.UTF_8);
                } else {
                    try (InputStream in = ReaderToken.class.getResourceAsStream("/mclauncher/reader.token")) {
                        if (in != null) text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                    }
                }
            } catch (Exception e) {
                text = null;
            }
            String t = text == null ? "" : text.replace("\uFEFF", "").strip(); // sin la marca BOM del Bloc de notas
            // Solo la primera línea y solo caracteres de token (sin espacios ni saltos que se colaran al pegar).
            int nl = t.indexOf('\n');
            if (nl >= 0) t = t.substring(0, nl).strip();
            loaded = t.matches("[A-Za-z0-9_]{20,255}") ? t : null;
            done = true;
            return loaded;
        }
    }

    /** true si este launcher lleva token de lectura. */
    public static boolean present() { return get() != null; }
}
