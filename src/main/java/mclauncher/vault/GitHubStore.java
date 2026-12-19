package mclauncher.vault;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import mclauncher.AppPaths;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Bóveda en un repositorio de GitHub. Los jugadores leen sin token o con el de solo lectura ({@link ReaderToken}); los administradores
 * escriben con su propia sesión de GitHub, en un solo commit por operación. Lo leído se guarda en caché local
 * (cifrado como viene) para poder abrir el launcher sin conexión.
 */
public final class GitHubStore implements VaultStore {
    private final VaultConfig cfg;
    private final Supplier<String> token;
    /** Token de solo lectura (jugadores sin cuenta); null = se lee sin token. */
    private final Supplier<String> readToken;

    public GitHubStore(VaultConfig cfg, Supplier<String> token) {
        this(cfg, token, ReaderToken::get);
    }

    public GitHubStore(VaultConfig cfg, Supplier<String> token, Supplier<String> readToken) {
        this.cfg = cfg;
        this.token = token;
        this.readToken = readToken;
    }

    /** El token para leer: el del administrador si hay sesión, si no el de solo lectura (o ninguno). */
    private String anyToken() {
        String t = token.get();
        return t != null ? t : readToken.get();
    }

    /** Cabecera para git (info/refs) con el token de lectura: usuario cualquiera y el token como contraseña. */
    private String gitAuth() {
        String rt = anyToken();
        return rt == null ? null : "Basic " + Base64.getEncoder().encodeToString(("launcher:" + rt).getBytes(StandardCharsets.UTF_8));
    }

    private String repoPath(String path) { return cfg.folder + "/" + path; }

    private String api(String rest) { return cfg.apiBase + "/repos/" + cfg.owner + "/" + cfg.repo + rest; }

    @Override public byte[] read(String path) throws IOException {
        String t = token.get();
        try {
            if (t != null) {
                byte[] data = apiRead(path, t);
                if (data != NOT_THERE) return data;
                // Token que ya no vale (caducado o revocado): se lee como un jugador más.
            }
            String rt = readToken.get();
            String url = cfg.rawBase + "/" + cfg.owner + "/" + cfg.repo + "/" + rawRef() + "/"
                    + encPath(repoPath(path)) + "?t=" + System.currentTimeMillis() / 30_000;
            GitHubApi.Response r = GitHubApi.get(url, rt == null ? null : "token " + rt);
            if (r.status() == 200) {
                cache(path, r.body());
                SOURCE.set("raw");
                return r.body();
            }
            if (rt != null && (r.status() == 404 || r.status() == 401 || r.status() == 403)) {
                // Raw no aceptó el token (o el archivo no está): se pregunta a la API con el token de lectura.
                byte[] data = apiRead(path, rt);
                if (data != null && data != NOT_THERE) return data;
                // 404 también es lo que da GitHub a un token sin acceso a un repositorio privado: se comprueba con git.
                if (data == null && infoRefs().status() == 200) return null;
                // El token de lectura no vale (caducado o revocado): si el repositorio es público, se lee sin él.
                r = GitHubApi.get(url);
                if (r.status() == 200) {
                    cache(path, r.body());
                    return r.body();
                }
                throw new IOException("No se puede leer el contenido: este launcher ya no tiene acceso. "
                        + "Hace falta una versión nueva del launcher.");
            }
            if (r.status() == 404) return null;
            throw GitHubApi.error("No se pudo leer " + path, r);
        } catch (IOException e) {
            byte[] cached = cached(path);
            if (cached != null) {
                SOURCE.set("caché, porque " + e.getMessage());
                return cached;
            }
            throw e;
        }
    }

    /** De dónde salió la última lectura de este hilo (raw, api, caché): para el registro cuando algo no se descifra. */
    private static final ThreadLocal<String> SOURCE = new ThreadLocal<>();

    @Override public String lastSource() { return SOURCE.get(); }

    /**
     * Vuelve a descargar un archivo sin caché ni CDN (por la API, con el token que haya), para cuando lo leído no se
     * pudo descifrar: una copia guardada dañada o una respuesta cortada no deben dejar al jugador sin instalar.
     */
    @Override public byte[] readFresh(String path) throws IOException {
        dropCache(path);
        String t = anyToken();
        if (t != null) {
            byte[] data = apiRead(path, t);
            if (data != NOT_THERE) return data;
        }
        String url = cfg.rawBase + "/" + cfg.owner + "/" + cfg.repo + "/" + enc(cfg.branch) + "/"
                + encPath(repoPath(path)) + "?fresh=" + System.nanoTime();
        GitHubApi.Response r = GitHubApi.get(url, t == null ? null : "token " + t);
        if (r.status() == 404) return null;
        if (r.status() != 200) throw GitHubApi.error("No se pudo leer " + path, r);
        cache(path, r.body());
        SOURCE.set("raw de la rama");
        return r.body();
    }

    /**
     * Un archivo del repositorio fuera de la carpeta del contenido (p. ej. updates/latest.json), del último commit.
     * Sin caché. null si no existe.
     */
    public byte[] readRepoFile(String repoFile) throws IOException {
        String t = anyToken();
        String url = cfg.rawBase + "/" + cfg.owner + "/" + cfg.repo + "/" + rawRef() + "/" + encPath(repoFile);
        GitHubApi.Response r = GitHubApi.get(url, t == null ? null : "token " + t);
        if (r.status() == 200) return r.body();
        if (t != null && (r.status() == 404 || r.status() == 401 || r.status() == 403)) {
            GitHubApi.Response a = GitHubApi.send("GET", api("/contents/" + encPath(repoFile) + "?ref=" + enc(cfg.branch)), t, null);
            if (a.status() == 200) {
                return apiContent(GitHubApi.obj(a.json()), repoFile, t);
            }
            if (a.status() == 404) return null;
            r = GitHubApi.get(url); // token que ya no vale: repositorio público
            if (r.status() == 200) return r.body();
        }
        if (r.status() == 404) return null;
        throw GitHubApi.error("No se pudo leer " + repoFile, r);
    }

    /** Marca de «este token no sirve» (distinta de null, que es «no existe»). */
    private static final byte[] NOT_THERE = new byte[0];

    /** Lee por la API de contenidos con un token. null si no existe; {@link #NOT_THERE} si el token no vale. */
    private byte[] apiRead(String path, String t) throws IOException {
        GitHubApi.Response r = GitHubApi.send("GET", api("/contents/" + encPath(repoPath(path)) + "?ref=" + enc(cfg.branch)), t, null);
        if (r.status() == 200) {
            byte[] data = apiContent(GitHubApi.obj(r.json()), path, t);
            cache(path, data);
            SOURCE.set("api");
            return data;
        }
        if (r.status() == 404) return null;
        return NOT_THERE;
    }

    /**
     * El contenido exacto de una respuesta de la API de contenidos. Esa API toma por texto los archivos cifrados
     * pequeños que por azar no llevan ningún byte nulo, y los devuelve recodificados (más largos, imposibles de
     * descifrar). Por eso se compara con su huella de git y, si no coincide (o pesa más de 1 MB y no viene), se pide
     * por su blob, que siempre llega tal cual.
     */
    private byte[] apiContent(JsonObject o, String path, String t) throws IOException {
        String sha = o.get("sha").getAsString();
        if (o.has("content") && !o.get("content").getAsString().isEmpty()) {
            byte[] data = Base64.getMimeDecoder().decode(o.get("content").getAsString());
            if (sha.equalsIgnoreCase(gitHash(data, sha.length()))) return data;
        }
        GitHubApi.Response b = GitHubApi.send("GET", api("/git/blobs/" + sha), t, null);
        if (b.status() != 200) throw GitHubApi.error("No se pudo leer " + path, b);
        return Base64.getMimeDecoder().decode(GitHubApi.obj(b.json()).get("content").getAsString());
    }

    /** La huella que git da a un archivo (SHA-1, o SHA-256 en repositorios de 64 caracteres). */
    private static String gitHash(byte[] data, int length) {
        try {
            MessageDigest d = MessageDigest.getInstance(length == 64 ? "SHA-256" : "SHA-1");
            d.update(("blob " + data.length + "\0").getBytes(StandardCharsets.US_ASCII));
            return HexFormat.of().formatHex(d.digest(data));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private volatile String pinnedSha;
    private volatile long pinnedAt;

    /**
     * Commit desde el que leen los jugadores: el último de la rama, fijado unos segundos para que la lista y sus
     * archivos salgan del mismo commit (y sin la caché de raw.githubusercontent.com, que tarda en ver cambios).
     */
    private String rawRef() {
        String sha = pinnedSha;
        if (sha != null && System.currentTimeMillis() - pinnedAt < 20_000) return sha;
        sha = head();
        if (sha != null) return sha;
        try {
            GitHubApi.Response r = GitHubApi.send("GET", api("/git/ref/heads/" + encPath(cfg.branch)), anyToken(), null);
            if (r.status() == 200) {
                sha = GitHubApi.obj(r.json()).getAsJsonObject("object").get("sha").getAsString();
                if (sha.matches("[0-9a-f]{40}|[0-9a-f]{64}")) { // SHA-1 o SHA-256
                    pinnedSha = sha;
                    pinnedAt = System.currentTimeMillis();
                    return sha;
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // sin la API (límite de peticiones o sin red): se lee de la rama
        }
        return enc(cfg.branch);
    }

    /**
     * Último commit de la rama, preguntado como lo hace git (info/refs): no gasta el límite de la API de GitHub
     * (60 consultas por hora sin token) y no tiene caché, así que se puede mirar cada pocos segundos.
     */
    @Override public String head() {
        try {
            GitHubApi.Response r = infoRefs();
            if (r.status() != 200) return null;
            String want = " refs/heads/" + cfg.branch;
            for (String line : new String(r.body(), StandardCharsets.ISO_8859_1).split("\n")) {
                int nul = line.indexOf(0);
                if (nul >= 0) line = line.substring(0, nul);
                if (!line.endsWith(want)) continue;
                String sha = line.substring(0, line.length() - want.length());
                sha = sha.length() > 4 ? sha.substring(sha.length() - (sha.length() - 4 >= 64 ? 64 : 40)) : "";
                if (!sha.matches("[0-9a-f]{40}|[0-9a-f]{64}")) return null;
                pinnedSha = sha;
                pinnedAt = System.currentTimeMillis();
                return sha;
            }
        } catch (IOException | RuntimeException ignored) {
            // sin red: no se sabe
        }
        return null;
    }

    /** info/refs con el token (si hay); si el token no vale, se prueba sin él (repositorio público). */
    private GitHubApi.Response infoRefs() throws IOException {
        String url = cfg.webBase + "/" + cfg.owner + "/" + cfg.repo + ".git/info/refs?service=git-upload-pack";
        String auth = gitAuth();
        GitHubApi.Response r = GitHubApi.get(url, auth);
        if (auth != null && r.status() != 200) r = GitHubApi.get(url);
        return r;
    }

    /**
     * Por qué no se puede leer el repositorio (privado sin token de lectura, token caducado, no existe), o null si se
     * puede. Sin conexión también devuelve null: entonces se usa la copia guardada.
     */
    public String accessProblem() {
        try {
            GitHubApi.Response r = infoRefs();
            if (r.status() == 200) return null;
            if (r.status() == 401 || r.status() == 403 || r.status() == 404) {
                return readToken.get() == null
                        ? "No se puede leer " + cfg.fullName() + ": el repositorio es privado (o no existe) y este launcher no lleva token de lectura."
                        : "No se puede leer " + cfg.fullName() + ": el token de lectura de este launcher caducó, fue revocado o no tiene acceso a ese repositorio.";
            }
            return null;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    @Override public List<String> list(String prefix) throws IOException {
        GitHubApi.Response r = GitHubApi.send("GET", api("/git/trees/" + enc(cfg.branch) + "?recursive=1"), anyToken(), null);
        if (r.status() == 401) r = GitHubApi.send("GET", api("/git/trees/" + enc(cfg.branch) + "?recursive=1"), null, null);
        if (r.status() == 404 || r.status() == 409) return new ArrayList<>();
        if (r.status() != 200) throw GitHubApi.error("No se pudo listar el repositorio", r);
        List<String> out = new ArrayList<>();
        String start = repoPath(prefix);
        for (JsonElement e : GitHubApi.obj(r.json()).getAsJsonArray("tree")) {
            JsonObject o = e.getAsJsonObject();
            String p = o.get("path").getAsString();
            if ("blob".equals(o.get("type").getAsString()) && p.startsWith(start)) out.add(p.substring(cfg.folder.length() + 1));
        }
        return out;
    }

    @Override public void commit(Map<String, byte[]> puts, Collection<String> deletes, String message) throws IOException {
        commit(puts, deletes, message, null);
    }

    @Override public void commit(Map<String, byte[]> puts, Collection<String> deletes, String message,
                                 java.util.function.Consumer<String> uploaded) throws IOException {
        commit(puts, Map.of(), deletes, message, uploaded);
    }

    @Override public void commit(Map<String, byte[]> puts, Map<String, String> moves, Collection<String> deletes, String message,
                                 java.util.function.Consumer<String> uploaded) throws IOException {
        String t = token.get();
        if (t == null) throw new IOException("Hace falta iniciar sesión como administrador.");
        GitHubApi.Response ref = GitHubApi.send("GET", api("/git/ref/heads/" + encPath(cfg.branch)), t, null);
        if (ref.status() == 404 || ref.status() == 409) {
            throw new IOException("El repositorio " + cfg.fullName() + " está vacío o no tiene la rama " + cfg.branch
                    + ". Créalo con un README para que tenga un primer commit.");
        }
        if (ref.status() != 200) throw GitHubApi.error("No se pudo leer la rama", ref);
        String head = GitHubApi.obj(ref.json()).getAsJsonObject("object").get("sha").getAsString();
        GitHubApi.Response commit = GitHubApi.send("GET", api("/git/commits/" + head), t, null);
        if (commit.status() != 200) throw GitHubApi.error("No se pudo leer el último commit", commit);
        String baseTree = GitHubApi.obj(commit.json()).getAsJsonObject("tree").get("sha").getAsString();

        JsonArray tree = new JsonArray();
        for (Map.Entry<String, byte[]> e : puts.entrySet()) {
            if (e.getValue().length > 95L * 1024 * 1024) throw new IOException("Un archivo pasa de 95 MB (el máximo): " + e.getKey());
            JsonObject blob = new JsonObject();
            blob.addProperty("content", Base64.getEncoder().encodeToString(e.getValue()));
            blob.addProperty("encoding", "base64");
            GitHubApi.Response b = GitHubApi.send("POST", api("/git/blobs"), t, blob);
            if (b.status() != 201) throw GitHubApi.error("No se pudo subir un archivo", b);
            tree.add(entry(repoPath(e.getKey()), GitHubApi.obj(b.json()).get("sha").getAsString()));
            if (uploaded != null) uploaded.accept(e.getKey());
        }
        java.util.Set<String> gone = new java.util.LinkedHashSet<>(deletes);
        if (!moves.isEmpty()) {
            // Cambiar de sitio es apuntar la ruta nueva al mismo contenido: no se sube nada.
            GitHubApi.Response tr0 = GitHubApi.send("GET", api("/git/trees/" + baseTree + "?recursive=1"), t, null);
            if (tr0.status() != 200) throw GitHubApi.error("No se pudo listar el contenido", tr0);
            Map<String, String> shas = new java.util.HashMap<>();
            for (JsonElement e : GitHubApi.obj(tr0.json()).getAsJsonArray("tree")) {
                JsonObject o = e.getAsJsonObject();
                if ("blob".equals(o.get("type").getAsString())) shas.put(o.get("path").getAsString(), o.get("sha").getAsString());
            }
            for (Map.Entry<String, String> m : moves.entrySet()) {
                String sha = shas.get(repoPath(m.getKey()));
                if (sha == null) throw new ConflictException("Otro administrador guardó a la vez.");
                tree.add(entry(repoPath(m.getValue()), sha));
                gone.add(m.getKey());
            }
            gone.removeAll(moves.values());
        }
        gone.removeAll(puts.keySet());
        for (String d : gone) tree.add(entry(repoPath(d), null));

        JsonObject treeReq = new JsonObject();
        treeReq.addProperty("base_tree", baseTree);
        treeReq.add("tree", tree);
        GitHubApi.Response tr = GitHubApi.send("POST", api("/git/trees"), t, treeReq);
        if (tr.status() != 201) throw GitHubApi.error("No se pudo preparar el commit", tr);

        JsonObject c = new JsonObject();
        c.addProperty("message", message);
        c.addProperty("tree", GitHubApi.obj(tr.json()).get("sha").getAsString());
        JsonArray parents = new JsonArray();
        parents.add(head);
        c.add("parents", parents);
        GitHubApi.Response cr = GitHubApi.send("POST", api("/git/commits"), t, c);
        if (cr.status() != 201) throw GitHubApi.error("No se pudo crear el commit", cr);

        JsonObject upd = new JsonObject();
        upd.addProperty("sha", GitHubApi.obj(cr.json()).get("sha").getAsString());
        upd.addProperty("force", false);
        GitHubApi.Response ur = GitHubApi.send("PATCH", api("/git/refs/heads/" + encPath(cfg.branch)), t, upd);
        if (ur.status() == 422 || ur.status() == 409) throw new ConflictException("Otro administrador guardó a la vez.");
        if (ur.status() != 200) throw GitHubApi.error("No se pudo guardar el commit", ur);
        for (Map.Entry<String, byte[]> e : puts.entrySet()) cache(e.getKey(), e.getValue());
        for (Map.Entry<String, String> m : moves.entrySet()) {
            byte[] c0 = cached(m.getKey());
            if (c0 != null) cache(m.getValue(), c0);
        }
        invalidate();
    }

    /** Olvida el commit fijado: la próxima lectura ve lo último (tras escribir aquí o desde otro almacén). */
    public void invalidate() {
        pinnedSha = null;
    }

    private static JsonObject entry(String path, String sha) {
        JsonObject o = new JsonObject();
        o.addProperty("path", path);
        o.addProperty("mode", "100644");
        o.addProperty("type", "blob");
        if (sha == null) o.add("sha", JsonNull.INSTANCE);
        else o.addProperty("sha", sha);
        return o;
    }

    // ------------------------------------------------------------------ caché (datos cifrados tal cual)

    private Path cacheFile(String path) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest((cfg.fullName() + "/" + path).getBytes(StandardCharsets.UTF_8));
            return AppPaths.cache().resolve("vault").resolve(HexFormat.of().formatHex(d, 0, 16));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private void cache(String path, byte[] data) {
        try {
            Path f = cacheFile(path);
            Files.createDirectories(f.getParent());
            // Primero a un archivo aparte y luego se cambia de nombre: nunca queda una copia a medias.
            Path tmp = Files.createTempFile(f.getParent(), "w", ".tmp");
            try {
                Files.write(tmp, data);
                Files.move(tmp, f, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } finally {
                Files.deleteIfExists(tmp);
            }
        } catch (IOException ignored) {
            // la caché es opcional
        }
    }

    private void dropCache(String path) {
        try {
            Files.deleteIfExists(cacheFile(path));
        } catch (IOException ignored) {
            // la caché es opcional
        }
    }

    private byte[] cached(String path) {
        try {
            Path f = cacheFile(path);
            return Files.isRegularFile(f) ? Files.readAllBytes(f) : null;
        } catch (IOException e) {
            return null;
        }
    }

    private static String enc(String s) { return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20"); }

    private static String encPath(String p) {
        StringBuilder sb = new StringBuilder();
        for (String part : p.split("/")) {
            if (!sb.isEmpty()) sb.append('/');
            sb.append(enc(part));
        }
        return sb.toString();
    }
}
