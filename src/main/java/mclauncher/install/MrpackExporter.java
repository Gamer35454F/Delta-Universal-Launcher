package mclauncher.install;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import mclauncher.AppPaths;
import mclauncher.db.InstanceRepository;
import mclauncher.model.Instance;
import mclauncher.model.LoaderType;
import mclauncher.model.PackFile;
import mclauncher.util.Hashing;
import mclauncher.util.Http;
import mclauncher.util.Json;
import mclauncher.util.ProgressListener;

import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Exporta una instancia como modpack de Modrinth (.mrpack): los archivos de Modrinth/GitHub van como
 * descargas en modrinth.index.json y el resto (subidos, configs...) dentro de overrides/.
 */
public final class MrpackExporter {
    /** Dominios que el formato .mrpack permite como descarga. */
    private static final Set<String> ALLOWED_HOSTS = Set.of("cdn.modrinth.com", "github.com",
            "raw.githubusercontent.com", "gitlab.com");

    private MrpackExporter() {}

    public static void export(Instance inst, InstanceRepository repo, Path out, ProgressListener l) throws IOException {
        JsonObject index = new JsonObject();
        index.addProperty("formatVersion", 1);
        index.addProperty("game", "minecraft");
        index.addProperty("versionId", String.valueOf(inst.packVersion));
        index.addProperty("name", inst.name);
        if (inst.description != null && !inst.description.isBlank()) index.addProperty("summary", inst.description);
        JsonArray files = new JsonArray();
        JsonObject deps = new JsonObject();
        deps.addProperty("minecraft", inst.mcVersion);
        if (inst.loader != null && inst.loader != LoaderType.VANILLA) {
            String key = switch (inst.loader) {
                case FABRIC -> "fabric-loader";
                case FORGE -> "forge";
                case NEOFORGE -> "neoforge";
                default -> null;
            };
            if (key != null) deps.addProperty(key, inst.loaderVersion);
        }

        Path cache = AppPaths.cache().resolve("files");
        Files.createDirectories(cache);
        Path tmp = out.resolveSibling(out.getFileName() + ".part");
        int done = 0;
        try (OutputStream os = Files.newOutputStream(tmp); ZipOutputStream zip = new ZipOutputStream(os)) {
            for (PackFile f : inst.files) {
                l.status("Exportando " + f.fileName() + "...");
                l.progress(done++, inst.files.size());
                String rel = PackFile.normalizePath(f.path);
                if (rel == null) continue;
                Path local;
                if (f.source == PackFile.Source.LOCAL) {
                    local = repo.localFile(inst, f);
                } else {
                    local = cache.resolve(f.sha1 != null ? f.sha1.toLowerCase() : Hashing.sha1(f.url));
                    if (!Hashing.matches(local, f.sha1) || !Files.isRegularFile(local)) Http.download(f.url, local, f.sha1, f.size);
                }
                if (!Files.isRegularFile(local)) throw new IOException("Falta el archivo " + f.path);

                if (f.source == PackFile.Source.URL && allowed(f.url) && !f.onlyIfMissing) {
                    JsonObject entry = new JsonObject();
                    entry.addProperty("path", rel);
                    JsonObject hashes = new JsonObject();
                    hashes.addProperty("sha1", f.sha1 != null ? f.sha1 : Hashing.sha1(local));
                    hashes.addProperty("sha512", Hashing.sha512(local));
                    entry.add("hashes", hashes);
                    JsonArray urls = new JsonArray();
                    urls.add(f.url);
                    entry.add("downloads", urls);
                    entry.addProperty("fileSize", Files.size(local));
                    files.add(entry);
                } else {
                    zip.putNextEntry(new ZipEntry("overrides/" + rel));
                    Files.copy(local, zip);
                    zip.closeEntry();
                }
            }
            index.add("files", files);
            index.add("dependencies", deps);
            zip.putNextEntry(new ZipEntry("modrinth.index.json"));
            zip.write(Json.GSON.toJson(index).getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        } catch (IOException | RuntimeException e) {
            Files.deleteIfExists(tmp);
            throw e;
        }
        Files.move(tmp, out, StandardCopyOption.REPLACE_EXISTING);
        l.progress(1, 1);
        l.status("Exportado");
    }

    private static boolean allowed(String url) {
        try {
            String host = URI.create(url).getHost();
            return host != null && ALLOWED_HOSTS.contains(host.toLowerCase(Locale.ROOT)) && url.startsWith("https://");
        } catch (RuntimeException e) {
            return false;
        }
    }
}
