package mclauncher.update;

import java.io.InputStream;
import java.util.Properties;

/**
 * Versión del código que se está ejecutando (sale de gradle.properties al compilar). {@link #BUILD} es un número que
 * solo sube: una actualización se instala si su número es mayor que el de lo que ya se tiene.
 */
public final class Version {
    public static final String NAME;
    public static final int BUILD;

    static {
        String name = "0.0.0";
        int build = 0;
        try (InputStream in = Version.class.getResourceAsStream("/mclauncher/version.properties")) {
            if (in != null) {
                Properties p = new Properties();
                p.load(in);
                name = p.getProperty("version", name).trim();
                build = Integer.parseInt(p.getProperty("build", "0").trim());
            }
        } catch (Exception ignored) {
            // sin versión: 0 (cualquier actualización es más nueva)
        }
        NAME = name;
        BUILD = build;
    }

    private Version() {}

    /** «0.3.0 (compilación 4)». */
    public static String describe() {
        return NAME + " (compilación " + BUILD + ")";
    }
}
