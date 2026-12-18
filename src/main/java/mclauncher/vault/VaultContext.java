package mclauncher.vault;

/**
 * Estado de la bóveda mientras el launcher está abierto: configuración, almacén en GitHub, la sesión del jugador
 * (clave del contenido) y, si hay, la sesión del administrador. Null en {@link #current} = modo local de siempre.
 */
public final class VaultContext {
    public static volatile VaultContext current;

    public final VaultConfig cfg;
    public final GitHubStore store;
    public volatile Vault vault;
    /** Clave del contenido tras iniciar sesión como jugador (null si aún no hay bóveda). */
    public volatile Vault.Unlocked unlocked;
    public volatile AdminSession admin;
    /** Lo publicado, ya descifrado (se refresca en segundo plano). */
    public volatile Vault.Manifest manifest;

    public VaultContext(VaultConfig cfg) {
        this.cfg = cfg;
        this.store = new GitHubStore(cfg, () -> {
            AdminSession a = admin;
            return a == null ? null : a.tokenIfActive();
        });
    }

    public boolean adminActive() {
        AdminSession a = admin;
        return a != null && a.active();
    }
}
