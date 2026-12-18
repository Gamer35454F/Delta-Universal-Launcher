package mclauncher.util;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Argumentos de Java escritos por el jugador. Se quitan los que pueden ejecutar programas o cargar código
 * ajeno al juego (agentes, comandos al fallar, archivos de argumentos...).
 */
public final class JvmArgs {
    private JvmArgs() {}

    private static final String[] BLOCKED = {
            "-javaagent", "-agentlib", "-agentpath",
            "-xx:onerror", "-xx:onoutofmemoryerror",
            "-xbootclasspath", "-djava.system.class.loader", "-djava.security.manager",
            "-xx:+enabledynamicagentloading", "--patch-module", "--upgrade-module-path",
    };

    /** Separa por espacios respetando comillas: {@code -Dx="a b"} es un solo argumento. */
    public static List<String> split(String args) {
        List<String> out = new ArrayList<>();
        if (args == null) return out;
        StringBuilder cur = new StringBuilder();
        boolean quoted = false;
        for (char c : args.trim().toCharArray()) {
            if (c == '"') quoted = !quoted;
            if (Character.isWhitespace(c) && !quoted) {
                if (!cur.isEmpty()) out.add(cur.toString());
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        if (!cur.isEmpty()) out.add(cur.toString());
        return out;
    }

    public static boolean blocked(String arg) {
        String a = arg.toLowerCase(Locale.ROOT);
        if (a.startsWith("@")) return true; // @archivo: argumentos leídos de un archivo
        if (a.startsWith("-xmx") || a.startsWith("-xms")) return true; // la RAM se elige aparte
        for (String b : BLOCKED) if (a.startsWith(b)) return true;
        return false;
    }

    /** Los argumentos sin los peligrosos. */
    public static String sanitize(String args) {
        List<String> keep = new ArrayList<>();
        for (String a : split(args)) if (!blocked(a)) keep.add(a);
        return String.join(" ", keep);
    }

    /** Los argumentos que se quitarían (para avisar al jugador). */
    public static List<String> removed(String args) {
        List<String> out = new ArrayList<>();
        for (String a : split(args)) if (blocked(a)) out.add(a);
        return out;
    }
}
