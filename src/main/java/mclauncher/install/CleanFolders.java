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

    /**
     * Archivos del loader que nunca se apartan aunque no sean del pack: NeoForge/Forge los leen al arrancar y, si
     * faltan, los vuelven a crear a la vez que la ventana de carga los lee, y el juego se cierra con un error
     * (NullPointerException en FMLConfig).
     */
    public static final Set<String> LOADER_FILES = Set.of(
            "config/fml.toml", "config/neoforge-client.toml", "config/neoforge-common.toml",
            "config/forge-client.toml", "config/forge-common.toml", "config/fabric/indigo-renderer.properties");

    /** En mods, resourcepacks y shaderpacks solo se quitan los archivos sueltos, no las carpetas que crean los mods. */
    public static boolean looseOnly(String relFolder) {
        return StreamSession.STREAMED.contains(relFolder.replace('\\', '/').toLowerCase(Locale.ROOT));
    }

    /** true si ese archivo (ruta relativa) se deja siempre donde está. */
    public static boolean keep(String rel) {
        return LOADER_FILES.contains(rel.replace('\\', '/').toLowerCase(Locale.ROOT));
    }

    private CleanFolders() {}

    public static boolean all(Instance inst) {
        return inst.cleanFolders != null && inst.cleanFolders.contains(ALL);
    }

    /**
     * Nunca se limpian, aunque la instancia las ponga: lo protegido y config (ahí guardan sus ajustes el juego y los
     * mods; los configs de la instancia se siguen poniendo igual).
     */
    static boolean neverClean(String rel) {
        String first = rel.replace('\\', '/').split("/", 2)[0].toLowerCase(Locale.ROOT);
        return first.equals("config") || PROTECTED.contains(first);
    }

    /** Carpetas (rutas relativas) a limpiar en esa instancia del jugador. */
    public static List<String> resolve(Instance inst, Path base) throws IOException {
        Map<String, String> out = new LinkedHashMap<>();
        if (inst.cleanFolders == null) return List.of();
        for (String f : inst.cleanFolders) {
            if (ALL.equals(f)) continue;
            String rel = PackFile.normalizePath(f);
            if (rel != null && !neverClean(rel)) out.putIfAbsent(rel.toLowerCase(Locale.ROOT), rel);
        }
        // «Todas»: mods, resource packs y shaders, que es donde lo ajeno cambia el juego. Lo que el juego y los mods
        // crean solos (ajustes en config, carpetas de shaders descomprimidos...) se deja: si no, se perderían los
        // ajustes del jugador en cada reparación.
        if (all(inst)) for (String s : StreamSession.STREAMED) out.putIfAbsent(s, s);
        return new ArrayList<>(out.values());
    }
}
