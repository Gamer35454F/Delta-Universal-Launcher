package mclauncher.install;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import mclauncher.AppPaths;
import mclauncher.db.InstanceRepository;
import mclauncher.loader.Modrinth;
import mclauncher.model.Instance;
import mclauncher.model.PackFile;
import mclauncher.util.Json;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.jar.Manifest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Información para mostrar de mods, resource packs y shaders: se lee del propio archivo
 * (fabric.mod.json, neoforge.mods.toml, mods.toml, pack.mcmeta...) y se completa con Modrinth.
 */
public final class FileMetadata {
    private FileMetadata() {}

    public static Path iconsDir() { return AppPaths.icons().resolve("files"); }

    /**
     * Completa los archivos que aún no tienen información. Lee los archivos locales y busca en Modrinth.
     * @return true si cambió algo
     */
    public static boolean enrich(Instance inst, InstanceRepository repo, List<PackFile> files) {
        List<PackFile> pending = new ArrayList<>();
        boolean changed = false;
        for (PackFile f : files) {
            if (f.metaChecked) continue;
            if (!f.category().isList()) {
                f.metaChecked = true;
                changed = true;
                continue;
            }
            Path local = f.pendingSource != null ? f.pendingSource
                    : f.source == PackFile.Source.LOCAL ? repo.localFile(inst, f) : null;
            if (local != null && Files.isRegularFile(local)) {
                read(f, local);
                changed = true;
            }
            pending.add(f);
        }
        if (pending.isEmpty()) return changed;
        try {
            Modrinth.identify(pending);
            for (PackFile f : pending) f.metaChecked = true;
            return true;
        } catch (IOException e) {
            // sin conexión: se intentará otra vez más tarde
            return changed;
        }
    }

    /** Lee la información que trae el archivo (no usa la red). */
    public static void read(PackFile f, Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        if (!name.endsWith(".jar") && !name.endsWith(".zip")) return;
        try (ZipFile zip = new ZipFile(file.toFile(), StandardCharsets.UTF_8)) {
            switch (f.category()) {
                case MODS -> readMod(f, zip);
                case RESOURCEPACKS -> readResourcePack(f, zip);
                case SHADERS -> {
                    f.title = stripFormatting(f.displayName());
                    f.loaders = zip.getEntry("shaders/") != null || hasPrefix(zip, "shaders/") ? List.of("Iris / OptiFine") : null;
                }
                default -> { }
            }
        } catch (IOException | RuntimeException ignored) {
            // archivo dañado o sin información: se muestra el nombre del archivo
        }
    }

    // ------------------------------------------------------------------ mods

    /** Acceso a las entradas de un jar (el propio archivo o uno anidado en META-INF/jarjar). */
    private interface Entries {
        byte[] get(String name) throws IOException;
    }

    private static Entries of(ZipFile zip) {
        return name -> {
            ZipEntry e = zip.getEntry(name);
            if (e == null || e.isDirectory() || e.getSize() > 8_000_000) return null;
            try (InputStream in = zip.getInputStream(e)) {
                return in.readAllBytes();
            }
        };
    }

    private static void readMod(PackFile f, ZipFile zip) throws IOException {
        if (readMod(f, of(zip))) return;
        // Jar-in-jar (p. ej. "standalone"): se lee el primer jar anidado que tenga información.
        List<? extends ZipEntry> nested = zip.stream()
                .filter(e -> !e.isDirectory() && e.getName().endsWith(".jar")
                        && (e.getName().startsWith("META-INF/jarjar/") || e.getName().startsWith("META-INF/jars/")))
                .toList();
        for (ZipEntry e : nested) {
            if (e.getSize() > 64_000_000) continue;
            java.util.Map<String, byte[]> entries = new java.util.HashMap<>();
            try (java.util.zip.ZipInputStream in = new java.util.zip.ZipInputStream(zip.getInputStream(e))) {
                ZipEntry n;
                while ((n = in.getNextEntry()) != null) {
                    String name = n.getName();
                    boolean wanted = name.equals("fabric.mod.json") || name.equals("quilt.mod.json")
                            || name.equals("META-INF/neoforge.mods.toml") || name.equals("META-INF/mods.toml")
                            || name.equals("META-INF/MANIFEST.MF") || (!name.contains("/") && name.endsWith(".png"))
                            || (name.startsWith("assets/") && name.endsWith("icon.png"));
                    if (wanted) entries.put(name, in.readNBytes(8_000_000));
                }
            }
            if (readMod(f, entries::get)) return;
        }
    }

    /** @return true si encontró la información del mod */
    private static boolean readMod(PackFile f, Entries zip) throws IOException {
        byte[] fabric = zip.get("fabric.mod.json");
        byte[] quilt = fabric == null ? zip.get("quilt.mod.json") : null;
        byte[] neo = zip.get("META-INF/neoforge.mods.toml");
        byte[] forge = neo == null ? zip.get("META-INF/mods.toml") : null;
        if (fabric != null) {
            JsonObject o = Json.parse(text(fabric)).getAsJsonObject();
            f.modId = Json.str(o, "id");
            f.version = Json.str(o, "version");
            f.title = Json.str(o, "name");
            f.description = Json.str(o, "description");
            f.author = people(o.get("authors"));
            f.loaders = List.of("Fabric");
            saveIcon(f, zip, iconPath(o.get("icon")));
        } else if (quilt != null) {
            JsonObject ql = Json.obj(Json.parse(text(quilt)).getAsJsonObject(), "quilt_loader");
            JsonObject meta = Json.obj(ql, "metadata");
            f.modId = Json.str(ql, "id");
            f.version = Json.str(ql, "version");
            f.title = Json.str(meta, "name");
            f.description = Json.str(meta, "description");
            JsonObject contributors = Json.obj(meta, "contributors");
            if (contributors != null && !contributors.keySet().isEmpty()) f.author = String.join(", ", contributors.keySet());
            f.loaders = List.of("Quilt");
            saveIcon(f, zip, meta == null ? null : iconPath(meta.get("icon")));
        } else if (neo != null || forge != null) {
            Toml t = Toml.parse(text(neo != null ? neo : forge));
            f.modId = t.get("modId");
            f.version = t.get("version");
            if (f.version != null && f.version.contains("${")) f.version = implementationVersion(zip);
            f.title = t.get("displayName");
            f.description = t.get("description");
            f.author = t.get("authors");
            f.loaders = List.of(neo != null ? "NeoForge" : "Forge");
            saveIcon(f, zip, t.get("logoFile"));
        } else {
            return false;
        }
        if (f.description != null) f.description = f.description.strip();
        return f.modId != null || f.title != null;
    }

    private static String implementationVersion(Entries zip) {
        try {
            byte[] mf = zip.get("META-INF/MANIFEST.MF");
            if (mf == null) return null;
            return new Manifest(new java.io.ByteArrayInputStream(mf)).getMainAttributes().getValue("Implementation-Version");
        } catch (IOException ex) {
            return null;
        }
    }
    private static String people(JsonElement el) {
        if (el == null || !el.isJsonArray()) return null;
        List<String> names = new ArrayList<>();
        for (JsonElement a : el.getAsJsonArray()) {
            if (a.isJsonPrimitive()) names.add(a.getAsString());
            else if (a.isJsonObject() && Json.str(a.getAsJsonObject(), "name") != null) names.add(Json.str(a.getAsJsonObject(), "name"));
        }
        return names.isEmpty() ? null : String.join(", ", names);
    }

    private static String iconPath(JsonElement el) {
        if (el == null) return null;
        if (el.isJsonPrimitive()) return el.getAsString();
        if (el.isJsonObject()) {
            String best = null;
            int bestSize = -1;
            for (String k : el.getAsJsonObject().keySet()) {
                int s;
                try { s = Integer.parseInt(k); } catch (NumberFormatException e) { s = 0; }
                if (s > bestSize) {
                    bestSize = s;
                    best = el.getAsJsonObject().get(k).getAsString();
                }
            }
            return best;
        }
        return null;
    }

    // ------------------------------------------------------------------ resource packs

    private static void readResourcePack(PackFile f, ZipFile zip) throws IOException {
        f.title = stripFormatting(f.displayName());
        byte[] meta = of(zip).get("pack.mcmeta");
        if (meta != null) {
            try {
                JsonObject pack = Json.obj(Json.parse(text(meta)).getAsJsonObject(), "pack");
                if (pack != null) f.description = stripFormatting(component(pack.get("description")));
            } catch (RuntimeException ignored) {
                // pack.mcmeta mal formado
            }
        }
        saveIcon(f, of(zip), "pack.png");
    }

    /** Texto plano de un componente de texto de Minecraft (string, objeto o lista). */
    private static String component(JsonElement el) {
        if (el == null || el.isJsonNull()) return null;
        if (el.isJsonPrimitive()) return el.getAsString();
        StringBuilder sb = new StringBuilder();
        if (el.isJsonArray()) {
            for (JsonElement e : el.getAsJsonArray()) {
                String s = component(e);
                if (s != null) sb.append(s);
            }
        } else if (el.isJsonObject()) {
            JsonObject o = el.getAsJsonObject();
            if (o.has("text")) sb.append(o.get("text").getAsString());
            if (o.has("translate")) sb.append(o.get("translate").getAsString());
            JsonArray extra = Json.arr(o, "extra");
            if (extra != null) sb.append(component(extra));
        }
        return sb.toString();
    }

    /** Quita los códigos de color "§x" (y los "Â§x" de nombres con codificación rota). */
    public static String stripFormatting(String s) {
        if (s == null) return null;
        return s.replaceAll("Â?§.", "").strip();
    }

    // ------------------------------------------------------------------ util

    private static void saveIcon(PackFile f, Entries zip, String entry) {
        if (entry == null || entry.isBlank() || f.sha1 == null) return;
        String e = entry.startsWith("/") ? entry.substring(1) : entry;
        try {
            byte[] data = zip.get(e);
            if (data == null) return;
            BufferedImage img = ImageIO.read(new java.io.ByteArrayInputStream(data));
            if (img == null) return;
            Files.createDirectories(iconsDir());
            Path out = iconsDir().resolve(f.sha1.toLowerCase() + ".png");
            if (img.getWidth() > 128) {
                BufferedImage small = new BufferedImage(128, Math.max(1, img.getHeight() * 128 / img.getWidth()), BufferedImage.TYPE_INT_ARGB);
                java.awt.Graphics2D g = small.createGraphics();
                g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(img, 0, 0, small.getWidth(), small.getHeight(), null);
                g.dispose();
                img = small;
            }
            ImageIO.write(img, "png", out.toFile());
            f.iconFile = out.getFileName().toString();
        } catch (IOException | RuntimeException ignored) {
            // sin icono
        }
    }
    private static boolean hasPrefix(ZipFile zip, String prefix) {
        return zip.stream().anyMatch(e -> e.getName().startsWith(prefix));
    }

    private static String text(byte[] bytes) {
        String s = new String(bytes, StandardCharsets.UTF_8);
        return s.startsWith("\uFEFF") ? s.substring(1) : s;
    }
    /** Lector mínimo de mods.toml: toma la primera sección [[mods]] (y las claves globales como logoFile). */
    private static final class Toml {
        private final java.util.Map<String, String> global = new java.util.HashMap<>();
        private final java.util.Map<String, String> mod = new java.util.HashMap<>();

        String get(String key) {
            String v = mod.get(key);
            return v != null ? v : global.get(key);
        }

        static Toml parse(String text) {
            Toml t = new Toml();
            java.util.Map<String, String> target = t.global;
            int modsSections = 0;
            String[] lines = text.split("\r?\n");
            for (int i = 0; i < lines.length; i++) {
                String line = lines[i].strip();
                if (line.isEmpty() || line.startsWith("#")) continue;
                if (line.startsWith("[")) {
                    int hashPos = line.indexOf('#');
                    if (hashPos > 0) line = line.substring(0, hashPos).strip();
                    if (line.equals("[[mods]]")) {
                        modsSections++;
                        target = modsSections == 1 ? t.mod : null;
                    } else {
                        target = null;
                    }
                    continue;
                }
                if (target == null) continue;
                int eq = line.indexOf('=');
                if (eq <= 0) continue;
                String key = line.substring(0, eq).strip();
                String raw = line.substring(eq + 1).strip();
                String value;
                if (raw.startsWith("'''") || raw.startsWith("\"\"\"")) {
                    String q = raw.substring(0, 3);
                    StringBuilder sb = new StringBuilder(raw.substring(3));
                    while (!sb.toString().contains(q) && i + 1 < lines.length) sb.append('\n').append(lines[++i]);
                    String s = sb.toString();
                    value = s.substring(0, s.indexOf(q));
                } else if (raw.startsWith("\"") || raw.startsWith("'")) {
                    char q = raw.charAt(0);
                    int end = raw.indexOf(q, 1);
                    value = end > 0 ? raw.substring(1, end) : raw.substring(1);
                } else {
                    int hash = raw.indexOf('#');
                    value = (hash >= 0 ? raw.substring(0, hash) : raw).strip();
                }
                target.putIfAbsent(key, value);
            }
            return t;
        }
    }
}
