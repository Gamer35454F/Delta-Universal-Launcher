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

    /** Qué carpetas de Minecraft tiene (vacío = no parece una carpeta del juego). */
    public static List<String> found(Path dir) {
        List<String> out = new ArrayList<>();
        if (dir == null || !Files.isDirectory(dir)) return out;
        for (String k : KNOWN) if (Files.exists(dir.resolve(k))) out.add(k);
        return out;
    }
}
