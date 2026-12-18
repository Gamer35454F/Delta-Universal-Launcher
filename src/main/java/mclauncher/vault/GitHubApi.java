package mclauncher.vault;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import mclauncher.AppPaths;
import mclauncher.util.Json;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.StringJoiner;

/** Llamadas HTTPS a GitHub. El token (si hay) solo vive en memoria y solo se envía a la API de GitHub. */
final class GitHubApi {
    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(20))
            .build();
    private static final String UA = AppPaths.APP_NAME.replace(' ', '-') + "/" + AppPaths.APP_VERSION;

    record Response(int status, byte[] body) {
        JsonElement json() throws IOException {
            try {
                return Json.parse(new String(body, StandardCharsets.UTF_8));
            } catch (RuntimeException e) {
                throw new IOException("Respuesta no válida de GitHub (HTTP " + status + ")");
            }
        }

        String text() { return new String(body, StandardCharsets.UTF_8); }
    }

    private GitHubApi() {}

    static Response send(String method, String url, String token, JsonElement body) throws IOException {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url))
                .header("User-Agent", UA)
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .timeout(Duration.ofMinutes(2));
        if (token != null) b.header("Authorization", "Bearer " + token);
        HttpRequest.BodyPublisher pub = body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8);
        if (body != null) b.header("Content-Type", "application/json");
        b.method(method, pub);
        return execute(b.build(), url);
    }

    /** POST de formulario (inicio de sesión por código de dispositivo). */
    static Response form(String url, Map<String, String> fields) throws IOException {
        StringJoiner j = new StringJoiner("&");
        for (Map.Entry<String, String> e : fields.entrySet()) {
            j.add(URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8));
        }
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .header("User-Agent", UA)
                .header("Accept", "application/json")
                .header("Content-Type", "application/x-www-form-urlencoded")
                .timeout(Duration.ofSeconds(30))
                .POST(HttpRequest.BodyPublishers.ofString(j.toString()))
                .build();
        return execute(req, url);
    }

    /** GET sin token (archivos públicos). */
    static Response get(String url) throws IOException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url)).header("User-Agent", UA).timeout(Duration.ofMinutes(5)).GET().build();
        return execute(req, url);
    }

    private static Response execute(HttpRequest req, String url) throws IOException {
        try {
            HttpResponse<byte[]> res = CLIENT.send(req, HttpResponse.BodyHandlers.ofByteArray());
            return new Response(res.statusCode(), res.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("Cancelado");
        } catch (IOException e) {
            throw new IOException("Sin conexión con GitHub (" + URI.create(url).getHost() + "): " + e.getMessage(), e);
        }
    }

    /** Mensaje de error legible a partir de una respuesta de GitHub. */
    static IOException error(String what, Response r) {
        String msg = "";
        try {
            JsonElement j = r.json();
            if (j.isJsonObject() && j.getAsJsonObject().has("message")) msg = j.getAsJsonObject().get("message").getAsString();
        } catch (IOException ignored) {
            // sin mensaje
        }
        String hint = switch (r.status()) {
            case 401 -> " La sesión de GitHub no es válida o caducó.";
            case 403 -> " Tu cuenta no tiene permiso para esto.";
            case 404 -> " No se encontró (o tu cuenta no tiene acceso).";
            case 409 -> " Hubo un cambio a la vez; vuelve a intentarlo.";
            case 422 -> " GitHub rechazó los datos.";
            default -> "";
        };
        return new IOException(what + ": HTTP " + r.status() + (msg.isEmpty() ? "" : " (" + msg + ")") + "." + hint);
    }

    static JsonObject obj(JsonElement e) throws IOException {
        if (e == null || !e.isJsonObject()) throw new IOException("Respuesta inesperada de GitHub");
        return e.getAsJsonObject();
    }
}
