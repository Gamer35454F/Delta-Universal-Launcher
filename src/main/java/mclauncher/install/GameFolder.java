package mclauncher.install;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * La carpeta del juego que elige el jugador (la de su instancia en CurseForge, Modrinth, Prism, la .minecraft...).
 * Se reconoce por sus carpetas (mods, config, resourcepacks...). Si eligió la carpeta de fuera de una instancia de
 * Prism/MultiMC, se usa la «.minecraft» o «minecraft» de dentro.
 */
public final class GameFolder {
    private GameFolder() {}

    /** Carpetas y archivos típicos de una carpeta de Minecraft. */
    public static final List<String> KNOWN = List.of("mods", "config", "resourcepacks", "shaderpacks", "datapacks",
            "saves", "screenshots", "crash-reports", "logs", "defaultconfigs", "kubejs", "options.txt");

    /** La carpeta donde se instala de verdad. */
    public static Path resolve(Path chosen) {
        if (chosen == null || !found(chosen).isEmpty()) return chosen;
        for (String inner : new String[]{".minecraft", "minecraft"}) {
            Path p = chosen.resolve(inner);
            if (Files.isDirectory(p)) return p;
        }
        return chosen;
    }

    /**
     * Dónde empezar a buscar en Linux: están en carpetas ocultas que cuesta encontrar. null en los demás sistemas (el
     * explorador recuerda la última) o si no hay ninguna.
     */
    public static Path usual() {
        return mclauncher.util.OsInfo.isLinux() ? usual(Path.of(System.getProperty("user.home")), System.getenv("XDG_DATA_HOME")) : null;
    }

    static Path usual(Path home, String xdgData) {
        Path data = xdgData == null || xdgData.isBlank() ? home.resolve(".local/share") : Path.of(xdgData);
        Path flatpak = home.resolve(".var/app");
        for (Path p : new Path[]{
                data.resolve("PrismLauncher/instances"),
                flatpak.resolve("org.prismlauncher.PrismLauncher/data/PrismLauncher/instances"),
                data.resolve("ModrinthApp/profiles"),
                flatpak.resolve("com.modrinth.ModrinthApp/data/ModrinthApp/profiles"),
                home.resolve("Documents/curseforge/minecraft/Instances"),
                data.resolve("multimc/instances"),
                home.resolve(".minecraft"),
                flatpak.resolve("com.mojang.Minecraft/.minecraft")}) {
            if (Files.isDirectory(p)) return p;
        }
        return null;
    }

    /** Qué carpetas de Minecraft tiene (vacío = no parece una carpeta del juego). */
    public static List<String> found(Path dir) {
        List<String> out = new ArrayList<>();
        if (dir == null || !Files.isDirectory(dir)) return out;
        for (String k : KNOWN) if (Files.exists(dir.resolve(k))) out.add(k);
        return out;
    }
}
