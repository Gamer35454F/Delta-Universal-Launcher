package mclauncher.util;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import mclauncher.AppPaths;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;

public final class Http {
    private static final int ATTEMPTS = 3;
    private static final String USER_AGENT = AppPaths.APP_NAME.replace(' ', '-') + "/" + AppPaths.APP_VERSION;
    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(20))
            .build();

    private Http() {}

    /**
     * Cómo se nombra una dirección en los mensajes: solo el sitio, nunca la ruta (diría qué mod es), y nada que
     * diga dónde está el contenido del launcher.
     */
    static String where(String url) {
        try {
            String host = java.net.URI.create(url).getHost();
            if (host == null || host.toLowerCase(java.util.Locale.ROOT).contains("git")) return "el servidor";
            return host;
        } catch (RuntimeException e) {
            return "el servidor";
        }
    }

    /** Quita de un mensaje direcciones web y nombres de servidor de GitHub (los jugadores no deben verlos). */
    public static String scrub(String s) {
        if (s == null) return "";
        String out = s.replaceAll("(?i)\\bhttps?://[^\\s)]+", "")
                .replaceAll("(?i)([\\w-]+\\.)*[\\w-]*git[\\w-]*(\\.[\\w-]+)+", "")
                .replaceAll("\\(\\s*\\)", "")
                .replaceAll("(?i)\\bgit\\s*hub\\b", "el servidor")
                .replaceAll(":\\s*null\\b", "")
                .replaceAll("\\s+([:,.)])", "$1")
                .replaceAll("\\s{2,}", " ").trim();
        return out.replaceAll("[\\s(:;,.-]+$", "").trim();
    }

    private static HttpRequest request(String url) {
        return HttpRequest.newBuilder(URI.create(url))
                .header("User-Agent", USER_AGENT)
                .timeout(Duration.ofMinutes(5))
                .GET().build();
    }

    public static String getString(String url) throws IOException {
        IOException last = null;
        for (int attempt = 1; attempt <= ATTEMPTS; attempt++) {
            try {
                HttpResponse<String> res = CLIENT.send(request(url), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (res.statusCode() == 200) return res.body();
                last = new IOException("HTTP " + res.statusCode() + " al pedir " + where(url));
                if (res.statusCode() == 404) break;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new InterruptedIOException("Cancelado");
            } catch (IOException e) {
                last = new IOException("Error de red con " + where(url) + ": " + scrub(e.getMessage()), e);
            }
            backoff(attempt);
        }
        throw last;
    }

    public static JsonElement getJson(String url) throws IOException {
        try {
            return Json.parse(getString(url));
        } catch (RuntimeException e) {
            throw new IOException("Respuesta JSON inválida de " + where(url), e);
        }
    }

    public static JsonObject getJsonObject(String url) throws IOException {
        JsonElement el = getJson(url);
        if (!el.isJsonObject()) throw new IOException("Se esperaba un objeto JSON de " + where(url));
        return el.getAsJsonObject();
    }

    /** POST con cuerpo JSON; devuelve la respuesta como JSON. */
    public static JsonElement postJson(String url, JsonElement body) throws IOException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .header("User-Agent", USER_AGENT)
                .header("Content-Type", "application/json")
                .timeout(Duration.ofMinutes(2))
                .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8))
                .build();
        IOException last = null;
        for (int attempt = 1; attempt <= ATTEMPTS; attempt++) {
            try {
                HttpResponse<String> res = CLIENT.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (res.statusCode() == 200) return Json.parse(res.body());
                last = new IOException("HTTP " + res.statusCode() + " al pedir " + where(url));
                if (res.statusCode() >= 400 && res.statusCode() < 500) break;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new InterruptedIOException("Cancelado");
            } catch (IOException e) {
                last = new IOException("Error de red con " + where(url) + ": " + scrub(e.getMessage()), e);
            } catch (RuntimeException e) {
                throw new IOException("Respuesta JSON inválida de " + where(url), e);
            }
            backoff(attempt);
        }
        throw last;
    }

    /**
     * Descarga a un archivo .part y lo mueve al destino solo si llegó completo
     * y el sha1 (si se conoce) coincide.
     */
    public static void download(String url, Path target, String sha1, long size) throws IOException {
        if (url == null || url.isBlank()) throw new IOException("Sin URL para descargar " + target.getFileName());
        Files.createDirectories(target.toAbsolutePath().getParent());
        Path tmp = target.resolveSibling(target.getFileName() + ".part");
        IOException last = null;
        for (int attempt = 1; attempt <= ATTEMPTS; attempt++) {
            try {
                HttpResponse<Path> res = CLIENT.send(request(url), HttpResponse.BodyHandlers.ofFile(tmp));
                if (res.statusCode() != 200) {
                    last = new IOException("HTTP " + res.statusCode() + " al descargar " + where(url));
                    if (res.statusCode() == 404) break;
                } else if (size > 0 && Files.size(tmp) != size) {
                    last = new IOException("Tamaño incorrecto en " + where(url) + " (" + Files.size(tmp) + " de " + size + ")");
                } else if (sha1 != null && !sha1.isBlank() && !sha1.equalsIgnoreCase(Hashing.sha1(tmp))) {
                    last = new IOException("El sha1 no coincide en " + where(url));
                } else {
                    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
                    return;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                Files.deleteIfExists(tmp);
                throw new InterruptedIOException("Cancelado");
            } catch (IOException e) {
                last = new IOException("Error de red con " + where(url) + ": " + scrub(e.getMessage()), e);
            }
            Files.deleteIfExists(tmp);
            backoff(attempt);
        }
        Files.deleteIfExists(tmp);
        throw last;
    }

    private static void backoff(int attempt) throws InterruptedIOException {
        if (attempt >= ATTEMPTS) return;
        try {
            Thread.sleep(700L * attempt);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("Cancelado");
        }
    }
}
