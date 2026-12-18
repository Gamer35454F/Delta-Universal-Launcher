package mclauncher.mc;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import mclauncher.util.Http;
import mclauncher.util.Json;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Lectura de los JSON de versión de Minecraft. */
public final class VersionResolver {
    public static final String VERSION_MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";

    private VersionResolver() {}

    public static JsonObject loadRaw(Path root, String id) throws IOException {
        Path json = MinecraftRoot.versionJson(root, id);
        if (!Files.isRegularFile(json)) fetchVanillaJson(root, id);
        return Json.readObject(json);
    }

    /** Descarga el JSON (no el .jar) de una versión vanilla desde el manifiesto público de Mojang. */
    public static void fetchVanillaJson(Path root, String id) throws IOException {
        JsonObject manifest = Http.getJsonObject(VERSION_MANIFEST);
        for (JsonElement el : manifest.getAsJsonArray("versions")) {
            JsonObject v = el.getAsJsonObject();
            if (id.equals(Json.str(v, "id"))) {
                Http.download(Json.str(v, "url"), MinecraftRoot.versionJson(root, id), Json.str(v, "sha1"), 0);
                return;
            }
        }
        throw new IOException("La versión " + id + " no existe en el manifiesto de Mojang.");
    }
}
