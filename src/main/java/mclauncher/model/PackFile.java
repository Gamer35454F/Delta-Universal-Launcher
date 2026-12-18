package mclauncher.model;

import mclauncher.util.Json;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Un archivo que la instancia coloca en la carpeta del jugador. */
public class PackFile {
    public enum Source { URL, LOCAL }

    /** Pestaña del editor a la que pertenece un archivo según su carpeta. */
    public enum Category {
        MODS("mods", "Mods", "mod", "mods"),
        RESOURCEPACKS("resourcepacks", "Resource packs", "resource pack", "resource packs"),
        SHADERS("shaderpacks", "Shaders", "shader", "shaders"),
        CONFIGS("config", "Configs", "archivo", "archivos"),
        EXTRA("", "Extra", "archivo", "archivos");

        public final String folder, title, singular, plural;

        Category(String folder, String title, String singular, String plural) {
            this.folder = folder;
            this.title = title;
            this.singular = singular;
            this.plural = plural;
        }

        public boolean isList() { return this == MODS || this == RESOURCEPACKS || this == SHADERS; }

        public static Category of(String path) {
            String p = path == null ? "" : path.toLowerCase(Locale.ROOT);
            if (p.startsWith("mods/")) return MODS;
            if (p.startsWith("resourcepacks/")) return RESOURCEPACKS;
            if (p.startsWith("shaderpacks/")) return SHADERS;
            if (p.startsWith("config/")) return CONFIGS;
            return EXTRA;
        }
    }

    /** Ruta relativa dentro de la carpeta de la instancia, con "/" (p. ej. mods/sodium.jar). */
    public String path;
    public Source source = Source.URL;
    /** Para source = URL. */
    public String url;
    /** Para source = LOCAL: ruta relativa dentro de storage/&lt;id de la instancia&gt;. */
    public String localFile;
    public String sha1;
    public long size;
    /** Si es true no se sobrescribe cuando el jugador ya tiene el archivo (útil para options.txt). */
    public boolean onlyIfMissing;
    /** Resource packs y shaders: se activan solos al instalar (options.txt / iris.properties). */
    public boolean autoEnable;

    // --- Información para mostrar (se rellena al agregar el archivo) ---
    public String title;
    public String version;
    /** id del mod (modid) o slug de Modrinth. */
    public String modId;
    public List<String> loaders;
    public String author;
    public String description;
    /** Icono extraído del archivo, dentro de icons/files/. */
    public String iconFile;
    public String iconUrl;
    public String projectUrl;
    public String modrinthProject;
    public String modrinthVersion;
    public long addedAt;
    public String addedBy;
    /** Ya se buscó su información (en el archivo y en Modrinth). */
    public boolean metaChecked;

    /** Solo en el editor: archivo del disco que aún no se copió al almacenamiento. */
    public transient java.nio.file.Path pendingSource;

    public PackFile copy() {
        PackFile f = Json.GSON.fromJson(Json.GSON.toJson(this), PackFile.class);
        f.pendingSource = pendingSource;
        if (loaders != null) f.loaders = new ArrayList<>(loaders);
        return f;
    }

    public Category category() { return Category.of(path); }

    public String fileName() {
        return path == null ? "" : path.substring(path.lastIndexOf('/') + 1);
    }

    /** Nombre para mostrar: el del mod/pack o, si no se conoce, el del archivo sin extensión. */
    public String displayName() {
        if (title != null && !title.isBlank()) return title;
        String n = fileName();
        int dot = n.lastIndexOf('.');
        return dot > 0 ? n.substring(0, dot) : n;
    }

    /** Normaliza rutas: barras "/", sin "/" inicial, sin "..". Devuelve null si es inválida. */
    public static String normalizePath(String raw) {
        if (raw == null) return null;
        String p = raw.trim().replace('\\', '/');
        while (p.startsWith("/")) p = p.substring(1);
        while (p.contains("//")) p = p.replace("//", "/");
        if (p.isEmpty() || p.endsWith("/")) return null;
        for (String part : p.split("/")) {
            if (part.equals("..") || part.equals(".") || part.contains(":")) return null;
        }
        return p;
    }
}
