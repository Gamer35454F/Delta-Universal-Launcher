package mclauncher.util;

import java.awt.Desktop;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;

/**
 * Abrir carpetas, archivos y enlaces con el programa del sistema. En Linux, {@link Desktop} solo funciona con algunas
 * bibliotecas de GNOME (en KDE, Hyprland, i3... suele fallar), así que primero se usa xdg-open, que está en todos.
 */
public final class SystemOpen {
    private SystemOpen() {}

    public static void path(Path p) throws IOException {
        if (xdg(p.toAbsolutePath().toString())) return;
        Desktop.getDesktop().open(p.toFile());
    }

    public static void link(String url) throws IOException {
        if (xdg(url)) return;
        Desktop.getDesktop().browse(URI.create(url));
    }

    private static boolean xdg(String what) {
        if (!OsInfo.isLinux()) return false;
        try {
            new ProcessBuilder("xdg-open", what).redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            return true;
        } catch (IOException e) {
            return false; // sin xdg-utils: se intenta con Java
        }
    }
}
