package mclauncher.loader;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import mclauncher.model.LoaderType;
import mclauncher.model.PackFile;
import mclauncher.util.Http;
import mclauncher.util.Json;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** API de Modrinth: buscar, agregar con dependencias, identificar archivos por sha1 y buscar actualizaciones. */
public final class Modrinth {
    private static final String API = "https://api.modrinth.com/v2/";

    private Modrinth() {}

    /** Resultado de búsqueda. */
    public record Hit(String projectId, String slug, String title, String author, String description,
                      String iconUrl, long downloads, String projectType) {}

    /** Acepta "sodium", un id de proyecto o "https://modrinth.com/mod/sodium". */
    public static String slugFrom(String input) {
        String s = input.trim();
        if (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        int idx = s.indexOf("modrinth.com/");
        if (idx >= 0) {
            String[] parts = s.substring(idx + "modrinth.com/".length()).split("/");
            if (parts.length >= 2) s = parts[1];
        }
        return s;
    }

    /** Tipo de proyecto de Modrinth para una pestaña del editor. */
    public static String projectType(PackFile.Category c) {
        return switch (c) {
            case RESOURCEPACKS -> "resourcepack";
            case SHADERS -> "shader";
            default -> "mod";
        };
    }

    // ------------------------------------------------------------------ búsqueda

    public static List<Hit> search(String query, String projectType, String mc, LoaderType loader, int offset) throws IOException {
        List<String> facets = new ArrayList<>();
        facets.add("[\"project_type:" + projectType + "\"]");
        if (mc != null && !mc.isBlank()) facets.add("[\"versions:" + mc + "\"]");
        if (projectType.equals("mod") && loader != null && loader != LoaderType.VANILLA) {
            facets.add("[\"categories:" + loader.modrinthName() + "\"]");
        }
        String url = API + "search?limit=20&offset=" + offset + "&index=" + (query.isBlank() ? "downloads" : "relevance")
                + "&query=" + enc(query) + "&facets=" + enc("[" + String.join(",", facets) + "]");
        JsonObject res = Http.getJsonObject(url);
        List<Hit> out = new ArrayList<>();
        for (JsonElement e : res.getAsJsonArray("hits")) {
            JsonObject h = e.getAsJsonObject();
            out.add(new Hit(Json.str(h, "project_id"), Json.str(h, "slug"), Json.str(h, "title"), Json.str(h, "author"),
                    Json.str(h, "description"), Json.str(h, "icon_url"), Json.lng(h, "downloads", 0), Json.str(h, "project_type")));
        }
        return out;
    }

    // ------------------------------------------------------------------ agregar con dependencias

    /** Última versión compatible del proyecto, sin dependencias. */
    public static PackFile latestFile(String input, String mcVersion, LoaderType loader) throws IOException {
        return withDependencies(input, mcVersion, loader, false).get(0);
    }

    /** Última versión compatible del proyecto y de todas sus dependencias obligatorias. */
    public static List<PackFile> withDependencies(String input, String mcVersion, LoaderType loader) throws IOException {
        return withDependencies(input, mcVersion, loader, true);
    }

    private static List<PackFile> withDependencies(String input, String mc, LoaderType loader, boolean deps) throws IOException {
        List<PackFile> out = new ArrayList<>();
        collect(slugFrom(input), null, mc, loader, deps, out, new HashSet<>());
        return out;
    }

    private static void collect(String project, String versionId, String mc, LoaderType loader, boolean deps,
                                List<PackFile> out, Set<String> seen) throws IOException {
        JsonObject proj = Http.getJsonObject(API + "project/" + enc(project));
        String projectId = Json.str(proj, "id");
        if (!seen.add(projectId)) return;
        String folder = folderFor(Json.str(proj, "project_type"));

        JsonObject version;
        if (versionId != null) {
            version = Http.getJsonObject(API + "version/" + enc(versionId));
        } else {
            StringBuilder url = new StringBuilder(API + "project/" + enc(projectId) + "/version?game_versions=")
                    .append(enc("[\"" + mc + "\"]"));
            if (folder.equals("mods") && loader != null && loader != LoaderType.VANILLA) {
                url.append("&loaders=").append(enc("[\"" + loader.modrinthName() + "\"]"));
            }
            JsonArray versions = Http.getJson(url.toString()).getAsJsonArray();
            if (versions.isEmpty()) {
                throw new IOException("\"" + Json.str(proj, "title") + "\" no tiene versión para Minecraft " + mc
                        + (folder.equals("mods") && loader != null ? " con " + loader.display() : "") + ".");
            }
            version = versions.get(0).getAsJsonObject();
        }

        PackFile pf = fromVersion(version, folder);
        apply(pf, version, proj, owner(projectId));
        out.add(pf);

        if (!deps) return;
        JsonArray dependencies = Json.arr(version, "dependencies");
        if (dependencies == null) return;
        for (JsonElement d : dependencies) {
            JsonObject dep = d.getAsJsonObject();
            if (!"required".equals(Json.str(dep, "dependency_type"))) continue;
            String depProject = Json.str(dep, "project_id");
            String depVersion = Json.str(dep, "version_id");
            if (depProject == null && depVersion != null) {
                depProject = Json.str(Http.getJsonObject(API + "version/" + enc(depVersion)), "project_id");
            }
            if (depProject != null) collect(depProject, depVersion, mc, loader, true, out, seen);
        }
    }

    /** Archivo principal de una versión como PackFile (sin información del proyecto). */
    public static PackFile fromVersion(JsonObject version, String folder) {
        JsonObject chosen = primaryFile(version);
        PackFile pf = new PackFile();
        pf.source = PackFile.Source.URL;
        pf.url = Json.str(chosen, "url");
        pf.path = folder + "/" + Json.str(chosen, "filename");
        pf.sha1 = Json.str(Json.obj(chosen, "hashes"), "sha1");
        pf.size = Json.lng(chosen, "size", 0);
        pf.addedAt = System.currentTimeMillis();
        return pf;
    }

    public static JsonObject primaryFile(JsonObject version) {
        JsonArray files = version.getAsJsonArray("files");
        JsonObject chosen = files.get(0).getAsJsonObject();
        for (JsonElement f : files) {
            JsonObject o = f.getAsJsonObject();
            if (o.has("primary") && o.get("primary").getAsBoolean()) return o;
        }
        return chosen;
    }

    public static String folderFor(String projectType) {
        return switch (String.valueOf(projectType)) {
            case "resourcepack" -> "resourcepacks";
            case "shader" -> "shaderpacks";
            case "datapack" -> "datapacks";
            default -> "mods";
        };
    }

    /** Rellena la información para mostrar a partir de la versión y el proyecto de Modrinth. */
    public static void apply(PackFile f, JsonObject version, JsonObject project, String owner) {
        if (version != null) {
            f.modrinthVersion = Json.str(version, "id");
            f.version = Json.str(version, "version_number");
            JsonArray ls = Json.arr(version, "loaders");
            if (ls != null) {
                List<String> names = new ArrayList<>();
                for (JsonElement l : ls) {
                    String n = loaderName(l.getAsString());
                    if (n != null && !names.contains(n)) names.add(n);
                }
                if (!names.isEmpty()) f.loaders = names;
            }
        }
        if (project != null) {
            f.modrinthProject = Json.str(project, "id");
            f.title = Json.str(project, "title");
            f.modId = Json.str(project, "slug");
            f.description = Json.str(project, "description");
            f.iconUrl = Json.str(project, "icon_url");
            String type = Json.str(project, "project_type");
            f.projectUrl = "https://modrinth.com/" + (type == null ? "mod" : type) + "/" + f.modId;
        }
        if (owner != null) f.author = owner;
        f.metaChecked = true;
    }

    private static String loaderName(String id) {
        return switch (id) {
            case "fabric" -> "Fabric";
            case "neoforge" -> "NeoForge";
            case "forge" -> "Forge";
            case "quilt" -> "Quilt";
            case "iris" -> "Iris";
            case "optifine" -> "OptiFine";
            case "canvas" -> "Canvas";
            default -> null;
        };
    }

    private static String owner(String projectId) {
        try {
            return ownerOf(Http.getJson(API + "project/" + enc(projectId) + "/members").getAsJsonArray());
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static String ownerOf(JsonArray members) {
        String first = null;
        for (JsonElement m : members) {
            JsonObject o = m.getAsJsonObject();
            String name = Json.str(Json.obj(o, "user"), "username");
            if (first == null) first = name;
            boolean isOwner = (o.has("is_owner") && o.get("is_owner").getAsBoolean()) || "Owner".equalsIgnoreCase(Json.str(o, "role"));
            if (isOwner) return name;
        }
        return first;
    }

    // ------------------------------------------------------------------ identificar por sha1

    /**
     * Busca en Modrinth los archivos por su sha1 y rellena título, versión, autor, icono y enlace.
     * Los que no estén en Modrinth quedan igual.
     */
    public static void identify(Collection<PackFile> files) throws IOException {
        Map<String, List<PackFile>> byHash = new LinkedHashMap<>();
        for (PackFile f : files) {
            if (f.sha1 != null && !f.sha1.isBlank()) byHash.computeIfAbsent(f.sha1.toLowerCase(), k -> new ArrayList<>()).add(f);
        }
        if (byHash.isEmpty()) return;
        Map<String, JsonObject> versions = new HashMap<>();
        List<String> hashes = new ArrayList<>(byHash.keySet());
        for (int i = 0; i < hashes.size(); i += 200) {
            JsonObject body = new JsonObject();
            body.add("hashes", array(hashes.subList(i, Math.min(hashes.size(), i + 200))));
            body.addProperty("algorithm", "sha1");
            JsonObject res = Http.postJson(API + "version_files", body).getAsJsonObject();
            for (String k : res.keySet()) versions.put(k.toLowerCase(), res.getAsJsonObject(k));
        }
        if (versions.isEmpty()) return;

        Set<String> projectIds = new HashSet<>();
        for (JsonObject v : versions.values()) projectIds.add(Json.str(v, "project_id"));
        Map<String, JsonObject> projects = projects(projectIds);
        Map<String, String> owners = owners(projects.values());

        for (Map.Entry<String, JsonObject> e : versions.entrySet()) {
            JsonObject v = e.getValue();
            JsonObject p = projects.get(Json.str(v, "project_id"));
            for (PackFile f : byHash.getOrDefault(e.getKey(), List.of())) {
                String keepTitle = f.title;
                apply(f, v, p, p == null ? null : owners.get(Json.str(p, "team")));
                if (p == null && keepTitle != null) f.title = keepTitle;
            }
        }
    }

    private static Map<String, JsonObject> projects(Set<String> ids) throws IOException {
        Map<String, JsonObject> out = new HashMap<>();
        List<String> list = new ArrayList<>(ids);
        for (int i = 0; i < list.size(); i += 100) {
            String q = array(list.subList(i, Math.min(list.size(), i + 100))).toString();
            for (JsonElement e : Http.getJson(API + "projects?ids=" + enc(q)).getAsJsonArray()) {
                JsonObject o = e.getAsJsonObject();
                out.put(Json.str(o, "id"), o);
            }
        }
        return out;
    }

    private static Map<String, String> owners(Collection<JsonObject> projects) {
        Map<String, String> out = new HashMap<>();
        List<String> teams = new ArrayList<>();
        for (JsonObject p : projects) if (Json.str(p, "team") != null) teams.add(Json.str(p, "team"));
        try {
            for (int i = 0; i < teams.size(); i += 100) {
                String q = array(teams.subList(i, Math.min(teams.size(), i + 100))).toString();
                for (JsonElement t : Http.getJson(API + "teams?ids=" + enc(q)).getAsJsonArray()) {
                    JsonArray members = t.getAsJsonArray();
                    if (members.isEmpty()) continue;
                    out.put(Json.str(members.get(0).getAsJsonObject(), "team_id"), ownerOf(members));
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // el autor es opcional
        }
        return out;
    }

    // ------------------------------------------------------------------ actualizaciones

    /** Una actualización disponible para un archivo de la instancia. */
    public record Update(PackFile current, PackFile replacement) {}

    /** Busca la versión más nueva de cada archivo que esté en Modrinth. */
    public static List<Update> updates(Collection<PackFile> files, String mc, LoaderType loader) throws IOException {
        List<Update> out = new ArrayList<>();
        for (PackFile.Category c : new PackFile.Category[]{PackFile.Category.MODS, PackFile.Category.RESOURCEPACKS,
                PackFile.Category.SHADERS}) {
            Map<String, PackFile> byHash = new LinkedHashMap<>();
            for (PackFile f : files) {
                if (f.category() == c && f.sha1 != null && !f.sha1.isBlank()) byHash.put(f.sha1.toLowerCase(), f);
            }
            if (byHash.isEmpty()) continue;
            List<String> loaders = switch (c) {
                case MODS -> loader == null || loader == LoaderType.VANILLA ? List.of() : List.of(loader.modrinthName());
                case RESOURCEPACKS -> List.of("minecraft");
                default -> List.of("iris", "optifine", "canvas", "vanilla");
            };
            JsonObject body = new JsonObject();
            body.add("hashes", array(new ArrayList<>(byHash.keySet())));
            body.addProperty("algorithm", "sha1");
            if (!loaders.isEmpty()) body.add("loaders", array(loaders));
            body.add("game_versions", array(List.of(mc)));
            JsonObject res = Http.postJson(API + "version_files/update", body).getAsJsonObject();
            for (String hash : res.keySet()) {
                PackFile cur = byHash.get(hash.toLowerCase());
                if (cur == null) continue;
                JsonObject v = res.getAsJsonObject(hash);
                PackFile next = fromVersion(v, c.folder);
                if (next.sha1 == null || next.sha1.equalsIgnoreCase(cur.sha1)) continue;
                PackFile merged = cur.copy();
                merged.source = PackFile.Source.URL;
                merged.url = next.url;
                merged.path = next.path;
                merged.sha1 = next.sha1;
                merged.size = next.size;
                merged.localFile = null;
                merged.pendingSource = null;
                merged.addedAt = System.currentTimeMillis();
                apply(merged, v, null, null);
                out.add(new Update(cur, merged));
            }
        }
        return out;
    }

    private static JsonArray array(List<String> values) {
        JsonArray a = new JsonArray();
        for (String v : values) a.add(new JsonPrimitive(v));
        return a;
    }

    private static String enc(String s) { return URLEncoder.encode(s, StandardCharsets.UTF_8); }
}
