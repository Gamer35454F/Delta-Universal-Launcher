package mclauncher.mc;

import com.google.gson.JsonObject;
import mclauncher.util.Json;
import mclauncher.util.OsInfo;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** La carpeta .minecraft del launcher oficial (versions/, libraries/, launcher_profiles.json). */
public final class MinecraftRoot {
    private MinecraftRoot() {}

    public static Path defaultMinecraftDir() {
        String appData = System.getenv("APPDATA");
        String home = System.getProperty("user.home");
        if (appData != null) return Path.of(appData, ".minecraft");
        if (OsInfo.isMac()) return Path.of(home, "Library", "Application Support", "minecraft");
        Path normal = Path.of(home, ".minecraft");
        // Launcher oficial instalado con Flatpak
        Path flatpak = Path.of(home, ".var", "app", "com.mojang.Minecraft", ".minecraft");
        return !Files.isDirectory(normal) && Files.isDirectory(flatpak) ? flatpak : normal;
    }

    public static Path versionJar(Path root, String id) { return root.resolve("versions").resolve(id).resolve(id + ".jar"); }

    public static Path versionJson(Path root, String id) { return root.resolve("versions").resolve(id).resolve(id + ".json"); }

    /** ¿Tiene el launcher oficial esa versión de Minecraft? */
    public static boolean hasVersion(Path root, String mcVersion) {
        return Files.isRegularFile(versionJar(root, mcVersion)) || Files.isRegularFile(versionJson(root, mcVersion));
    }

    /** El instalador de Forge/NeoForge exige un launcher_profiles.json en la raíz. */
    public static void ensureLauncherProfiles(Path root) throws IOException {
        if (Files.exists(root.resolve("launcher_profiles.json"))
                || Files.exists(root.resolve("launcher_profiles_microsoft_store.json"))) return;
        JsonObject o = new JsonObject();
        o.add("profiles", new JsonObject());
        Json.write(root.resolve("launcher_profiles.json"), o);
    }
}
