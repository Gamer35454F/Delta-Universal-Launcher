package mclauncher;

import java.nio.file.Path;

/** Rutas y constantes del launcher. Cambia APP_NAME para renombrarlo. */
public final class AppPaths {
    public static final String APP_NAME = "Instance Launcher";
    public static final String APP_VERSION = mclauncher.update.Version.NAME;

    private static final Path ROOT = resolveRoot();

    private AppPaths() {}

    private static Path resolveRoot() {
        String override = System.getProperty("launcher.data");
        if (override != null && !override.isBlank()) return Path.of(override).toAbsolutePath();
        String appData = System.getenv("APPDATA");
        Path base = appData != null ? Path.of(appData) : Path.of(System.getProperty("user.home"));
        return base.resolve(".instancelauncher");
    }

    /** Carpeta de datos del launcher (%APPDATA%\.instancelauncher). */
    public static Path root() { return ROOT; }

    /** Base de datos local de instancias. */
    public static Path databaseFile() { return ROOT.resolve("database").resolve("instances.json"); }

    /** Archivos locales subidos a una instancia (mods, configs...). */
    public static Path storage(String instanceId) { return ROOT.resolve("storage").resolve(instanceId); }

    /** Iconos de las instancias (PNG). */
    public static Path icons() { return ROOT.resolve("icons"); }

    /** Carpeta de instalación propuesta para una instancia. */
    public static Path defaultInstanceDir(String instanceName) {
        String safe = instanceName == null ? "instancia" : instanceName.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
        return ROOT.resolve("instancias").resolve(safe.isEmpty() ? "instancia" : safe);
    }

    public static Path settingsFile() { return ROOT.resolve("settings.json"); }

    /** Runtimes de Java que descargaban versiones anteriores para los instaladores de Forge (ya no se usan). */
    public static Path runtimes() { return ROOT.resolve("runtime"); }

    public static Path cache() { return ROOT.resolve("cache"); }

    public static Path logs() { return ROOT.resolve("logs"); }
}
