package mclauncher.install;

import mclauncher.model.Instance;
import mclauncher.model.PackFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/** Qué carpetas de la instancia del jugador se dejan exactamente como el pack ("carpetas limpias"). */
public final class CleanFolders {
    /** En cleanFolders: todas las carpetas de la instancia menos las protegidas. */
    public static final String ALL = "*";

    /**
     * Nunca se vacían con "todas": mundos, capturas, registros y, por si la carpeta elegida es la
     * .minecraft del launcher oficial, sus versiones, librerías y Java.
     */
    public static final Set<String> PROTECTED = Set.of(
            "saves", "screenshots", "logs", "crash-reports", "backups",
            "versions", "libraries", "assets", "runtime", "natives", "bin",
            "server-resource-packs");

    private CleanFolders() {}

    public static boolean all(Instance inst) {
        return inst.cleanFolders != null && inst.cleanFolders.contains(ALL);
    }

    /** Carpetas (rutas relativas) a limpiar en esa instancia del jugador. */
    public static List<String> resolve(Instance inst, Path base) throws IOException {
        Map<String, String> out = new LinkedHashMap<>();
        if (inst.cleanFolders == null) return List.of();
        for (String f : inst.cleanFolders) {
            if (ALL.equals(f)) continue;
            String rel = PackFile.normalizePath(f);
            if (rel != null) out.putIfAbsent(rel.toLowerCase(Locale.ROOT), rel);
        }
        if (all(inst) && Files.isDirectory(base)) {
            try (Stream<Path> s = Files.list(base)) {
                for (Path p : s.filter(Files::isDirectory).toList()) {
                    String name = p.getFileName().toString();
                    String low = name.toLowerCase(Locale.ROOT);
                    if (name.startsWith(".") || PROTECTED.contains(low)) continue;
                    out.putIfAbsent(low, name);
                }
            }
            // Las del pack aunque aún no existan (se crean al colocar la sesión).
            for (String s : StreamSession.STREAMED) out.putIfAbsent(s, s);
        }
        return new ArrayList<>(out.values());
    }
}
