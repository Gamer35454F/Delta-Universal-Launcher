package mclauncher.install;

import mclauncher.AppPaths;
import mclauncher.db.InstanceRepository;
import mclauncher.model.Instance;
import mclauncher.model.PackFile;
import mclauncher.util.Downloads;
import mclauncher.util.Json;
import mclauncher.util.ProgressListener;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Contenido "en streaming": los mods, resource packs y shaders de la instancia solo están en la carpeta del juego
 * mientras se juega. Al pulsar Jugar se colocan con nombres aleatorios (distintos en cada sesión); cuando el juego
 * se cierra, el launcher los borra. Configs y demás archivos se quedan instalados como siempre.
 *
 * <p>Si el launcher se cierra o se cae con una sesión abierta, la próxima vez que se abra la termina.
 */
public final class StreamSession {
    private StreamSession() {}

    /** Carpetas cuyo contenido solo existe durante la sesión. */
    public static final List<String> STREAMED = List.of("mods", "resourcepacks", "shaderpacks");

    /** Lo que se colocó en una sesión, para poder quitarlo. */
    public static final class Record {
        public String instanceId;
        public String instanceName;
        public String gameDir;
        public List<String> files = new ArrayList<>();
        public List<String> packs = new ArrayList<>();
        public String shader;
        public long startedAt;
    }

    private static final class Registry {
        List<String> gameDirs = new ArrayList<>();
    }

    public static boolean isStreamed(String rel) {
        if (rel == null) return false;
        String r = rel.replace('\\', '/');
        int slash = r.indexOf('/');
        return slash > 0 && slash < r.length() - 1 && STREAMED.contains(r.substring(0, slash).toLowerCase(Locale.ROOT));
    }

    public static Path recordFile(Path gameDir) { return PackSync.metaDir(gameDir).resolve("session.json"); }

    public static Record read(Path gameDir) {
        Path f = recordFile(gameDir.toAbsolutePath().normalize());
        if (!Files.isRegularFile(f)) return null;
        try {
            Record r = Json.read(f, Record.class);
            if (r != null && r.files == null) r.files = new ArrayList<>();
            if (r != null && r.packs == null) r.packs = new ArrayList<>();
            return r;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** Carpetas con una sesión abierta (incluidas las que quedaron de un cierre inesperado). */
    public static synchronized List<Path> registered() {
        List<Path> out = new ArrayList<>();
        for (String s : loadRegistry().gameDirs) out.add(Path.of(s));
        return out;
    }

    /**
     * Coloca el contenido de la sesión. La instancia ya debe estar instalada (configs, perfil).
     */
    public static Record start(Instance inst, Path gameDir, InstanceRepository repo, ProgressListener l) throws IOException {
        Path base = gameDir.toAbsolutePath().normalize();
        if (base.getParent() == null) throw new IOException("No se puede usar la raíz de un disco: " + base);
        if (read(base) != null) {
            if (GameProcesses.running(base)) throw new IOException("Minecraft sigue abierto con esta carpeta. Ciérralo primero.");
            end(base, l);
        }

        // Nombres nuevos para cada sesión: mods/3f9a...e1.jar, resourcepacks/b07c...44.zip
        SecureRandom random = new SecureRandom();
        Map<String, String> tops = new HashMap<>();
        Map<PackFile, String> targets = new java.util.LinkedHashMap<>();
        for (PackFile f : inst.files) {
            String rel = PackFile.normalizePath(f.path);
            if (rel == null || !isStreamed(rel)) continue;
            String[] parts = rel.split("/");
            String key = parts[0].toLowerCase(Locale.ROOT) + "/" + parts[1].toLowerCase(Locale.ROOT);
            String obf = tops.computeIfAbsent(key, k -> {
                byte[] b = new byte[10];
                random.nextBytes(b);
                String ext = parts.length == 2 && parts[1].contains(".") ? parts[1].substring(parts[1].lastIndexOf('.')) : "";
                return HexFormat.of().formatHex(b) + ext.toLowerCase(Locale.ROOT);
            });
            StringBuilder t = new StringBuilder(parts[0]).append('/').append(obf);
            for (int i = 2; i < parts.length; i++) t.append('/').append(parts[i]);
            Path target = base.resolve(t.toString()).normalize();
            if (!target.startsWith(base)) throw new IOException("Ruta no permitida: " + f.path);
            targets.put(f, t.toString());
        }

        Record r = new Record();
        r.instanceId = inst.id;
        r.instanceName = inst.name;
        r.gameDir = base.toString();
        r.startedAt = System.currentTimeMillis();
        r.files.addAll(targets.values());
        // Se registra antes de copiar: si algo falla a mitad, se limpia igual.
        writeRecord(base, r);
        register(base);

        // Antes de cada partida: los archivos del pack como deben estar y, en las carpetas limpias,
        // fuera lo que no sea del pack (configs cambiadas, archivos añadidos...).
        PackSync.sync(inst, base, repo, l);
        // "Carpetas limpias": lo que el jugador tenga en mods/ etc. se aparta durante la partida.
        moveOutStrays(inst, base, l);
        PackSync.pruneBackups(base, 3);

        // Descarga a la caché cifrada lo que falte.
        List<Downloads.Task> downloads = new ArrayList<>();
        List<PackFile> fetched = new ArrayList<>();
        Files.createDirectories(StreamCache.incoming());
        for (PackFile f : targets.keySet()) {
            if (f.source == PackFile.Source.LOCAL || StreamCache.has(f)) continue;
            downloads.add(new Downloads.Task(f.url, StreamCache.incoming().resolve(StreamCache.id(f)), f.sha1, f.size, true));
            fetched.add(f);
        }
        if (!downloads.isEmpty()) {
            l.status("Descargando contenido de la sesión...");
            Downloads.run(downloads, "contenido de la sesión", l);
            for (PackFile f : fetched) StreamCache.put(StreamCache.incoming().resolve(StreamCache.id(f)), f);
        }

        l.status("Preparando la sesión...");
        int i = 0;
        for (Map.Entry<PackFile, String> e : targets.entrySet()) {
            PackFile f = e.getKey();
            Path target = base.resolve(e.getValue());
            Files.createDirectories(target.getParent());
            if (f.source == PackFile.Source.LOCAL) {
                Path src = repo.localFile(inst, f);
                if (!Files.isRegularFile(src)) throw new IOException("Falta un archivo de la instancia en el almacenamiento.");
                Files.copy(src, target, StandardCopyOption.REPLACE_EXISTING);
            } else {
                StreamCache.restore(f, target);
            }
            l.progress(++i, targets.size());
        }

        // Activar resource packs y shader con sus nombres de esta sesión.
        r.packs.clear();
        PackSync.Enabled on = PackSync.autoEnable(inst, base, l, f -> {
            String t = targets.get(f);
            if (t == null) return null;
            String[] p = t.split("/");
            return p.length >= 2 ? p[1] : null;
        });
        r.packs.addAll(on.packs());
        r.shader = on.shader();
        writeRecord(base, r);
        l.log("Sesión preparada: " + targets.size() + " archivos con nombres ocultos en " + base);
        return r;
    }

    /**
     * Termina la sesión: borra los archivos que se colocaron y desactiva sus packs.
     * @return cuántos archivos se borraron; si alguno no se pudo borrar, la sesión sigue registrada
     */
    public static int end(Path gameDir, ProgressListener l) throws IOException {
        Path base = gameDir.toAbsolutePath().normalize();
        Record r = read(base);
        if (r == null) {
            unregister(base);
            return 0;
        }
        int deleted = 0;
        List<String> left = new ArrayList<>();
        Set<Path> dirs = new LinkedHashSet<>();
        for (String rel : r.files) {
            Path p = base.resolve(rel).normalize();
            if (!p.startsWith(base) || !isStreamed(base.relativize(p).toString().replace('\\', '/'))) continue;
            try {
                if (Files.deleteIfExists(p)) deleted++;
                for (Path d = p.getParent(); d != null && !d.equals(base) && d.getParent() != null && !d.getParent().equals(base); d = d.getParent()) {
                    dirs.add(d);
                }
            } catch (IOException e) {
                left.add(rel);
            }
        }
        // Carpetas de packs descomprimidos que quedaron vacías (de la más profunda a la menos).
        dirs.stream().sorted((a, b) -> b.getNameCount() - a.getNameCount()).forEach(d -> {
            try (Stream<Path> s = Files.list(d)) {
                if (s.findAny().isEmpty()) Files.deleteIfExists(d);
            } catch (IOException ignored) {
                // se queda
            }
        });
        try {
            PackSync.disable(base, r.packs, r.shader);
        } catch (IOException e) {
            l.log("No se pudieron desactivar los packs de la sesión: " + e.getMessage());
        }
        if (left.isEmpty()) {
            Files.deleteIfExists(recordFile(base));
            unregister(base);
            l.log("Sesión terminada: " + deleted + " archivos retirados de " + base);
        } else {
            r.files = left;
            writeRecord(base, r);
            l.log("Sesión terminada a medias: no se pudieron borrar " + left.size() + " archivos de " + base);
        }
        return deleted;
    }

    /** Aparta (a .launcher/backup) lo que haya en carpetas "limpias" de streaming antes de colocar la sesión. */
    private static void moveOutStrays(Instance inst, Path base, ProgressListener l) throws IOException {
        Path backup = PackSync.metaDir(base).resolve("backup")
                .resolve(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")));
        int[] moved = {0};
        for (String folder : CleanFolders.resolve(inst, base)) {
            String rel = PackFile.normalizePath(folder);
            if (rel == null || !STREAMED.contains(rel.toLowerCase(Locale.ROOT))) continue;
            Path dir = base.resolve(rel).normalize();
            if (!Files.isDirectory(dir)) continue;
            List<Path> extra;
            try (Stream<Path> walk = Files.walk(dir)) {
                extra = walk.filter(Files::isRegularFile).toList();
            }
            for (Path p : extra) PackSync.moveToBackup(base, p, backup, moved);
        }
        if (moved[0] > 0) l.log("Se apartaron " + moved[0] + " archivos del jugador a " + backup);
    }

    private static void writeRecord(Path base, Record r) throws IOException {
        Files.createDirectories(PackSync.metaDir(base));
        Json.write(recordFile(base), r);
    }

    private static Path registryFile() { return AppPaths.root().resolve("sessions.json"); }

    private static Registry loadRegistry() {
        try {
            Registry r = Files.isRegularFile(registryFile()) ? Json.read(registryFile(), Registry.class) : null;
            if (r == null) r = new Registry();
            if (r.gameDirs == null) r.gameDirs = new ArrayList<>();
            return r;
        } catch (IOException | RuntimeException e) {
            return new Registry();
        }
    }

    private static synchronized void register(Path base) throws IOException {
        Registry r = loadRegistry();
        if (!r.gameDirs.contains(base.toString())) r.gameDirs.add(base.toString());
        Files.createDirectories(registryFile().getParent());
        Json.write(registryFile(), r);
    }

    private static synchronized void unregister(Path base) throws IOException {
        Registry r = loadRegistry();
        if (r.gameDirs.remove(base.toString())) Json.write(registryFile(), r);
    }
}
