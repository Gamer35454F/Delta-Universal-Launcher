package mclauncher.update;

import mclauncher.AppPaths;
import mclauncher.vault.GitHubStore;
import mclauncher.vault.VaultConfig;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.util.Properties;
import java.util.stream.Stream;

/**
 * Actualizaciones del launcher. El desarrollador publica en el repositorio de GitHub (carpeta updates/) un jar firmado
 * (tools/PublishUpdate.java). El launcher lo busca al abrirse y cada 5 minutos, comprueba la firma y la huella, y lo
 * guarda en %APPDATA%/.instancelauncher/update/. Se usa al volver a abrir el launcher ({@link Boot}).
 */
public final class Updater {
    public static final String REPO_DIR = "updates";

    private Updater() {}

    static Path dir() { return AppPaths.root().resolve("update"); }

    // ------------------------------------------------------------------ buscar y descargar

    /**
     * Busca una versión más nueva que la que se está ejecutando y, si la hay, la descarga y la comprueba.
     * @return la versión lista para usarse al reiniciar, o null si no hay ninguna más nueva
     */
    public static Release check(VaultConfig cfg) throws IOException {
        return check(cfg, null);
    }

    /** @param found si hay una versión nueva, se avisa antes de descargarla (en el hilo que llama) */
    public static synchronized Release check(VaultConfig cfg, java.util.function.Consumer<Release> found) throws IOException {
        if (cfg == null || !cfg.configured()) return null;
        GitHubStore store = new GitHubStore(cfg, () -> null);
        byte[] manifest = store.readRepoFile(REPO_DIR + "/latest.json");
        byte[] sig = store.readRepoFile(REPO_DIR + "/latest.sig");
        if (manifest == null || sig == null) {
            logOnce("No hay ninguna versión publicada en " + REPO_DIR + "/");
            return null;
        }
        Release r = Release.verify(manifest, sig);
        if (r.build() <= Version.BUILD) {
            logOnce("Al día: la publicada es la compilación " + r.build() + " y esta es la " + Version.BUILD);
            return null;
        }
        if (r.build() == badBuild()) return null;
        Release ready = downloaded();
        if (ready != null && ready.build() >= r.build()) return ready;

        if (found != null) found.accept(r);
        byte[] jar = store.readRepoFile(REPO_DIR + "/" + r.file());
        if (jar == null) throw new IOException("Falta " + r.file() + " en el repositorio.");
        if (!r.matches(jar)) throw new SecurityException("La actualización descargada no coincide con la publicada.");
        Path d = dir();
        Files.createDirectories(d);
        Path part = d.resolve(r.file() + ".part");
        Files.write(part, jar);
        Files.move(part, d.resolve(r.file()), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        // El manifiesto y su firma van al final: hasta entonces el arranque no ve la versión nueva.
        Files.write(d.resolve("manifest.sig"), sig);
        Files.write(d.resolve("manifest.json"), manifest);
        removeOthers(r.file());
        log("Descargada la versión " + r.version() + " (compilación " + r.build() + ")");
        return r;
    }

    /** La versión descargada y comprobada, o null. */
    public static Release downloaded() {
        try {
            Path d = dir();
            Path m = d.resolve("manifest.json"), s = d.resolve("manifest.sig");
            if (!Files.isRegularFile(m) || !Files.isRegularFile(s)) return null;
            Release r = Release.verify(Files.readAllBytes(m), Files.readAllBytes(s));
            Path jar = d.resolve(r.file());
            if (!Files.isRegularFile(jar) || !r.matches(Files.readAllBytes(jar))) return null;
            return r;
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ arranque

    /** El jar con el que arrancar, o null para usar el del .exe. */
    static Path chooseForBoot() throws IOException {
        if (Boolean.getBoolean("launcher.noUpdate")) return null;
        Path d = dir();
        if (!Files.isDirectory(d)) return null;
        Path m = d.resolve("manifest.json"), s = d.resolve("manifest.sig");
        if (!Files.isRegularFile(m) || !Files.isRegularFile(s)) return null;
        Release r;
        try {
            r = Release.verify(Files.readAllBytes(m), Files.readAllBytes(s));
        } catch (RuntimeException e) {
            log("Arranque: actualización con firma no válida, se ignora: " + e.getMessage());
            return null;
        }
        if (r.build() <= Version.BUILD) {
            // El .exe ya es igual o más nuevo: lo descargado sobra.
            removeOthers(null);
            return null;
        }
        if (r.build() == badBuild()) return null;
        Path jar = d.resolve(r.file());
        if (!Files.isRegularFile(jar) || !r.matches(Files.readAllBytes(jar))) {
            log("Arranque: el archivo de la actualización no coincide con la firma, se ignora");
            return null;
        }
        // Red de seguridad: cuántas veces se intentó sin llegar a abrir la ventana.
        Properties h = health();
        // Cada arranque suma uno; abrir la ventana principal lo deja en 0 (markHealthy).
        int starts = r.build() == intOf(h, "build") ? intOf(h, "starts") : 0;
        if (starts >= 3) {
            log("Arranque: la compilación " + r.build() + " no llegó a abrirse 3 veces: se vuelve a la del .exe");
            markBad(r.build());
            return null;
        }
        h.setProperty("build", String.valueOf(r.build()));
        h.setProperty("starts", String.valueOf(starts + 1));
        saveHealth(h);
        return jar;
    }

    /** La ventana principal se abrió: esta versión funciona. */
    public static void markHealthy() {
        try {
            Properties h = health();
            if (intOf(h, "build") == Version.BUILD) h.setProperty("starts", "0");
            saveHealth(h);
        } catch (Exception ignored) {
            // sin carpeta de datos: da igual
        }
    }

    static void markBad() {
        Release r = downloaded();
        if (r != null) markBad(r.build());
    }

    private static void markBad(int build) {
        try {
            Properties h = health();
            h.setProperty("bad", String.valueOf(build));
            saveHealth(h);
        } catch (Exception ignored) {
        }
    }

    private static int badBuild() {
        return intOf(health(), "bad");
    }

    private static Properties health() {
        Properties p = new Properties();
        Path f = dir().resolve("health.properties");
        if (Files.isRegularFile(f)) {
            try (var in = Files.newInputStream(f)) {
                p.load(in);
            } catch (IOException ignored) {
            }
        }
        return p;
    }

    private static void saveHealth(Properties p) throws IOException {
        Files.createDirectories(dir());
        try (var out = Files.newOutputStream(dir().resolve("health.properties"))) {
            p.store(out, null);
        }
    }

    private static int intOf(Properties p, String k) {
        try {
            return Integer.parseInt(p.getProperty(k, "0").trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Borra jars viejos (todos menos {@code keep}); con null, también el manifiesto. */
    private static void removeOthers(String keep) {
        try (Stream<Path> s = Files.list(dir())) {
            for (Path p : s.toList()) {
                String n = p.getFileName().toString();
                boolean jar = n.matches("launcher-\\d+\\.jar(\\.part)?");
                boolean manifest = keep == null && (n.equals("manifest.json") || n.equals("manifest.sig"));
                if ((jar && !n.equals(keep)) || manifest) {
                    try {
                        Files.deleteIfExists(p);
                    } catch (IOException ignored) {
                        // en uso (el jar con el que se arrancó): se borra la próxima vez
                    }
                }
            }
        } catch (IOException ignored) {
        }
    }

    // ------------------------------------------------------------------ reinicio

    /** El .exe con el que se abrió el launcher (null si no se abrió desde el .exe, p. ej. en desarrollo). */
    public static Path exe() {
        if (!mclauncher.util.OsInfo.isWindows()) {
            // En Linux, el programa con el que se abrió (linux/delta-launcher) se indica él mismo.
            String script = System.getProperty("launcher.exe");
            if (script == null || script.isBlank()) return null;
            Path p = Path.of(script).toAbsolutePath();
            return Files.isExecutable(p) ? p : null;
        }
        String cmd = ProcessHandle.current().info().command().orElse(null);
        if (cmd == null) return null;
        String low = cmd.toLowerCase();
        if (!low.endsWith(".exe") || low.endsWith("java.exe") || low.endsWith("javaw.exe")) return null;
        return Path.of(cmd);
    }

    /** Abre de nuevo el launcher (con la versión descargada) y cierra este. */
    public static void restart() throws IOException {
        launchAgain();
        System.exit(0);
    }

    /**
     * ¿Se puede reiniciar sin preguntar para usar esta versión? Solo una vez por versión: si al reiniciar no se llegó a
     * usar, se abre el launcher normal en vez de reiniciar sin parar.
     */
    public static boolean claimAutoRestart(Release r) {
        try {
            Properties h = health();
            if (intOf(h, "auto") == r.build()) {
                log("Al abrir: ya se reinició para la compilación " + r.build() + " y no se usó; se sigue con la " + Version.BUILD);
                return false;
            }
            h.setProperty("auto", String.valueOf(r.build()));
            // Cerrarse para actualizar no cuenta como un arranque fallido de esta versión.
            if (intOf(h, "build") == Version.BUILD) h.setProperty("starts", "0");
            saveHealth(h);
            log("Al abrir: se reinicia con la versión " + r.version() + " (compilación " + r.build() + ")");
            return true;
        } catch (IOException e) {
            return false; // sin poder anotarlo, no se arriesga a reiniciar una y otra vez
        }
    }

    /** Abre otra vez el .exe, sin cerrar este. */
    public static void launchAgain() throws IOException {
        Path exe = exe();
        if (exe == null) throw new IOException("Cierra el launcher y vuelve a abrirlo para usar la versión nueva.");
        ProcessBuilder b = new ProcessBuilder(exe.toString()).directory(exe.getParent().toFile());
        if (!mclauncher.util.OsInfo.isWindows()) b.redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD);
        b.start();
    }

    private static volatile String lastLogged;

    /** Como log, pero sin repetir la misma línea en cada búsqueda. */
    private static void logOnce(String line) {
        if (line.equals(lastLogged)) return;
        lastLogged = line;
        log(line);
    }

    public static void log(String line) {
        // Sin direcciones ni nombre del servidor (como el registro del launcher).
        if (line.toLowerCase(java.util.Locale.ROOT).contains("git")) line = mclauncher.util.Http.scrub(line);
        try {
            Files.createDirectories(dir());
            Path f = dir().resolve("update.log");
            if (Files.isRegularFile(f) && Files.size(f) > 200_000) Files.delete(f);
            Files.writeString(f, LocalDateTime.now().withNano(0) + "  " + line + System.lineSeparator(), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ignored) {
        }
    }
}
