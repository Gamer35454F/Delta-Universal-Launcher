package mclauncher.vault;

import com.google.gson.JsonObject;
import mclauncher.util.Json;

import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Dónde está el contenido en GitHub. Viene en {@code /mclauncher/vault.json} dentro del launcher (o en el archivo
 * de {@code -Dlauncher.vault}). Nada de esto es secreto: dueño, repositorio, rama y carpeta. Sin dueño y repositorio, el launcher funciona como antes, con la base de datos local.
 */
public final class VaultConfig {
    public String owner = "";
    public String repo = "";
    public String branch = "main";
    /** Carpeta de la bóveda dentro del repositorio. */
    public String folder = "vault";
    public String apiBase = "https://api.github.com";
    public String rawBase = "https://raw.githubusercontent.com";
    public String webBase = "https://github.com";

    private static VaultConfig loaded;

    public static synchronized VaultConfig get() {
        if (loaded != null) return loaded;
        VaultConfig c = new VaultConfig();
        try {
            String text = null;
            String override = System.getProperty("launcher.vault");
            if (override != null && !override.isBlank()) {
                text = Files.readString(Path.of(override), StandardCharsets.UTF_8);
            } else {
                try (InputStream in = VaultConfig.class.getResourceAsStream("/mclauncher/vault.json")) {
                    if (in != null) text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                }
            }
            if (text != null) {
                VaultConfig read = Json.GSON.fromJson(text, VaultConfig.class);
                if (read != null) c = read;
            }
        } catch (Exception e) {
            c = new VaultConfig();
        }
        if (!c.secureUrls()) c = new VaultConfig(); // nunca sin HTTPS
        loaded = c;
        return c;
    }

    public boolean configured() {
        return owner != null && !owner.isBlank() && repo != null && !repo.isBlank();
    }

    public String fullName() { return owner + "/" + repo; }

    /** Todas las direcciones tienen que ser HTTPS (solo se permite HTTP con localhost, para las pruebas). */
    boolean secureUrls() {
        for (String u : new String[]{apiBase, rawBase, webBase}) {
            try {
                URI uri = URI.create(u);
                boolean local = "127.0.0.1".equals(uri.getHost()) || "localhost".equals(uri.getHost());
                if (!"https".equals(uri.getScheme()) && !(local && "http".equals(uri.getScheme()))) return false;
            } catch (RuntimeException e) {
                return false;
            }
        }
        return true;
    }

    public JsonObject describe() {
        JsonObject o = new JsonObject();
        o.addProperty("repo", fullName());
        o.addProperty("branch", branch);
        return o;
    }
}
