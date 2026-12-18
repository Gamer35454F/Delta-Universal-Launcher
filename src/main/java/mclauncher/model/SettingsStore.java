package mclauncher.model;

import mclauncher.AppPaths;
import mclauncher.util.Json;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;

public final class SettingsStore {
    private SettingsStore() {}

    public static Settings load() {
        Path file = AppPaths.settingsFile();
        if (Files.isRegularFile(file)) {
            try {
                Settings s = Json.read(file, Settings.class);
                if (s != null) {
                    if (s.instances == null) s.instances = new HashMap<>();
                    return s;
                }
            } catch (IOException e) {
                System.err.println("No se pudieron leer los ajustes: " + e.getMessage());
            }
        }
        return new Settings();
    }

    public static synchronized void save(Settings settings) throws IOException {
        Json.write(AppPaths.settingsFile(), settings);
    }
}
