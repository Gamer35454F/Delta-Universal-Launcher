package mclauncher.vault;

import com.google.gson.JsonObject;

import java.io.IOException;
import java.util.Arrays;

/**
 * Sesión de administrador: se abre con usuario y contraseña de una cuenta de administrador de la bóveda. Con ella se
 * descifra el token de escritura de GitHub, que solo vive en memoria y nunca en disco.
 *
 * <p>Caduca a los 5 minutos sin actividad (clics o teclas en el launcher): después hay que volver a escribir la
 * contraseña. Así una sesión olvidada abierta no sirve a nadie.
 */
public final class AdminSession {
    public static final long IDLE_LIMIT_MS = 5 * 60 * 1000;

    public final String username;
    public final Vault.Role role;
    private volatile Vault.Unlocked unlocked;
    private volatile String token;
    /** Problema con el token guardado (caducado, revocado...), o null si funciona. */
    private volatile String tokenProblem;
    private volatile long lastActivity = System.currentTimeMillis();

    private AdminSession(Vault.Unlocked u, String token, String tokenProblem) {
        this.username = u.username();
        this.role = u.role();
        this.unlocked = u;
        this.token = token;
        this.tokenProblem = tokenProblem;
    }

    /**
     * Abre la sesión. Devuelve null si el usuario o la contraseña no son correctos.
     * @throws SecurityException si la cuenta no es de administrador, o el token no vale y no es el propietario
     */
    public static AdminSession login(VaultConfig cfg, Vault vault, String username, char[] password) throws IOException {
        Vault.Unlocked u = vault.unlock(username, password);
        if (u == null) return null;
        if (!u.admin()) throw new SecurityException("Esta cuenta es de jugador: no puede administrar.");
        String token = vault.adminToken(u);
        String problem = checkToken(cfg, token);
        if (problem != null && u.role() != Vault.Role.OWNER) {
            throw new SecurityException(problem + " Pide al propietario que ponga un token nuevo.");
        }
        return new AdminSession(u, token, problem);
    }

    /**
     * Comprueba con GitHub que el token puede escribir en el repositorio del launcher. Devuelve el problema, o null.
     */
    public static String checkToken(VaultConfig cfg, String token) throws IOException {
        {
            String full = cfg.fullName();
            GitHubApi.Response r = GitHubApi.send("GET", cfg.apiBase + "/repos/" + full, token, null);
            if (r.status() == 401) return "El token de GitHub guardado caducó o fue revocado.";
            if (r.status() == 404 || r.status() == 403) {
                return "El token de GitHub no tiene acceso a " + full + ". En GitHub, edita el token y añade ese repositorio en «Repository access».";
            }
            if (r.status() != 200) throw GitHubApi.error("No se pudo comprobar el token", r);
            JsonObject p = GitHubApi.obj(r.json()).getAsJsonObject("permissions");
            boolean push = p != null && ((p.has("push") && p.get("push").getAsBoolean()) || (p.has("admin") && p.get("admin").getAsBoolean()));
            if (!push) return noWrite(full);
            // En un repositorio público, «permissions» es el de la cuenta, no el del token: un fine-grained token sin
            // ese repositorio también lo lee. Se prueba a escribir de verdad: un blob vacío (siempre el mismo, no ocupa nada).
            JsonObject blob = new JsonObject();
            blob.addProperty("content", "");
            blob.addProperty("encoding", "utf-8");
            GitHubApi.Response w = GitHubApi.send("POST", cfg.apiBase + "/repos/" + full + "/git/blobs", token, blob);
            if (w.status() == 401) return "El token de GitHub guardado caducó o fue revocado.";
            if (w.status() == 403 || w.status() == 404) return noWrite(full);
            if (w.status() != 201 && w.status() != 200) throw GitHubApi.error("No se pudo comprobar el token", w);
        }
        return null;
    }

    private static String noWrite(String full) {
        return "El token de GitHub no puede escribir en " + full + ".\nEn GitHub: Settings → Developer settings → "
                + "Fine-grained tokens → tu token → Edit → Repository access: añade " + full.substring(full.indexOf('/') + 1)
                + " y en Permissions pon Contents: Read and write. Después vuelve a pegar aquí el mismo token.";
    }

    // ------------------------------------------------------------------ estado

    public boolean active() {
        if (token == null) return false;
        if (System.currentTimeMillis() - lastActivity > IDLE_LIMIT_MS) {
            end();
            return false;
        }
        return true;
    }

    /** Actividad del administrador: aplaza la caducidad (si no ha caducado ya). */
    public void touch() {
        if (token != null && System.currentTimeMillis() - lastActivity <= IDLE_LIMIT_MS) lastActivity = System.currentTimeMillis();
    }

    public long millisLeft() { return Math.max(0, IDLE_LIMIT_MS - (System.currentTimeMillis() - lastActivity)); }

    public String tokenProblem() { return tokenProblem; }

    /** Cierra la sesión y olvida el token y las claves. */
    public void end() {
        token = null;
        Vault.Unlocked u = unlocked;
        unlocked = null;
        if (u != null && u.adminKey() != null) Arrays.fill(u.adminKey(), (byte) 0);
    }

    /** Token para escribir en GitHub, solo si la sesión sigue activa. */
    public String tokenIfActive() { return active() ? token : null; }

    /** La cuenta abierta, sin aplazar la caducidad (para las lecturas automáticas); null si la sesión se cerró. */
    public Vault.Unlocked unlockedIfActive() { return active() ? unlocked : null; }

    /** Cuenta abierta de la sesión (para operar), si sigue activa. */
    public Vault.Unlocked require() {
        Vault.Unlocked u = unlocked;
        if (!active() || u == null) throw new SecurityException("La sesión de administrador caducó. Vuelve a iniciar sesión.");
        touch();
        return u;
    }

    /** Tras cambiar las claves (al quitar una cuenta). */
    public void updated(Vault.Unlocked u) {
        unlocked = u;
    }

    /** Tras poner un token nuevo. */
    public void tokenChanged(String newToken) {
        token = newToken;
        tokenProblem = null;
    }
}
