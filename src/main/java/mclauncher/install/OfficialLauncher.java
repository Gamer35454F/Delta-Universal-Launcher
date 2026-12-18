package mclauncher.install;

import com.google.gson.JsonObject;
import mclauncher.model.Instance;
import mclauncher.model.Settings;
import mclauncher.util.Json;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * Perfil opcional de la instancia en el launcher oficial (launcher_profiles.json).
 * El launcher no abre ningún juego: el jugador lo inicia desde el launcher que quiera.
 */
public final class OfficialLauncher {
    private OfficialLauncher() {}

    /** Id del perfil: 32 caracteres hex, como los que crea el launcher oficial. */
    public static String profileKey(Instance inst) {
        return inst.id.replace("-", "").toLowerCase();
    }

    /** Crea o actualiza el perfil y lo marca como último usado para que salga seleccionado. */
    public static void writeProfile(Path root, Instance inst, Settings settings, String versionId,
                                    String iconDataUri) throws IOException {
        Settings.LocalInstance local = settings.local(inst.id);
        int ram = settings.ramFor(inst);
        StringBuilder javaArgs = new StringBuilder("-Xmx" + ram + "M -Xms" + Math.min(ram, 1024) + "M");
        // Los de la instancia en la base de datos, los generales de esta PC y los propios de la instancia,
        // siempre sin los argumentos peligrosos.
        for (String extra : new String[]{inst.extraJvmArgs, settings.defaultJvmArgs, local.jvmArgs}) {
            String safe = mclauncher.util.JvmArgs.sanitize(extra);
            if (!safe.isEmpty()) javaArgs.append(' ').append(safe);
        }

        String now = Instant.now().truncatedTo(ChronoUnit.MILLIS).toString();
        for (Path file : profileFiles(root)) {
            JsonObject doc = Files.isRegularFile(file) ? Json.readObject(file) : new JsonObject();
            backupOnce(file);
            JsonObject profiles = Json.obj(doc, "profiles");
            if (profiles == null) {
                profiles = new JsonObject();
                doc.add("profiles", profiles);
            }
            String key = profileKey(inst);
            JsonObject p = Json.obj(profiles, key);
            if (p == null) {
                p = new JsonObject();
                p.addProperty("created", now);
                profiles.add(key, p);
            }
            p.addProperty("name", inst.name);
            p.addProperty("type", "custom");
            p.addProperty("lastVersionId", versionId);
            p.addProperty("gameDir", local.gameDir);
            p.addProperty("javaArgs", javaArgs.toString());
            p.addProperty("lastUsed", now);
            if (iconDataUri != null) p.addProperty("icon", iconDataUri);
            int[] size = settings.resolutionFor(inst);
            if (size != null) {
                JsonObject res = new JsonObject();
                res.addProperty("width", size[0]);
                res.addProperty("height", size[1]);
                p.add("resolution", res);
            } else {
                p.remove("resolution");
            }
            Json.write(file, doc);
        }
    }

    /** Quita el perfil de la instancia (al eliminarla). */
    public static void removeProfile(Path root, Instance inst) throws IOException {
        for (Path file : profileFiles(root)) {
            if (!Files.isRegularFile(file)) continue;
            JsonObject doc = Json.readObject(file);
            JsonObject profiles = Json.obj(doc, "profiles");
            if (profiles != null && profiles.remove(profileKey(inst)) != null) Json.write(file, doc);
        }
    }

    private static List<Path> profileFiles(Path root) {
        List<Path> files = new ArrayList<>();
        files.add(root.resolve("launcher_profiles.json"));
        Path store = root.resolve("launcher_profiles_microsoft_store.json");
        if (Files.isRegularFile(store)) files.add(store);
        return files;
    }

    /** Copia de seguridad del archivo original del jugador antes de tocarlo por primera vez. */
    private static void backupOnce(Path file) throws IOException {
        Path bak = file.resolveSibling(file.getFileName() + ".antes-instancelauncher.bak");
        if (Files.isRegularFile(file) && !Files.exists(bak)) Files.copy(file, bak, StandardCopyOption.COPY_ATTRIBUTES);
    }
}
