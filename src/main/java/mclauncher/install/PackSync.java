package mclauncher.install;

import mclauncher.db.InstanceRepository;
import mclauncher.db.VaultRepository;
import mclauncher.model.Instance;
import mclauncher.model.PackFile;
import mclauncher.util.Downloads;
import mclauncher.util.Hashing;
import mclauncher.util.Json;
import mclauncher.util.ProgressListener;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Deja la carpeta del jugador igual que el pack: copia/descarga lo que falte o cambió,
 * y mueve a .launcher/backup lo que sobra (nunca borra archivos del jugador).
 */
public final class PackSync {
    /** Registro de lo que el launcher colocó en la carpeta. */
    static class Manifest {
        String instanceId;
        int packVersion;
        List<String> files = new ArrayList<>();
        /** Mods ocultos (ModDisguise), por ruta: de qué original vienen y la huella del archivo ya cambiado. */
        java.util.Map<String, Disguised> disguised = new java.util.HashMap<>();
        /** Versión de ModDisguise con la que se instaló. Las anteriores piden «Reparar» para volver a ocultar. */
        int disguiseVersion;
    }

    static class Disguised {
        String from;
        String sha1;

        Disguised() {}

        Disguised(String from, String sha1) {
            this.from = from;
            this.sha1 = sha1;
        }
    }

    private PackSync() {}

    public static Path metaDir(Path gameDir) { return gameDir.resolve(".launcher"); }

    /**
     * true si en esa carpeta está instalada esta instancia en su versión actual del pack.
     * Detecta cuando otra instancia usó la misma carpeta después.
     */
    public static boolean isCurrent(Path gameDir, Instance inst) {
        try {
            Path f = metaDir(gameDir).resolve("installed.json");
            if (!Files.isRegularFile(f)) return false;
            Manifest m = Json.read(f, Manifest.class);
            if (m == null || !inst.id.equals(m.instanceId) || m.packVersion < inst.packVersion) return false;
            // Instalada antes de ocultar los mods: hay que reparar para ocultarlos.
            return m.disguiseVersion >= ModDisguise.VERSION || inst.files.stream().noneMatch(ModDisguise::applies);
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    public static void sync(Instance inst, Path gameDir, InstanceRepository repo, ProgressListener l) throws IOException {
        Path base = gameDir.toAbsolutePath().normalize();
        if (base.getParent() == null) throw new IOException("No se puede instalar en la raíz de un disco: " + base);
        // Restos del modo anterior (mods solo durante la partida): se retiran antes de instalar.
        if (StreamSession.read(base) != null) {
            if (GameProcesses.running(base)) throw new IOException("Minecraft está abierto con esta carpeta. Ciérralo primero.");
            StreamSession.end(base, l);
        }
        Path manifestFile = metaDir(base).resolve("installed.json");
        Manifest previous = Files.isRegularFile(manifestFile) ? Json.read(manifestFile, Manifest.class) : new Manifest();
        if (previous == null || previous.files == null) previous = new Manifest();
        Set<String> previousKeys = new HashSet<>();
        for (String p : previous.files) previousKeys.add(key(p));

        Path backup = metaDir(base).resolve("backup")
                .resolve(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")));
        int[] backedUp = {0};

        l.status("Comprobando archivos de la instancia...");
        Set<String> packKeys = new HashSet<>();
        List<String> packPaths = new ArrayList<>();
        List<Downloads.Task> downloads = new ArrayList<>();
        List<PackFile> copies = new ArrayList<>();
        int unchanged = 0;
        // Ocultados con una versión anterior de ModDisguise: se vuelven a poner desde el original.
        java.util.Map<String, Disguised> wasHidden = previous.disguised == null || previous.disguiseVersion < ModDisguise.COMPATIBLE
                ? java.util.Map.of() : previous.disguised;
        // Ocultados con una versión compatible: solo se rehacen los que ahora se tratan distinto (p. ej. FancyMenu).
        boolean recheck = previous.disguiseVersion < ModDisguise.CONTENT;
        java.util.Map<String, Disguised> hidden = new java.util.HashMap<>();
        List<PackFile> toHide = new ArrayList<>();
        // Los mods y packs se preparan aquí y pasan a su carpeta ya encriptados: el original nunca se ve en mods/.
        Path staging = metaDir(base).resolve("preparando");
        deleteStaging(staging);
        java.util.Map<PackFile, Path> staged = new java.util.HashMap<>();
        // Mods instalados con su nombre original por una versión anterior: los ya encriptados solo cambian de nombre.
        java.util.Map<Path, Path> renames = new java.util.LinkedHashMap<>();
        java.util.Map<PackFile, Path> plain = new java.util.HashMap<>();

        for (PackFile f : inst.files) {
            String original = PackFile.normalizePath(f.path);
            if (original == null) throw new IOException("Ruta no válida en la instancia: " + f.path);
            boolean hide = !f.onlyIfMissing && f.sha1 != null && ModDisguise.applies(f);
            String rel = hide ? ModDisguise.installedPath(f) : original;
            Path target = base.resolve(rel).normalize();
            if (!target.startsWith(base) || target.startsWith(metaDir(base)))
                throw new IOException("Ruta no permitida: " + f.path);
            packKeys.add(key(rel));
            packPaths.add(rel);

            Path named = base.resolve(original).normalize();
            if (!named.equals(target) && Files.isRegularFile(named)) {
                boolean ours = previousKeys.contains(key(original));
                Disguised was = ours ? wasHidden.get(key(original)) : null;
                if (!Files.exists(target)) {
                    if (was != null && f.sha1.equalsIgnoreCase(was.from) && was.sha1 != null && Hashing.matches(named, was.sha1)
                            && !(recheck && ModDisguise.needsRedo(named))) {
                        renames.put(named, target);
                        hidden.put(key(rel), was);
                        unchanged++;
                        continue;
                    }
                    if (Hashing.matches(named, f.sha1)) {
                        plain.put(f, named); // es el original: se encripta sin volver a descargarlo
                        toHide.add(f);
                        unchanged++;
                        continue;
                    }
                }
                // Versión vieja, o repetido: con los dos a la vez el juego vería el mod dos veces.
                if (ours) Files.deleteIfExists(named);
                else moveToBackup(base, named, backup, backedUp);
            }

            if (Files.exists(target)) {
                if (f.onlyIfMissing) {
                    unchanged++;
                    continue;
                }
                Disguised was = wasHidden.get(key(rel));
                if (hide && was != null && f.sha1.equalsIgnoreCase(was.from) && was.sha1 != null && Hashing.matches(target, was.sha1)
                        && !(recheck && ModDisguise.needsRedo(target))) {
                    hidden.put(key(rel), was); // ya estaba oculto y es la misma versión
                    unchanged++;
                    continue;
                }
                if (f.sha1 != null && Hashing.matches(target, f.sha1)) {
                    if (hide) toHide.add(f); // instalado antes de ocultarse: se oculta ahora
                    unchanged++;
                    continue;
                }
                // Archivo del jugador que el launcher no puso: se guarda copia antes de sobrescribir.
                if (!previousKeys.contains(key(rel))) moveToBackup(base, target, backup, backedUp);
                else Files.deleteIfExists(target);
            }
            if (hide) staged.put(f, staging.resolve(java.util.UUID.randomUUID() + ".tmp"));
            if (f.source == PackFile.Source.LOCAL) copies.add(f);
            else {
                downloads.add(new Downloads.Task(f.url, hide ? staged.get(f) : target, f.sha1, f.size, true));
                if (hide) toHide.add(f);
            }
        }

        // Lo que se va colocando se anota al momento: si la instalación se corta, la próxima vez sigue desde ahí.
        Manifest partial = new Manifest();
        partial.instanceId = inst.id;
        partial.packVersion = -1; // a medias: sigue pidiendo instalar
        partial.files = new ArrayList<>(previous.files);
        partial.disguised = new java.util.HashMap<>(wasHidden);
        partial.disguised.putAll(hidden);
        partial.disguiseVersion = wasHidden.isEmpty() ? ModDisguise.VERSION : previous.disguiseVersion;
        if (!renames.isEmpty()) {
            // Se anotan los nombres nuevos antes de cambiarlos, por si se corta a mitad.
            for (Path p : renames.values()) partial.files.add(base.relativize(p).toString().replace('\\', '/'));
            Json.write(manifestFile, partial);
            for (var r : renames.entrySet()) Files.move(r.getKey(), r.getValue());
        }

        try {
            int i = 0;
            if (!copies.isEmpty()) l.status("Descargando archivos (0/" + copies.size() + ")...");
            for (PackFile f : copies) {
                Path src = repo.localFile(inst, f);
                if (!Files.isRegularFile(src)) throw new IOException("Falta el archivo de la instancia en el almacenamiento: " + src);
                Path ready = staged.get(f);
                Path target = base.resolve(PackFile.normalizePath(f.path));
                take(src, ready != null ? ready : target);
                if (ready != null) place(f, ready, base, hidden, partial, manifestFile);
                l.status("Descargando archivos (" + ++i + "/" + copies.size() + ")...");
                l.progress(i, copies.size());
            }
            Downloads.run(downloads, "archivos de la instancia", l);

            // Los que se descargan de internet, y los que ya estaban puestos sin encriptar (instalaciones antiguas).
            if (!toHide.isEmpty()) {
                l.status("Preparando mods...");
                int h = 0;
                for (PackFile f : toHide) {
                    Path ready = staged.get(f);
                    if (ready == null) {
                        ready = staging.resolve(java.util.UUID.randomUUID() + ".tmp");
                        Files.createDirectories(staging);
                        Files.copy(plain.getOrDefault(f, base.resolve(ModDisguise.installedPath(f))), ready);
                    }
                    place(f, ready, base, hidden, partial, manifestFile);
                    Path old = plain.get(f);
                    if (old != null) {
                        if (previousKeys.contains(key(PackFile.normalizePath(f.path)))) Files.deleteIfExists(old);
                        else moveToBackup(base, old, backup, backedUp);
                    }
                    l.progress(++h, toHide.size());
                }
            }
        } finally {
            deleteStaging(staging);
        }

        // Lo que puso una versión anterior del pack y ya no está.
        int removed = 0;
        for (String old : previous.files) {
            String rel = PackFile.normalizePath(old);
            if (rel == null || packKeys.contains(key(rel))) continue;
            Path p = base.resolve(rel).normalize();
            if (p.startsWith(base) && Files.isRegularFile(p)) {
                moveToBackup(base, p, backup, backedUp);
                removed++;
            }
        }

        // Carpetas "limpias": lo que no sea del pack (p. ej. mods del jugador) va a la copia de seguridad.
        for (String folder : CleanFolders.resolve(inst, base)) {
            String relFolder = PackFile.normalizePath(folder);
            if (relFolder == null) continue;
            Path dir = base.resolve(relFolder).normalize();
            if (!dir.startsWith(base) || dir.equals(base) || !Files.isDirectory(dir)) continue;
            List<Path> extra;
            try (Stream<Path> walk = CleanFolders.looseOnly(relFolder) ? Files.list(dir) : Files.walk(dir)) {
                extra = walk.filter(Files::isRegularFile)
                        .filter(p -> !packKeys.contains(key(base.relativize(p).toString())))
                        .filter(p -> !CleanFolders.keep(base.relativize(p).toString()))
                        .toList();
            }
            for (Path p : extra) {
                moveToBackup(base, p, backup, backedUp);
                removed++;
            }
        }

        // Solo las 3 copias de seguridad más recientes.
        pruneBackups(base, 3);

        autoEnable(inst, base, l);

        Manifest m = new Manifest();
        m.instanceId = inst.id;
        m.packVersion = inst.packVersion;
        m.files = packPaths;
        m.disguised = hidden;
        m.disguiseVersion = ModDisguise.VERSION;
        Json.write(manifestFile, m);

        if (backedUp[0] > 0) l.log("Copia de seguridad de lo retirado: " + backup);
    }

    /** Encripta un archivo en la carpeta de preparación y lo pasa, ya listo, a su sitio. */
    private static void place(PackFile f, Path ready, Path base, java.util.Map<String, Disguised> hidden, Manifest partial,
                              Path manifestFile) throws IOException {
        String rel = ModDisguise.installedPath(f);
        Path target = base.resolve(rel);
        Disguised d = ModDisguise.hide(ready, f) ? new Disguised(f.sha1.toLowerCase(Locale.ROOT), Hashing.sha1(ready)) : null;
        if (d != null) {
            hidden.put(key(rel), d);
            partial.disguised.put(key(rel), d);
        }
        if (partial.files.stream().noneMatch(p -> key(p).equals(key(rel)))) partial.files.add(rel);
        // Se anota antes de moverlo: si se corta justo aquí, no se toma por un archivo del jugador.
        Json.write(manifestFile, partial);
        Files.createDirectories(target.getParent());
        Files.move(ready, target, StandardCopyOption.REPLACE_EXISTING);
    }

    /** Pasa un archivo del contenido a {@code dest}. La copia temporal descifrada no se queda en el disco. */
    private static void take(Path src, Path dest) throws IOException {
        Files.createDirectories(dest.getParent());
        boolean temp = src.startsWith(VaultRepository.tempDir());
        if (temp && mclauncher.util.OsInfo.isWindows()) Files.move(src, dest, StandardCopyOption.REPLACE_EXISTING);
        else if (temp) {
            // En Linux la copia temporal solo la puede leer su dueño, y moverla a otro disco (p. ej. uno NTFS) puede fallar
            // al copiar sus permisos: se escribe un archivo nuevo, con los permisos normales de esa carpeta.
            try (java.io.InputStream in = Files.newInputStream(src)) {
                Files.copy(in, dest, StandardCopyOption.REPLACE_EXISTING);
            }
            Files.delete(src);
        } else Files.copy(src, dest, StandardCopyOption.REPLACE_EXISTING);
    }

    private static void deleteStaging(Path staging) {
        try {
            if (Files.isDirectory(staging)) deleteTree(staging);
        } catch (IOException ignored) {
            // se borra en la próxima instalación
        }
    }

    /** Deja solo las copias de seguridad más recientes (con todas las carpetas limpias se crea una por partida). */
    static void pruneBackups(Path base, int keep) {
        Path dir = metaDir(base).resolve("backup");
        if (!Files.isDirectory(dir)) return;
        try (Stream<Path> s = Files.list(dir)) {
            List<Path> all = s.filter(Files::isDirectory).sorted().toList();
            for (int i = 0; i < all.size() - keep; i++) deleteTree(all.get(i));
        } catch (IOException ignored) {
        }
    }

    private static void deleteTree(Path p) throws IOException {
        try (Stream<Path> w = Files.walk(p)) {
            for (Path x : w.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(x);
        }
    }

    /**
     * Resource packs marcados "Se activa solo": se agregan a resourcePacks de options.txt.
     * Shader marcado: se pone en config/iris.properties.
     */
    public static void autoEnable(Instance inst, Path base, ProgressListener l) throws IOException {
        autoEnable(inst, base, l, PackFile::fileName);
    }

    /** Packs y shader que se activaron. */
    public record Enabled(List<String> packs, String shader) {}

    /** @param nameOf nombre con el que está el archivo en la carpeta, o null para no activarlo */
    public static Enabled autoEnable(Instance inst, Path base, ProgressListener l,
                                     java.util.function.Function<PackFile, String> nameOf) throws IOException {
        List<String> packs = new ArrayList<>();
        String shader = null;
        for (PackFile f : inst.files) {
            if (!f.autoEnable) continue;
            String name = nameOf.apply(f);
            if (name == null) continue;
            if (f.category() == PackFile.Category.RESOURCEPACKS && f.path.indexOf('/') == "resourcepacks".length()
                    && f.path.lastIndexOf('/') == f.path.indexOf('/')) {
                packs.add("file/" + name);
            } else if (f.category() == PackFile.Category.SHADERS && shader == null) {
                shader = name;
            }
        }
        if (!packs.isEmpty()) {
            Path options = base.resolve("options.txt");
            List<String> lines = Files.isRegularFile(options)
                    ? new ArrayList<>(Files.readAllLines(options, java.nio.charset.StandardCharsets.UTF_8)) : new ArrayList<>();
            int idx = -1;
            for (int i = 0; i < lines.size(); i++) if (lines.get(i).startsWith("resourcePacks:")) idx = i;
            com.google.gson.JsonArray arr;
            try {
                arr = idx >= 0 ? Json.parse(lines.get(idx).substring("resourcePacks:".length())).getAsJsonArray()
                        : new com.google.gson.JsonArray();
            } catch (RuntimeException e) {
                arr = new com.google.gson.JsonArray();
            }
            if (arr.isEmpty()) arr.add("vanilla");
            boolean changed = false;
            for (String p : packs) {
                if (!arr.contains(new com.google.gson.JsonPrimitive(p))) {
                    arr.add(p);
                    changed = true;
                }
            }
            if (changed) {
                String line = "resourcePacks:" + arr;
                if (idx >= 0) lines.set(idx, line);
                else lines.add(line);
                Files.write(options, lines, java.nio.charset.StandardCharsets.UTF_8);
            }
        }
        if (shader != null) {
            Path iris = base.resolve("config").resolve("iris.properties");
            List<String> lines = Files.isRegularFile(iris)
                    ? new ArrayList<>(Files.readAllLines(iris, java.nio.charset.StandardCharsets.ISO_8859_1)) : new ArrayList<>();
            setProperty(lines, "shaderPack", shader);
            setProperty(lines, "enableShaders", "true");
            Files.createDirectories(iris.getParent());
            Files.write(iris, lines, java.nio.charset.StandardCharsets.ISO_8859_1);
        }
        return new Enabled(packs, shader);
    }

    /** Quita de options.txt los packs de una sesión y apaga su shader si sigue elegido. */
    public static void disable(Path base, List<String> packs, String shader) throws IOException {
        Path options = base.resolve("options.txt");
        if (packs != null && !packs.isEmpty() && Files.isRegularFile(options)) {
            List<String> lines = new ArrayList<>(Files.readAllLines(options, java.nio.charset.StandardCharsets.UTF_8));
            boolean changed = false;
            for (int i = 0; i < lines.size(); i++) {
                for (String key : new String[]{"resourcePacks:", "incompatibleResourcePacks:"}) {
                    if (!lines.get(i).startsWith(key)) continue;
                    try {
                        com.google.gson.JsonArray arr = Json.parse(lines.get(i).substring(key.length())).getAsJsonArray();
                        com.google.gson.JsonArray kept = new com.google.gson.JsonArray();
                        for (var el : arr) if (!packs.contains(el.getAsString())) kept.add(el);
                        if (kept.size() != arr.size()) {
                            lines.set(i, key + kept);
                            changed = true;
                        }
                    } catch (RuntimeException ignored) {
                        // línea rara: se deja
                    }
                }
            }
            if (changed) Files.write(options, lines, java.nio.charset.StandardCharsets.UTF_8);
        }
        Path iris = base.resolve("config").resolve("iris.properties");
        if (shader != null && Files.isRegularFile(iris)) {
            List<String> lines = new ArrayList<>(Files.readAllLines(iris, java.nio.charset.StandardCharsets.ISO_8859_1));
            String current = null;
            for (String s : lines) if (s.startsWith("shaderPack=")) current = s.substring("shaderPack=".length()).replace("\\", "");
            if (shader.equals(current)) {
                setProperty(lines, "shaderPack", "");
                setProperty(lines, "enableShaders", "false");
                Files.write(iris, lines, java.nio.charset.StandardCharsets.ISO_8859_1);
            }
        }
    }

    /** Pone {@code clave:valor} en options.txt de la carpeta del juego (lo crea si no existe). */
    public static void setOption(Path gameDir, String key, String value) throws IOException {
        Path options = gameDir.resolve("options.txt");
        List<String> lines = Files.isRegularFile(options)
                ? new ArrayList<>(Files.readAllLines(options, java.nio.charset.StandardCharsets.UTF_8)) : new ArrayList<>();
        String line = key + ":" + value;
        boolean found = false;
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).startsWith(key + ":")) {
                lines.set(i, line);
                found = true;
            }
        }
        if (!found) lines.add(line);
        Files.write(options, lines, java.nio.charset.StandardCharsets.UTF_8);
    }

    private static void setProperty(List<String> lines, String key, String value) {
        String line = key + "=" + value.replace("\\", "\\\\").replace(":", "\\:").replace("=", "\\=");
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).startsWith(key + "=")) {
                lines.set(i, line);
                return;
            }
        }
        lines.add(line);
    }

    static void moveToBackup(Path base, Path file, Path backup, int[] counter) throws IOException {
        Path dest = backup.resolve(base.relativize(file)).normalize();
        Files.createDirectories(dest.getParent());
        Files.move(file, dest, StandardCopyOption.REPLACE_EXISTING);
        counter[0]++;
    }

    private static String key(String rel) {
        return rel.replace('\\', '/').toLowerCase(Locale.ROOT);
    }
}
