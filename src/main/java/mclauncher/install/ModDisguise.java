package mclauncher.install;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;
import mclauncher.model.PackFile;
import mclauncher.util.Hashing;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Enumeration;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Oculta qué mod es cada archivo en los launchers (Modrinth, Prism, CurseForge...).
 *
 * <p>Los launchers lo saben de dos formas: buscan la huella del archivo en Modrinth/CurseForge (nombre, icono, autor y
 * página), y si no la encuentran leen los datos del propio .jar. Aquí se quitan del .jar el nombre visible, el icono,
 * la descripción y los enlaces, y con eso cambia también la huella. Se dejan el identificador, la versión y las
 * dependencias (sin ellos el juego no arranca) y los autores, créditos y licencia.
 */
public final class ModDisguise {
    private ModDisguise() {}

    /** Los datos de cada loader dentro del .jar. */
    private static final Set<String> TOML = Set.of("META-INF/neoforge.mods.toml", "META-INF/mods.toml");
    private static final String FABRIC = "fabric.mod.json";
    private static final String QUILT = "quilt.mod.json";

    /** Claves que se quitan del TOML de NeoForge/Forge (el nombre se cambia aparte). */
    private static final Set<String> TOML_DROP = Set.of("logofile", "logoblur", "description", "displayurl",
            "issuetrackerurl", "updatejsonurl", "iconfile", "catalogueimageicon", "cataloguebackground");
    /** De esas, las que apuntan a una imagen (se vacía también la imagen). */
    private static final Set<String> TOML_IMAGES = Set.of("logofile", "iconfile", "catalogueimageicon", "cataloguebackground");

    /** Sube cuando cambia lo que se oculta: las instalaciones con una versión anterior se vuelven a preparar. */
    public static final int VERSION = 4;
    /**
     * Desde esta versión no hace falta rehacerlo todo: la 3 solo trata distinto a los mods de {@link #KEEP} y a los
     * que usan sus propias imágenes, y eso se ve en el archivo ya instalado ({@link #needsRedo}).
     */
    public static final int COMPATIBLE = 2;
    /** Antes de esta versión, lo ya ocultado se revisa con {@link #needsRedo}. La 4 solo cambia el nombre del archivo. */
    public static final int CONTENT = 3;

    /** Mods a los que se deja el nombre y la descripción (disguise-keep.txt). */
    private static final Set<String> KEEP = keepList();

    /** El modId de los TOML y el id de Fabric/Quilt. */
    /** Un nombre puesto por {@link #label} (en TOML o en JSON). */
    private static final java.util.regex.Pattern HIDDEN_NAME =
            java.util.regex.Pattern.compile("(?i)(displayName|\"name\")\\s*[=:]\\s*\"Mod [0-9a-f]{6}\"");

    private static final java.util.regex.Pattern TOML_MOD_ID =
            java.util.regex.Pattern.compile("(?m)^\\s*modId\\s*=\\s*[\"']([^\"']+)[\"']");

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    /** Imagen transparente de 1×1 que sustituye a los iconos (mismo nombre: nada que la cargue se rompe). */
    private static final byte[] BLANK_PNG = blankPng();

    /** ¿Se oculta este archivo? Los .jar sueltos de mods y los .zip sueltos de resource packs y shaders. */
    public static boolean applies(PackFile f) {
        return kind(f) != 0;
    }

    /** 1 = mod, 2 = pack, 0 = no se toca. */
    private static int kind(PackFile f) {
        if (f == null || f.path == null) return 0;
        String rel = PackFile.normalizePath(f.path);
        if (rel == null || rel.indexOf('/') != rel.lastIndexOf('/')) return 0;
        String low = rel.toLowerCase(Locale.ROOT);
        PackFile.Category c = f.category();
        if (c == PackFile.Category.MODS && low.endsWith(".jar")) return 1;
        if ((c == PackFile.Category.RESOURCEPACKS || c == PackFile.Category.SHADERS) && low.endsWith(".zip")) return 2;
        return 0;
    }

    /**
     * Ruta con la que se instala: un mod queda como «mods/mod3f9a0c12b7.jar». Los packs y shaders conservan su nombre
     * (options.txt y los ajustes de cada shader lo usan). Sale de la ruta, así que no cambia entre instalaciones.
     * Empieza por letra y no lleva guion: el juego deduce del nombre el módulo de las librerías sin datos.
     */
    public static String installedPath(PackFile f) {
        String rel = PackFile.normalizePath(f.path);
        if (kind(f) != 1) return rel;
        return rel.substring(0, rel.indexOf('/') + 1) + "mod"
                + Hashing.sha1("delta-launcher:archivo:" + rel.toLowerCase(Locale.ROOT)).substring(0, 10) + ".jar";
    }

    /** Nombre neutro y estable para un mod (no deja adivinar la huella original). */
    public static String label(String originalSha1) {
        return "Mod " + Hashing.sha1("delta-launcher:" + originalSha1).substring(0, 6);
    }

    /**
     * Prepara el archivo ya instalado: un mod se reescribe sin nombre ni iconos; a un pack solo se le cambia el
     * comentario del zip (su contenido no cambia, pero su huella ya no se encuentra en Modrinth/CurseForge).
     * @return true si se cambió; false si no es un zip legible (se deja como estaba)
     */
    public static boolean hide(Path file, PackFile f) throws IOException {
        int k = kind(f);
        if (k == 1) return apply(file, label(f.sha1));
        if (k == 2) return rehash(file);
        return false;
    }

    /** Cambia solo el comentario del final del zip: no hace falta reescribir el archivo (instantáneo con 64 MB). */
    static boolean rehash(Path zip) throws IOException {
        byte[] comment = "delta".getBytes(StandardCharsets.US_ASCII);
        try (java.nio.channels.FileChannel ch = java.nio.channels.FileChannel.open(zip,
                java.nio.file.StandardOpenOption.READ, java.nio.file.StandardOpenOption.WRITE)) {
            long size = ch.size();
            int tail = (int) Math.min(size, 22 + 65535);
            java.nio.ByteBuffer buf = java.nio.ByteBuffer.allocate(tail).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            ch.read(buf, size - tail);
            // El registro final (EOCD) empieza por PK\5\6 y su comentario llega justo hasta el final del archivo.
            for (int p = tail - 22; p >= 0; p--) {
                if (buf.getInt(p) != 0x06054b50) continue;
                int len = buf.getShort(p + 20) & 0xFFFF;
                if (p + 22 + len != tail) continue;
                long eocd = size - tail + p;
                java.nio.ByteBuffer rec = java.nio.ByteBuffer.allocate(2 + comment.length).order(java.nio.ByteOrder.LITTLE_ENDIAN);
                rec.putShort((short) comment.length).put(comment).flip();
                ch.write(rec, eocd + 20);
                ch.truncate(eocd + 22 + comment.length);
                return true;
            }
        }
        return false;
    }

    /**
     * Reescribe el .jar en su sitio.
     * @return true si se cambió; false si no es un .jar legible (se deja como estaba)
     */
    public static boolean apply(Path jar, String label) throws IOException {
        Path tmp = jar.resolveSibling(jar.getFileName() + ".disguise.tmp");
        try (ZipFile zip = new ZipFile(jar.toFile());
             ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(tmp))) {
            // Primero los datos del mod (pequeños): su id, su descripción y qué imágenes eran su icono.
            java.util.Map<String, String> texts = new java.util.LinkedHashMap<>();
            for (String name : new String[]{"META-INF/neoforge.mods.toml", "META-INF/mods.toml", FABRIC, QUILT}) {
                ZipEntry e = zip.getEntry(name);
                if (e == null || e.isDirectory()) continue;
                try (InputStream in = zip.getInputStream(e)) {
                    texts.put(name, new String(in.readAllBytes(), StandardCharsets.UTF_8));
                }
            }
            Set<String> descriptions = new java.util.HashSet<>();
            Set<String> images = new java.util.HashSet<>();
            boolean keep = false;
            for (var t : texts.entrySet()) {
                // Primera pasada sin cambiar nada: solo para saber ids, descripciones e imágenes.
                Set<String> found = new java.util.HashSet<>();
                if (TOML.contains(t.getKey())) {
                    toml(t.getValue(), label, found, true, descriptions);
                    var m = TOML_MOD_ID.matcher(t.getValue());
                    while (m.find()) keep |= KEEP.contains(m.group(1).toLowerCase(Locale.ROOT));
                } else {
                    JsonObject o = parse(t.getValue());
                    JsonObject md = t.getKey().equals(QUILT) ? quiltMeta(o) : o;
                    String id = t.getKey().equals(QUILT) ? (o.has("quilt_loader") && o.get("quilt_loader").isJsonObject()
                            && o.getAsJsonObject("quilt_loader").has("id") ? o.getAsJsonObject("quilt_loader").get("id").getAsString() : null)
                            : (o.has("id") ? o.get("id").getAsString() : null);
                    if (id != null) keep |= KEEP.contains(id.toLowerCase(Locale.ROOT));
                    if (md != null && md.has("description") && md.get("description").isJsonPrimitive()) descriptions.add(md.get("description").getAsString());
                    if (md != null) icons(md.get("icon"), found);
                }
                images.addAll(found);
            }
            for (String name : rootImages(zip)) images.add(name);

            // Lo que el propio código del mod usa: sus imágenes no se vacían, y si comprueba su descripción
            // (como FancyMenu) se le dejan el nombre y la descripción.
            Set<String> used = codeUses(zip, images, descriptions);
            keep |= used.contains(DESCRIPTION_IN_CODE);

            java.util.Map<String, byte[]> meta = new java.util.HashMap<>();
            for (var t : texts.entrySet()) {
                String name = t.getKey(), text = t.getValue();
                String changed = TOML.contains(name) ? toml(text, label, new java.util.HashSet<>(), keep, null)
                        : name.equals(FABRIC) ? fabric(text, label, new java.util.HashSet<>(), keep)
                        : quilt(text, label, new java.util.HashSet<>(), keep);
                meta.put(name, changed.getBytes(StandardCharsets.UTF_8));
            }
            Set<String> blank = new java.util.HashSet<>();
            for (String img : images) {
                String p = norm(img);
                if (!used.contains(p)) blank.add(p);
            }

            Enumeration<? extends ZipEntry> en = zip.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                String name = e.getName();
                // Firma del .jar: deja de valer al cambiar sus datos, así que se quita (el mod funciona igual).
                if (isSignature(name)) continue;
                ZipEntry ne = new ZipEntry(name);
                if (e.getLastModifiedTime() != null) ne.setLastModifiedTime(e.getLastModifiedTime());
                out.putNextEntry(ne);
                if (!e.isDirectory()) {
                    if (meta.containsKey(name)) out.write(meta.get(name));
                    else if (isImage(name) && blank.contains(name.toLowerCase(Locale.ROOT))) out.write(BLANK_PNG);
                    else try (InputStream in = zip.getInputStream(e)) { in.transferTo(out); }
                }
                out.closeEntry();
            }
            // Aunque no traiga datos (librerías), el archivo cambia y su huella ya no se encuentra en internet.
            out.setComment("delta");
        } catch (java.util.zip.ZipException e) {
            Files.deleteIfExists(tmp);
            return false;
        } catch (IOException | RuntimeException e) {
            Files.deleteIfExists(tmp);
            throw e instanceof IOException io ? io : new IOException("No se pudo preparar " + jar.getFileName() + ": " + e.getMessage(), e);
        }
        Files.move(tmp, jar, StandardCopyOption.REPLACE_EXISTING);
        return true;
    }

    /** El icono de Fabric/Quilt: una ruta o un objeto {"16": ruta, "32": ruta...}. */
    private static void icons(JsonElement icon, Set<String> images) {
        if (icon == null) return;
        if (icon.isJsonPrimitive()) images.add(icon.getAsString());
        else if (icon.isJsonObject()) for (var e : icon.getAsJsonObject().entrySet()) if (e.getValue().isJsonPrimitive()) images.add(e.getValue().getAsString());
    }

    private static String unquote(String v) {
        v = v.trim();
        for (String q : new String[]{"'''", "\"\"\"", "'", "\""})
            if (v.length() >= 2 * q.length() && v.startsWith(q) && v.endsWith(q)) return v.substring(q.length(), v.length() - q.length()).trim();
        return v;
    }

    private static boolean isImage(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".gif") || n.endsWith(".webp");
    }

    private static byte[] blankPng() {
        try {
            var img = new java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            var out = new java.io.ByteArrayOutputStream();
            javax.imageio.ImageIO.write(img, "png", out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    static boolean isSignature(String name) {
        if (!name.startsWith("META-INF/") || name.indexOf('/', 9) >= 0) return false;
        String n = name.toUpperCase(Locale.ROOT);
        return n.endsWith(".SF") || n.endsWith(".RSA") || n.endsWith(".DSA") || n.endsWith(".EC");
    }

    /**
     * TOML de NeoForge/Forge: nombre neutro y sin logo, descripción ni enlaces; todo lo demás, byte a byte igual.
     * Recorre el texto respetando textos entre comillas, comentarios y tablas en línea ({ modId = ..., ... }).
     */
    static String toml(String s, String label, Set<String> images) {
        return toml(s, label, images, false, null);
    }

    /**
     * @param keep        deja el nombre y la descripción como están (mods de {@link #KEEP})
     * @param descriptions si no es null, aquí se apuntan las descripciones encontradas
     */
    static String toml(String s, String label, Set<String> images, boolean keep, Set<String> descriptions) {
        StringBuilder out = new StringBuilder(s.length());
        int n = s.length(), i = 0;
        char prev = '\n'; // último carácter significativo fuera de textos
        while (i < n) {
            char c = s.charAt(i);
            if (c == '"' || c == '\'') {
                int e = stringEnd(s, i);
                out.append(s, i, e);
                i = e;
                prev = 'v';
                continue;
            }
            if (c == '#') {
                int e = s.indexOf('\n', i);
                e = e < 0 ? n : e;
                out.append(s, i, e);
                i = e;
                continue;
            }
            if ((prev == '\n' || prev == '{' || prev == ',') && isKeyChar(c)) {
                int j = i;
                while (j < n && isKeyChar(s.charAt(j))) j++;
                int k = skipBlank(s, j);
                if (k < n && s.charAt(k) == '=') {
                    String key = s.substring(i, j).toLowerCase(Locale.ROOT);
                    boolean name = key.equals("displayname");
                    if (descriptions != null && key.equals("description")) {
                        int v = skipBlank(s, k + 1);
                        descriptions.add(unquote(s.substring(v, valueEnd(s, v))));
                    }
                    boolean kept = keep && (name || key.equals("description"));
                    if (!kept && (name || TOML_DROP.contains(key))) {
                        int v = skipBlank(s, k + 1);
                        int ve = valueEnd(s, v);
                        if (TOML_IMAGES.contains(key)) images.add(unquote(s.substring(v, ve)));
                        if (name) {
                            out.append(s, i, j).append(" = \"").append(label.replace("\"", "")).append('"');
                            i = ve;
                            prev = 'v';
                        } else {
                            i = ve;
                            int after = skipBlank(s, i);
                            if (after < n && s.charAt(after) == ',') {
                                i = after + 1; // { a = 1, logoFile = 'x', b = 2 } -> se quita «logoFile = 'x',»
                            } else {
                                // Era el último de la tabla en línea: se quita la coma de antes (TOML no la admite).
                                int t = out.length();
                                while (t > 0 && (out.charAt(t - 1) == ' ' || out.charAt(t - 1) == '\t')) t--;
                                if (t > 0 && out.charAt(t - 1) == ',') {
                                    out.setLength(t - 1);
                                    prev = '{';
                                }
                            }
                        }
                        continue;
                    }
                }
                out.append(s, i, j);
                i = j;
                prev = 'v';
                continue;
            }
            out.append(c);
            if (c == '\n') prev = '\n';
            else if (c != ' ' && c != '\t' && c != '\r') prev = c;
            i++;
        }
        return out.toString();
    }

    private static boolean isKeyChar(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_' || c == '-';
    }

    private static int skipBlank(String s, int i) {
        while (i < s.length() && (s.charAt(i) == ' ' || s.charAt(i) == '\t')) i++;
        return i;
    }

    /** Fin (exclusivo) del texto entre comillas que empieza en i: '...', "...", '''...''' o """...""". */
    private static int stringEnd(String s, int i) {
        char q = s.charAt(i);
        int n = s.length();
        if (s.startsWith(String.valueOf(q).repeat(3), i)) {
            String close = String.valueOf(q).repeat(3);
            int e = i + 3;
            while (true) {
                int f = s.indexOf(close, e);
                if (f < 0) return n;
                if (q == '"' && escaped(s, f)) { e = f + 1; continue; }
                f += 3;
                while (f < n && s.charAt(f) == q) f++; // hasta 2 comillas más pertenecen al texto
                return f;
            }
        }
        for (int e = i + 1; e < n; e++) {
            char c = s.charAt(e);
            if (c == '\n') return e;
            if (c == q && (q == '\'' || !escaped(s, e))) return e + 1;
        }
        return n;
    }

    private static boolean escaped(String s, int i) {
        int b = 0;
        while (i - 1 - b >= 0 && s.charAt(i - 1 - b) == '\\') b++;
        return b % 2 == 1;
    }

    /** Fin (exclusivo) del valor que empieza en i. */
    private static int valueEnd(String s, int i) {
        int n = s.length();
        if (i >= n) return n;
        char c = s.charAt(i);
        if (c == '"' || c == '\'') return stringEnd(s, i);
        if (c == '[' || c == '{') {
            int depth = 0;
            for (int e = i; e < n; e++) {
                char d = s.charAt(e);
                if (d == '"' || d == '\'') { e = stringEnd(s, e) - 1; continue; }
                if (d == '[' || d == '{') depth++;
                else if ((d == ']' || d == '}') && --depth == 0) return e + 1;
            }
            return n;
        }
        int e = i;
        while (e < n && ",}\n\r#".indexOf(s.charAt(e)) < 0) e++;
        while (e > i && (s.charAt(e - 1) == ' ' || s.charAt(e - 1) == '\t')) e--;
        return e;
    }

    static String fabric(String text, String label, Set<String> images) {
        return fabric(text, label, images, false);
    }

    static String fabric(String text, String label, Set<String> images, boolean keep) {
        JsonObject o = parse(text);
        icons(o.get("icon"), images);
        if (!keep) o.addProperty("name", label);
        for (String k : keep ? new String[]{"icon", "contact"} : new String[]{"icon", "description", "contact"}) o.remove(k);
        return GSON.toJson(o);
    }

    static String quilt(String text, String label, Set<String> images) {
        return quilt(text, label, images, false);
    }

    static String quilt(String text, String label, Set<String> images, boolean keep) {
        JsonObject o = parse(text);
        JsonElement loader = o.get("quilt_loader");
        if (loader != null && loader.isJsonObject()) {
            JsonObject l = loader.getAsJsonObject();
            JsonObject meta = l.has("metadata") && l.get("metadata").isJsonObject() ? l.getAsJsonObject("metadata") : new JsonObject();
            icons(meta.get("icon"), images);
            if (!keep) meta.addProperty("name", label);
            for (String k : keep ? new String[]{"icon", "contact"} : new String[]{"icon", "description", "contact"}) meta.remove(k);
            l.add("metadata", meta);
        }
        return GSON.toJson(o);
    }

    private static JsonObject quiltMeta(JsonObject o) {
        if (!o.has("quilt_loader") || !o.get("quilt_loader").isJsonObject()) return null;
        JsonObject l = o.getAsJsonObject("quilt_loader");
        return l.has("metadata") && l.get("metadata").isJsonObject() ? l.getAsJsonObject("metadata") : null;
    }

    private static JsonObject parse(String text) {
        JsonReader r = new JsonReader(new StringReader(text.startsWith("\uFEFF") ? text.substring(1) : text));
        r.setLenient(true);
        return JsonParser.parseReader(r).getAsJsonObject();
    }

    // ------------------------------------------------------------------ mods que usan sus propios datos

    /** Marca en {@link #codeUses}: el código contiene la descripción del mod (la comprueba, como FancyMenu). */
    private static final String DESCRIPTION_IN_CODE = "\0descripcion";

    private static String norm(String img) {
        String p = img.replace('\\', '/');
        while (p.startsWith("/")) p = p.substring(1);
        return p.toLowerCase(Locale.ROOT);
    }

    /** Imágenes sueltas en la raíz del .jar (los launchers las usan como icono). */
    private static java.util.List<String> rootImages(ZipFile zip) {
        java.util.List<String> out = new java.util.ArrayList<>();
        Enumeration<? extends ZipEntry> en = zip.entries();
        while (en.hasMoreElements()) {
            String n = en.nextElement().getName();
            if (n.indexOf('/') < 0 && isImage(n)) out.add(n);
        }
        return out;
    }

    /**
     * Qué usa el código del mod (sus .class): de {@code images}, las que nombra (en minúsculas, como {@link #norm});
     * y {@link #DESCRIPTION_IN_CODE} si contiene alguna de sus descripciones.
     */
    private static Set<String> codeUses(ZipFile zip, Set<String> images, Set<String> descriptions) throws IOException {
        java.util.Map<String, String> byBase = new java.util.HashMap<>(); // nombre del archivo → ruta
        for (String img : images) {
            String p = norm(img);
            byBase.put(p.substring(p.lastIndexOf('/') + 1), p);
        }
        java.util.List<String> descs = new java.util.ArrayList<>();
        for (String d : descriptions) {
            String t = d.trim();
            int nl = t.indexOf('\n');
            if (nl > 0) t = t.substring(0, nl).trim();
            if (t.length() > 40) t = t.substring(0, 40);
            // Las cadenas de los .class van en UTF-8: se buscan igual, byte a byte.
            if (t.length() >= 12) descs.add(new String(t.getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1));
        }
        Set<String> used = new java.util.HashSet<>();
        if (byBase.isEmpty() && descs.isEmpty()) return used;
        Enumeration<? extends ZipEntry> en = zip.entries();
        while (en.hasMoreElements()) {
            ZipEntry e = en.nextElement();
            if (e.isDirectory() || !e.getName().endsWith(".class")) continue;
            String s;
            try (InputStream in = zip.getInputStream(e)) {
                s = new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
            }
            for (var b : byBase.entrySet()) if (s.contains(b.getKey())) used.add(b.getValue());
            for (String d : descs) if (s.contains(d)) used.add(DESCRIPTION_IN_CODE);
        }
        return used;
    }

    /**
     * Para lo ocultado con una versión anterior ({@link #COMPATIBLE}): ¿hay que rehacer este .jar ya instalado? Sí
     * si es de un mod de {@link #KEEP} o si su código usa una imagen que se dejó en blanco. Se mira el propio archivo:
     * el código y los ids no cambian al ocultarlo.
     */
    public static boolean needsRedo(Path jar) {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            for (String name : new String[]{"META-INF/neoforge.mods.toml", "META-INF/mods.toml", FABRIC, QUILT}) {
                ZipEntry e = zip.getEntry(name);
                if (e == null || e.isDirectory()) continue;
                String text;
                try (InputStream in = zip.getInputStream(e)) {
                    text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                }
                if (TOML.contains(name)) {
                    var m = TOML_MOD_ID.matcher(text);
                    boolean listed = false;
                    while (m.find()) listed |= KEEP.contains(m.group(1).toLowerCase(Locale.ROOT));
                    // Solo si se le cambió el nombre (con una versión anterior): ya hecho bien, no se toca.
                    if (listed && HIDDEN_NAME.matcher(text).find()) return true;
                } else {
                    JsonObject o = parse(text);
                    JsonElement id = name.equals(QUILT) && o.has("quilt_loader") && o.get("quilt_loader").isJsonObject()
                            ? o.getAsJsonObject("quilt_loader").get("id") : o.get("id");
                    if (id != null && id.isJsonPrimitive() && KEEP.contains(id.getAsString().toLowerCase(Locale.ROOT))
                            && HIDDEN_NAME.matcher(text).find()) return true;
                }
            }
            // Imágenes que se dejaron en blanco (son exactamente BLANK_PNG).
            Set<String> blanked = new java.util.HashSet<>();
            Enumeration<? extends ZipEntry> en = zip.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                if (e.isDirectory() || !isImage(e.getName()) || e.getSize() != BLANK_PNG.length) continue;
                try (InputStream in = zip.getInputStream(e)) {
                    if (java.util.Arrays.equals(in.readAllBytes(), BLANK_PNG)) blanked.add(e.getName());
                }
            }
            return !blanked.isEmpty() && !codeUses(zip, blanked, Set.of()).isEmpty();
        } catch (IOException | RuntimeException e) {
            return false; // no es un .jar legible: se deja como está
        }
    }

    private static Set<String> keepList() {
        Set<String> out = new java.util.HashSet<>();
        try (InputStream in = ModDisguise.class.getResourceAsStream("/mclauncher/install/disguise-keep.txt")) {
            if (in == null) return Set.of("fancymenu");
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n")) {
                int hash = line.indexOf('#');
                String id = (hash >= 0 ? line.substring(0, hash) : line).trim().toLowerCase(Locale.ROOT);
                if (!id.isEmpty()) out.add(id);
            }
        } catch (IOException e) {
            out.add("fancymenu");
        }
        return Set.copyOf(out);
    }
}
