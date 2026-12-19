package mclauncher.vault;

import mclauncher.db.InstanceRepository;
import mclauncher.model.Instance;
import mclauncher.model.PackFile;
import mclauncher.util.Json;
import mclauncher.util.ProgressListener;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Bóveda cifrada en el repositorio de GitHub. El repositorio puede ser público: sin una cuenta válida solo se ven
 * datos cifrados.
 * <pre>
 *   accounts.json   cuentas: sin nombres ni contraseñas, solo datos derivados y cifrados
 *   admin.enc       token de escritura de GitHub, cifrado con la clave de administración
 *   manifest.enc    instancias (nombres, mods, versiones...), cifrado con la clave del contenido
 *   files/&lt;id&gt;.bin  archivos propios (configs, packs, iconos), cifrados y con nombres que no dicen nada
 *   hidden.enc      instancias ocultas (las que aún no se han publicado), cifrado con la clave de administración
 *   hidden/         archivos que solo usan las instancias ocultas
 * </pre>
 * Claves: K (contenido) la tienen todas las cuentas; A (administración) solo las de administrador, y abre el token
 * con el que el launcher escribe en GitHub. Cada cuenta tiene un par RSA: la privada va cifrada con su contraseña y
 * la pública sirve para entregarle K (y A). Así se dan de alta cuentas y se cambian las claves sin conocer las
 * contraseñas de nadie.
 */
public final class Vault {
    public static final String ACCOUNTS = "accounts.json";
    public static final String ADMIN = "admin.enc";
    public static final String MANIFEST = "manifest.enc";
    public static final String FILES = "files/";
    /**
     * Instancias que solo ven los administradores. Van en su propio archivo, con la clave de administración: el
     * launcher de un jugador no las recibe (no es que las esconda). Sus archivos van aparte de {@link #FILES} para
     * que un launcher antiguo, que no sabe que existen, no los borre por «sobrantes» al guardar.
     */
    public static final String HIDDEN = "hidden.enc";
    public static final String HIDDEN_FILES = "hidden/";
    public static final int MIN_PASSWORD = 10;

    public enum Role {
        OWNER("Propietario"), ADMIN("Administrador"), PLAYER("Jugador");

        public final String label;

        Role(String label) { this.label = label; }

        public boolean admin() { return this != PLAYER; }
    }

    static final class Accounts {
        int format = 2;
        int keyVersion = 1;
        int adminVersion = 1;
        String userSalt;
        int iterations = VaultCrypto.PBKDF2_ITERATIONS;
        List<User> users = new ArrayList<>();
        /**
         * K cifrada con la llave del launcher (archivo launcher.key, solo en el ejecutable, no en el código): así
         * los jugadores ven el contenido sin cuenta. Las cuentas son solo para administrar.
         */
        String launcherKey;
    }

    static final class User {
        /** HMAC del nombre: no deja ver el nombre, pero permite encontrar la cuenta al iniciar sesión. */
        String id;
        String salt;
        /** Clave privada RSA cifrada con la contraseña. */
        String priv;
        String pub;
        /** K cifrada para esta cuenta (RSA-OAEP). */
        String key;
        /** A cifrada para esta cuenta: solo administradores. */
        String adminKey;
        /** Nombre y rol, cifrados con K (solo los ve quien ya tiene acceso). */
        String profile;
        long created;
    }

    record Profile(String name, Role role) {}

    record AdminSecrets(String token, String setBy, long setAt) {}

    public static final class Manifest {
        public int format = 1;
        public List<Instance> instances = new ArrayList<>();
        public long publishedAt;
        public String publishedBy;
    }

    /** Cuenta abierta: claves ya descifradas. {@code adminKey} es null en las cuentas de jugador. */
    public record Unlocked(byte[] key, int keyVersion, String username, Role role, byte[] adminKey, int adminVersion) {
        public boolean admin() { return adminKey != null && role.admin(); }
    }

    public record Account(String name, Role role) {}

    /** La clave del contenido cambió (se quitó a alguien): hay que volver a iniciar sesión. */
    public static final class KeyChangedException extends IOException {
        KeyChangedException() { super("No se pudo descifrar el contenido descargado. Cierra y vuelve a abrir el launcher; si sigue pasando, envía el registro (Ajustes) al administrador."); }
    }

    private final VaultStore store;
    private volatile Accounts accounts;

    private Vault(VaultStore store, Accounts accounts) {
        this.store = store;
        this.accounts = accounts;
    }

    /** Último commit del almacén (para mirar cambios sin descargar), o null si no se sabe. */
    public String head() { return store.head(); }

    public static Vault open(VaultStore store) throws IOException {
        return new Vault(store, readAccounts(store));
    }

    private static Accounts readAccounts(VaultStore store) throws IOException {
        byte[] raw = store.read(ACCOUNTS);
        if (raw == null) return null;
        try {
            Accounts a = Json.GSON.fromJson(new String(raw, StandardCharsets.UTF_8), Accounts.class);
            if (a != null && a.users == null) a.users = new ArrayList<>();
            return a;
        } catch (RuntimeException e) {
            throw new IOException("El archivo de cuentas está dañado.", e);
        }
    }

    public VaultStore store() { return store; }

    public boolean initialized() { return accounts != null && accounts.userSalt != null; }

    // ------------------------------------------------------------------ cuentas

    /** Problema con un usuario o contraseña nuevos, o null si valen. */
    public static String validate(String username, char[] password) {
        if (username == null || !username.trim().matches("[A-Za-z0-9_.-]{3,32}")) {
            return "El usuario debe tener de 3 a 32 caracteres: letras, números, punto, guion o guion bajo.";
        }
        if (password == null || password.length < MIN_PASSWORD) {
            return "La contraseña debe tener al menos " + MIN_PASSWORD + " caracteres.";
        }
        return null;
    }

    /**
     * Crea la bóveda con la cuenta del propietario. {@code writer} tiene que poder escribir en el repositorio
     * (con {@code token}, que queda guardado cifrado para los administradores).
     */
    public static Vault initialize(VaultStore writer, String username, char[] password, String token) throws IOException {
        String problem = validate(username, password);
        if (problem != null) throw new IllegalArgumentException(problem);
        if (token == null || token.isBlank()) throw new IllegalArgumentException("Falta el token de GitHub.");
        if (writer.read(ACCOUNTS) != null) throw new IOException("El contenido ya está configurado.");
        Accounts a = new Accounts();
        a.userSalt = VaultCrypto.b64(VaultCrypto.random(16));
        byte[] k = VaultCrypto.random(32);
        byte[] adminKey = VaultCrypto.random(32);
        try {
            a.users.add(newUser(a, k, adminKey, username.trim(), Role.OWNER, password));
            a.launcherKey = wrapForLauncher(a, k, a.keyVersion);
            Manifest m = new Manifest();
            m.publishedAt = System.currentTimeMillis();
            m.publishedBy = username.trim();
            Map<String, byte[]> puts = new LinkedHashMap<>();
            puts.put(ACCOUNTS, accountsJson(a));
            puts.put(ADMIN, encryptAdmin(adminKey, a.adminVersion, new AdminSecrets(token.trim(), username.trim(), System.currentTimeMillis())));
            puts.put(MANIFEST, encryptManifest(k, a.keyVersion, m));
            writer.commit(puts, List.of(), "Crear el contenido cifrado");
        } catch (GeneralSecurityException e) {
            throw new IOException(e.getMessage(), e);
        }
        return open(writer);
    }

    // ------------------------------------------------------------------ acceso sin cuenta (jugadores)

    /** Llave del launcher (32 bytes), incluida en el ejecutable; null si este launcher se compiló sin ella. */
    static byte[] launcherSecret() {
        try (var in = Vault.class.getResourceAsStream("/mclauncher/launcher.key")) {
            if (in == null) return null;
            byte[] k = VaultCrypto.unb64(new String(in.readAllBytes(), StandardCharsets.US_ASCII).trim());
            return k.length == 32 ? k : null;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static byte[] launcherKek(Accounts a) throws GeneralSecurityException {
        byte[] secret = launcherSecret();
        if (secret == null) throw new GeneralSecurityException("Este launcher no tiene la llave del contenido.");
        return VaultCrypto.hmac(secret, "launcher:" + a.userSalt);
    }

    private static String wrapForLauncher(Accounts a, byte[] k, int keyVersion) throws GeneralSecurityException {
        return launcherSecret() == null ? null : VaultCrypto.b64(VaultCrypto.encrypt(launcherKek(a), k, "launcher:v" + keyVersion));
    }

    /** Abre el contenido sin cuenta (como jugador). null si aún no se activó o este launcher no tiene la llave. */
    public Unlocked unlockPublic() {
        Accounts a = accounts;
        if (a == null || a.launcherKey == null) return null;
        try {
            byte[] k = VaultCrypto.decrypt(launcherKek(a), VaultCrypto.unb64(a.launcherKey), "launcher:v" + a.keyVersion);
            return new Unlocked(k, a.keyVersion, null, Role.PLAYER, null, a.adminVersion);
        } catch (GeneralSecurityException | RuntimeException e) {
            return null;
        }
    }

    /** Vuelve a leer las cuentas (tras un cambio de claves) y abre el contenido sin cuenta. */
    public Unlocked reopenPublic() throws IOException {
        reload();
        return unlockPublic();
    }

    /** true si los jugadores de este launcher ya pueden ver el contenido sin cuenta. */
    public boolean publicAccess() { return unlockPublic() != null; }

    /** Activa (o repara, si cambió la llave del launcher) el acceso sin cuenta. Solo administradores. */
    public void enablePublicAccess(Unlocked u) throws IOException {
        requireAdmin(u);
        reload();
        checkKey(u);
        try {
            String wrapped = wrapForLauncher(accounts, u.key(), accounts.keyVersion);
            if (wrapped == null) throw new IOException("Este launcher se compiló sin la llave del contenido (launcher.key).");
            accounts.launcherKey = wrapped;
            store.commit(Map.of(ACCOUNTS, accountsJson(accounts)), List.of(), "Actualizar contenido");
        } catch (GeneralSecurityException e) {
            throw new IOException(e.getMessage(), e);
        }
    }

    /** Comprueba usuario y contraseña. Devuelve la cuenta abierta, o null si no son correctos. */
    public Unlocked unlock(String username, char[] password) throws IOException {
        Accounts a = accounts;
        if (a == null || a.userSalt == null) throw new IOException("El contenido todavía no está configurado.");
        try {
            String id = userId(a, username);
            User u = find(a, id);
            // Se deriva la clave aunque el usuario no exista, para no delatar por el tiempo qué usuarios hay.
            byte[] salt = u != null ? VaultCrypto.unb64(u.salt) : VaultCrypto.random(16);
            byte[] kek = VaultCrypto.passwordKey(password, salt, a.iterations);
            if (u == null) return null;
            byte[] privBytes;
            try {
                privBytes = VaultCrypto.decrypt(kek, VaultCrypto.unb64(u.priv), "priv:" + id);
            } catch (GeneralSecurityException wrongPassword) {
                return null;
            } finally {
                Arrays.fill(kek, (byte) 0);
            }
            PrivateKey priv = VaultCrypto.privateKey(privBytes);
            Arrays.fill(privBytes, (byte) 0);
            byte[] k = VaultCrypto.unwrap(priv, VaultCrypto.unb64(u.key));
            Profile p = profile(k, u);
            byte[] adminKey = u.adminKey == null ? null : VaultCrypto.unwrap(priv, VaultCrypto.unb64(u.adminKey));
            return new Unlocked(k, a.keyVersion, p.name(), p.role(), adminKey, a.adminVersion);
        } catch (GeneralSecurityException e) {
            throw new IOException("No se pudo abrir la cuenta: " + e.getMessage(), e);
        }
    }

    /** Token de escritura de GitHub (solo con una cuenta de administrador). */
    public String adminToken(Unlocked u) throws IOException {
        if (!u.admin()) throw new SecurityException("Esta cuenta no es de administrador.");
        byte[] raw = store.read(ADMIN);
        if (raw == null) throw new IOException("Falta el archivo de administración en el repositorio.");
        try {
            byte[] plain = decrypt(u.adminKey(), raw, "admin:v" + u.adminVersion(), ADMIN, () -> store.readFresh(ADMIN));
            return Json.GSON.fromJson(new String(plain, StandardCharsets.UTF_8), AdminSecrets.class).token();
        } catch (GeneralSecurityException e) {
            throw new KeyChangedException();
        }
    }

    public List<Account> accounts(Unlocked u) throws IOException {
        reload();
        checkKey(u);
        List<Account> out = new ArrayList<>();
        try {
            for (User user : accounts.users) {
                Profile p = profile(u.key(), user);
                out.add(new Account(p.name(), p.role()));
            }
        } catch (GeneralSecurityException e) {
            throw new KeyChangedException();
        }
        out.sort((x, y) -> x.role() != y.role() ? x.role().compareTo(y.role()) : x.name().compareToIgnoreCase(y.name()));
        return out;
    }

    /** Añade una cuenta de jugador o de administrador (las de administrador, solo el propietario). */
    public void addAccount(Unlocked u, String username, char[] password, Role role) throws IOException {
        requireAdmin(u);
        if (role == Role.OWNER) throw new IllegalArgumentException("Solo puede haber un propietario.");
        if (role == Role.ADMIN && u.role() != Role.OWNER) throw new SecurityException("Solo el propietario puede añadir administradores.");
        String problem = validate(username, password);
        if (problem != null) throw new IllegalArgumentException(problem);
        reload();
        checkKey(u);
        try {
            if (find(accounts, userId(accounts, username)) != null) throw new IllegalArgumentException("Ya existe una cuenta con ese usuario.");
            accounts.users.add(newUser(accounts, u.key(), role == Role.ADMIN ? u.adminKey() : null, username.trim(), role, password));
            store.commit(Map.of(ACCOUNTS, accountsJson(accounts)), List.of(), "Añadir cuenta");
        } catch (GeneralSecurityException e) {
            throw new IOException(e.getMessage(), e);
        }
    }

    /**
     * Quita una cuenta y cambia la clave del contenido (y la de administración si era administrador), para que lo
     * que sabía deje de servir con lo que se publique a partir de ahora. Al quitar un administrador conviene
     * cambiar también el token de GitHub ({@code newToken}; null deja el actual). Devuelve la cuenta abierta con
     * las claves nuevas.
     */
    public Unlocked removeAccount(Unlocked u, String username, String newToken, ProgressListener l) throws IOException {
        requireAdmin(u);
        reload();
        checkKey(u);
        try {
            User target = find(accounts, userId(accounts, username));
            if (target == null) throw new IllegalArgumentException("No existe esa cuenta.");
            if (target.id.equals(userId(accounts, u.username()))) throw new IllegalArgumentException("No puedes quitar tu propia cuenta.");
            Profile p = profile(u.key(), target);
            if (p.role() == Role.OWNER) throw new IllegalArgumentException("La cuenta del propietario no se puede quitar.");
            if (p.role() == Role.ADMIN && u.role() != Role.OWNER) throw new SecurityException("Solo el propietario puede quitar administradores.");
            String token = newToken != null && !newToken.isBlank() ? newToken.trim() : adminToken(u);
            accounts.users.remove(target);
            return rotate(u, p.role() == Role.ADMIN, token, l);
        } catch (GeneralSecurityException e) {
            throw new IOException(e.getMessage(), e);
        }
    }

    /** Cambia el token de escritura de GitHub (solo el propietario). */
    public void setToken(Unlocked u, String token) throws IOException {
        if (u.role() != Role.OWNER || !u.admin()) throw new SecurityException("Solo el propietario puede cambiar el token.");
        if (token == null || token.isBlank()) throw new IllegalArgumentException("Falta el token.");
        reload();
        checkKey(u);
        try {
            store.commit(Map.of(ADMIN, encryptAdmin(u.adminKey(), accounts.adminVersion,
                    new AdminSecrets(token.trim(), u.username(), System.currentTimeMillis()))), List.of(), "Cambiar token");
        } catch (GeneralSecurityException e) {
            throw new IOException(e.getMessage(), e);
        }
    }

    private Unlocked rotate(Unlocked u, boolean newAdminKey, String token, ProgressListener l) throws IOException, GeneralSecurityException {
        Manifest m = withHidden(u, manifest(u));
        byte[] k2 = VaultCrypto.random(32);
        int v2 = accounts.keyVersion + 1;
        byte[] a2 = newAdminKey ? VaultCrypto.random(32) : u.adminKey();
        int av2 = newAdminKey ? accounts.adminVersion + 1 : accounts.adminVersion;
        Map<String, byte[]> puts = new LinkedHashMap<>();
        Set<String> deletes = new HashSet<>(store.list(FILES));
        deletes.addAll(store.list(HIDDEN_FILES));
        Set<String> open = new HashSet<>(referencedBlobs(m, false));
        Map<String, String> renamed = new HashMap<>();
        List<String> ids = referencedBlobs(m);
        int i = 0;
        for (String id : ids) {
            l.status("Volviendo a cifrar archivos (" + (++i) + "/" + ids.size() + ")...");
            byte[] plain = blob(u, id);
            String id2 = blobId(k2, plain);
            renamed.put(id, id2);
            storeBlob(puts, open.contains(id) ? FILES : HIDDEN_FILES, id2, VaultCrypto.encrypt(k2, plain, "blob:" + id2));
        }
        for (Instance inst : m.instances) {
            for (PackFile f : inst.files) if (f.source == PackFile.Source.LOCAL && f.localFile != null) f.localFile = renamed.get(f.localFile);
            if (inst.icon != null) inst.icon = renamed.get(inst.icon);
            if (inst.banner != null) inst.banner = renamed.get(inst.banner);
        }
        for (User user : accounts.users) {
            Profile p = profile(u.key(), user);
            var pub = VaultCrypto.publicKey(VaultCrypto.unb64(user.pub));
            user.key = VaultCrypto.b64(VaultCrypto.wrap(pub, k2));
            user.profile = encryptProfile(k2, user.id, p);
            user.adminKey = p.role().admin() ? VaultCrypto.b64(VaultCrypto.wrap(pub, a2)) : null;
        }
        accounts.keyVersion = v2;
        accounts.adminVersion = av2;
        accounts.launcherKey = wrapForLauncher(accounts, k2, v2);
        m.publishedAt = System.currentTimeMillis();
        m.publishedBy = u.username();
        puts.put(MANIFEST, encryptManifest(k2, v2, part(m, false)));
        if (hasHidden(m)) puts.put(HIDDEN, encryptHidden(a2, av2, part(m, true)));
        else if (store.read(HIDDEN) != null) deletes.add(HIDDEN);
        puts.put(ACCOUNTS, accountsJson(accounts));
        puts.put(ADMIN, encryptAdmin(a2, av2, new AdminSecrets(token, u.username(), System.currentTimeMillis())));
        deletes.removeAll(puts.keySet());
        store.commit(puts, deletes, "Quitar cuenta y cambiar claves");
        rememberHidden(m);
        return new Unlocked(k2, v2, u.username(), u.role(), a2, av2);
    }

    // ------------------------------------------------------------------ contenido

    public Manifest manifest(Unlocked u) throws IOException {
        byte[] raw = store.read(MANIFEST);
        if (raw == null) return new Manifest();
        try {
            byte[] plain = decrypt(u.key(), raw, "manifest:v" + u.keyVersion(), MANIFEST, () -> store.readFresh(MANIFEST));
            Manifest m = Json.GSON.fromJson(new String(plain, StandardCharsets.UTF_8), Manifest.class);
            if (m.instances == null) m.instances = new ArrayList<>();
            for (Instance i : m.instances) {
                if (i.files == null) i.files = new ArrayList<>();
                if (i.cleanFolders == null) i.cleanFolders = new ArrayList<>();
            }
            return m;
        } catch (GeneralSecurityException e) {
            throw new KeyChangedException();
        }
    }

    /**
     * Añade a lo publicado las instancias ocultas (solo con una cuenta de administrador). Cada instancia lleva en
     * {@code hidden} de qué lado está.
     */
    public Manifest withHidden(Unlocked u, Manifest published) throws IOException {
        requireAdmin(u);
        for (Instance i : published.instances) i.hidden = false;
        byte[] raw = store.read(HIDDEN);
        if (raw != null) {
            try {
                byte[] plain = decrypt(u.adminKey(), raw, "hidden:v" + u.adminVersion(), HIDDEN, () -> store.readFresh(HIDDEN));
                Manifest h = Json.GSON.fromJson(new String(plain, StandardCharsets.UTF_8), Manifest.class);
                for (Instance i : h.instances == null ? List.<Instance>of() : h.instances) {
                    if (i.files == null) i.files = new ArrayList<>();
                    if (i.cleanFolders == null) i.cleanFolders = new ArrayList<>();
                    // Si estuviera en los dos sitios, vale la publicada.
                    if (published.instances.stream().anyMatch(p -> i.id.equals(p.id))) continue;
                    i.hidden = true;
                    published.instances.add(i);
                }
            } catch (GeneralSecurityException e) {
                throw new KeyChangedException();
            }
        }
        rememberHidden(published);
        return published;
    }

    /** Archivos que ahora mismo solo usan instancias ocultas: se buscan en {@link #HIDDEN_FILES}. Vacío para un jugador. */
    private volatile Set<String> hiddenIds = Set.of();

    private void rememberHidden(Manifest m) {
        Set<String> ids = new HashSet<>(referencedBlobs(m, true));
        ids.removeAll(referencedBlobs(m, false));
        hiddenIds = ids;
    }

    /** Al cerrar la sesión de administrador: se olvida lo de las instancias ocultas. */
    public void forgetHidden() { hiddenIds = Set.of(); }

    private static boolean hasHidden(Manifest m) { return m.instances.stream().anyMatch(i -> i.hidden); }

    /** La parte publicada o la oculta de una lista completa. */
    private static Manifest part(Manifest all, boolean hidden) {
        Manifest m = new Manifest();
        m.publishedAt = all.publishedAt;
        m.publishedBy = all.publishedBy;
        for (Instance i : all.instances) if (i.hidden == hidden) m.instances.add(i);
        return m;
    }

    /** Tamaño máximo de un archivo propio (sin cifrar). */
    public static final long MAX_FILE = 95L * 1024 * 1024;
    /**
     * Los archivos cifrados de más de esto se guardan en trozos: la API de GitHub rechaza subidas muy grandes
     * («input too large»), y así ningún archivo del repositorio pasa de este tamaño.
     */
    static final int PART = 16 * 1024 * 1024;
    /** Cabecera de {@code files/<id>.bin} cuando el archivo va en trozos ({@code files/<id>.p0}, {@code .p1}...). */
    private static final byte[] PARTS_MAGIC = "DULPARTS1\n".getBytes(StandardCharsets.US_ASCII);

    /** Pone en {@code puts} un archivo ya cifrado: entero, o en trozos con una cabecera que dice cuántos son. */
    static void storeBlob(Map<String, byte[]> puts, String dir, String id, byte[] enc) {
        if (enc.length <= PART) {
            puts.put(dir + id + ".bin", enc);
            return;
        }
        int n = (enc.length + PART - 1) / PART;
        for (int i = 0; i < n; i++) {
            puts.put(dir + id + ".p" + i, Arrays.copyOfRange(enc, i * PART, Math.min(enc.length, (i + 1) * PART)));
        }
        // La cabecera al final: se sube después de los trozos (el progreso cuenta el archivo al subir la cabecera).
        puts.put(dir + id + ".bin", (new String(PARTS_MAGIC, StandardCharsets.US_ASCII) + n + "\n" + enc.length + "\n")
                .getBytes(StandardCharsets.US_ASCII));
    }

    /** El archivo cifrado tal como está en el repositorio, uniendo los trozos si los tiene. */
    private byte[] readBlob(String id) throws IOException { return readBlob(id, false); }

    private byte[] readBlob(String id, boolean fresh) throws IOException {
        Set<String> hidden = hiddenIds;
        String dir = hidden.contains(id) ? HIDDEN_FILES : FILES;
        byte[] raw = fresh ? store.readFresh(dir + id + ".bin") : store.read(dir + id + ".bin");
        if (raw == null && !hidden.isEmpty()) {
            // Se acaba de ocultar o de publicar: puede estar ya en el otro sitio.
            dir = dir.equals(FILES) ? HIDDEN_FILES : FILES;
            raw = fresh ? store.readFresh(dir + id + ".bin") : store.read(dir + id + ".bin");
        }
        if (raw == null) throw new IOException("Falta un archivo del contenido. Puede que se esté actualizando: prueba en un momento.");
        if (raw.length > 64 || raw.length < PARTS_MAGIC.length
                || !Arrays.equals(Arrays.copyOf(raw, PARTS_MAGIC.length), PARTS_MAGIC)) return raw;
        String[] head = new String(raw, StandardCharsets.US_ASCII).split("\n");
        int n;
        long total;
        try {
            n = Integer.parseInt(head[1].trim());
            total = Long.parseLong(head[2].trim());
        } catch (RuntimeException e) {
            throw new IOException("Archivo del contenido dañado.");
        }
        if (n < 1 || n > 64 || total < 0 || total > (long) n * PART) throw new IOException("Archivo del contenido dañado.");
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream((int) total);
        for (int i = 0; i < n; i++) {
            byte[] part = fresh ? store.readFresh(dir + id + ".p" + i) : store.read(dir + id + ".p" + i);
            if (part == null) throw new IOException("Falta un trozo de un archivo del contenido. Puede que se esté actualizando: prueba en un momento.");
            out.write(part);
        }
        if (out.size() != total) throw new IOException("Archivo del contenido dañado.");
        return out.toByteArray(); // AES-GCM comprueba después que no se cambió nada
    }

    /** Id del archivo al que pertenece una ruta de {@code files/} o {@code hidden/} (la cabecera o uno de sus trozos). */
    private static String blobOf(String path) {
        String name = path.substring(path.lastIndexOf('/') + 1);
        int dot = name.indexOf('.');
        return dot < 0 ? name : name.substring(0, dot);
    }

    public byte[] blob(Unlocked u, String id) throws IOException {
        if (id == null || !id.matches("[0-9a-f]{32}")) throw new IOException("Archivo no válido en el contenido");
        byte[] raw = readBlob(id);
        try {
            return decrypt(u.key(), raw, "blob:" + id, FILES + id + ".bin", () -> readBlob(id, true));
        } catch (GeneralSecurityException e) {
            throw new KeyChangedException();
        }
    }

    /** Nombre que tendrá en la bóveda un archivo con ese contenido. */
    public static String blobId(Unlocked u, byte[] plain) throws IOException {
        try {
            return blobId(u.key(), plain);
        } catch (GeneralSecurityException e) {
            throw new IOException(e.getMessage(), e);
        }
    }

    /**
     * Cambia las instancias directamente en GitHub, en un commit: lee lo publicado, aplica {@code change}, sube los
     * archivos nuevos ({@code blobs}: id → contenido sin cifrar) y retira los que ya no usa ninguna instancia. Si otro
     * administrador guardó a la vez, se repite sobre lo nuevo.
     */
    public Manifest edit(Unlocked u, Consumer<Manifest> change, Map<String, byte[]> blobs, String message) throws IOException {
        return edit(u, change, blobs, message, null);
    }

    /**
     * {@code change} recibe todas las instancias, también las ocultas, y devuelve todas.
     * @param uploaded se llama con el id de cada archivo ya subido (para mostrar el progreso)
     */
    public Manifest edit(Unlocked u, Consumer<Manifest> change, Map<String, byte[]> blobs, String message,
                         Consumer<String> uploaded) throws IOException {
        requireAdmin(u);
        for (int attempt = 1; ; attempt++) {
            reload();
            checkKey(u);
            Manifest m = withHidden(u, manifest(u));
            Set<String> before = new HashSet<>(referencedBlobs(m));
            boolean hadHidden = hasHidden(m);
            change.accept(m);
            m.publishedAt = System.currentTimeMillis();
            m.publishedBy = u.username();
            try {
                Set<String> existing = new HashSet<>(store.list(""));
                // Nunca se guarda sin las ocultas por no haberlas podido leer: se borrarían.
                if (!hadHidden && existing.contains(HIDDEN) && store.readFresh(HIDDEN) == null) {
                    throw new IOException("No se pudieron leer las instancias ocultas. Vuelve a intentarlo.");
                }
                boolean hiddenFile = existing.contains(HIDDEN);
                existing.removeIf(p -> !p.startsWith(FILES) && !p.startsWith(HIDDEN_FILES));
                Set<String> used = new HashSet<>(referencedBlobs(m)); // ids
                Set<String> open = new HashSet<>(referencedBlobs(m, false)); // los que tienen que poder leer los jugadores
                Map<String, byte[]> puts = new LinkedHashMap<>();
                for (Map.Entry<String, byte[]> e : blobs.entrySet()) {
                    String id = e.getKey();
                    if (!used.contains(id) || existing.contains(FILES + id + ".bin") || existing.contains(HIDDEN_FILES + id + ".bin")) continue;
                    if (e.getValue().length > MAX_FILE) {
                        throw new IOException("El archivo pesa " + (e.getValue().length / (1024 * 1024)) + " MB: el máximo es "
                                + (MAX_FILE / (1024 * 1024)) + " MB.");
                    }
                    storeBlob(puts, open.contains(id) ? FILES : HIDDEN_FILES, id, VaultCrypto.encrypt(u.key(), e.getValue(), "blob:" + id));
                }
                for (String id : used) {
                    String dir = open.contains(id) ? FILES : HIDDEN_FILES;
                    if (existing.contains(FILES + id + ".bin") || existing.contains(HIDDEN_FILES + id + ".bin") || puts.containsKey(dir + id + ".bin")) continue;
                    // Uno que ya faltaba en una oculta (lo borró un launcher antiguo) no impide guardar lo demás.
                    if (!open.contains(id) && before.contains(id)) continue;
                    throw new IOException("Falta el contenido de un archivo al guardar.");
                }
                puts.put(MANIFEST, encryptManifest(u.key(), u.keyVersion(), part(m, false)));
                List<String> deletes = new ArrayList<>();
                if (hasHidden(m)) puts.put(HIDDEN, encryptHidden(u.adminKey(), u.adminVersion(), part(m, true)));
                else if (hiddenFile) deletes.add(HIDDEN);
                Map<String, String> moves = new LinkedHashMap<>();
                for (String e : existing) {
                    String id = blobOf(e), dir = e.startsWith(FILES) ? FILES : HIDDEN_FILES, other = dir.equals(FILES) ? HIDDEN_FILES : FILES;
                    if (!used.contains(id)) {
                        // Se borra todo lo de un archivo que ya no usa nadie, también sus trozos (<id>.bin y .pN).
                        deletes.add(e);
                    } else if (!dir.equals(open.contains(id) ? FILES : HIDDEN_FILES)) {
                        // Al ocultar o publicar cambia de sitio, sin volver a subirse (o sobra, si ya está en el suyo).
                        if (existing.contains(other + id + ".bin")) deletes.add(e);
                        else moves.put(e, other + e.substring(dir.length()));
                    }
                }
                store.commit(puts, moves, deletes, message, uploaded == null ? null : p -> {
                    if ((p.startsWith(FILES) || p.startsWith(HIDDEN_FILES)) && p.endsWith(".bin")) uploaded.accept(blobOf(p));
                });
                rememberHidden(m);
                return m;
            } catch (VaultStore.ConflictException e) {
                if (attempt >= 4) throw new IOException("Otro administrador está guardando a la vez. Vuelve a intentarlo.", e);
            } catch (GeneralSecurityException e) {
                throw new IOException(e.getMessage(), e);
            }
        }
    }

    /** Sube (o reemplaza, por id) instancias guardadas en este PC con la versión antigua del launcher. */
    public Manifest uploadLocal(Unlocked u, InstanceRepository local, ProgressListener l) throws IOException {
        List<Instance> source = local.list();
        List<Instance> copies = new ArrayList<>();
        Map<String, byte[]> blobs = new LinkedHashMap<>();
        int n = 0;
        for (Instance orig : source) {
            l.status("Cifrando " + orig.name + " (" + (++n) + "/" + source.size() + ")...");
            Instance inst = Json.GSON.fromJson(Json.GSON.toJson(orig), Instance.class);
            // En este PC se guardaba el usuario de Windows: en GitHub va la cuenta que sube.
            for (PackFile f : inst.files) if (f.addedBy != null) f.addedBy = u.username();
            for (int i = 0; i < inst.files.size(); i++) {
                PackFile f = inst.files.get(i);
                if (f.source != PackFile.Source.LOCAL) continue;
                f.localFile = putBlob(u, Files.readAllBytes(local.localFile(orig, orig.files.get(i))), blobs);
            }
            Path icon = local.iconFile(orig);
            inst.icon = icon == null ? null : putBlob(u, Files.readAllBytes(icon), blobs);
            Path banner = local.bannerFile(orig);
            inst.banner = banner == null ? null : putBlob(u, Files.readAllBytes(banner), blobs);
            copies.add(inst);
        }
        l.status("Subiendo...");
        return edit(u, m -> {
            for (Instance c : copies) {
                c.hidden = m.instances.stream().anyMatch(i -> i.id.equals(c.id) && i.hidden);
                m.instances.removeIf(i -> i.id.equals(c.id));
                m.instances.add(c);
            }
        }, blobs, "Subir " + copies.size() + " instancias");
    }

    private static String putBlob(Unlocked u, byte[] plain, Map<String, byte[]> blobs) throws IOException {
        String id = blobId(u, plain);
        blobs.put(id, plain);
        return id;
    }

    // ------------------------------------------------------------------ internos

    /** Dónde se anotan los problemas al descifrar (el registro del launcher); por defecto, en ningún sitio. */
    public static volatile java.util.function.Consumer<String> diagnostics = line -> { };

    private interface Reader {
        byte[] read() throws IOException;
    }

    /**
     * Descifra lo leído y, si no se puede, lo descarga otra vez sin caché y vuelve a probar: una copia guardada dañada
     * o una descarga cortada no son un cambio de claves. Solo si tampoco vale así es que las claves cambiaron.
     */
    private byte[] decrypt(byte[] key, byte[] raw, String aad, String path, Reader fresh) throws IOException, GeneralSecurityException {
        try {
            return VaultCrypto.decrypt(key, raw, aad);
        } catch (GeneralSecurityException first) {
            String from = store.lastSource();
            diagnostics.accept("No se pudo descifrar " + path + " (" + raw.length + " bytes" + (from == null ? "" : ", de " + from)
                    + "): se descarga otra vez.");
            byte[] again = fresh.read();
            if (again == null) throw new IOException("Falta un archivo del contenido. Puede que se esté actualizando: prueba en un momento.");
            try {
                return VaultCrypto.decrypt(key, again, aad);
            } catch (GeneralSecurityException second) {
                String from2 = store.lastSource();
                diagnostics.accept("Tampoco se pudo descifrar al descargarlo otra vez (" + again.length + " bytes"
                        + (from2 == null ? "" : ", de " + from2) + ", " + (Arrays.equals(raw, again) ? "igual" : "distinto") + ").");
                throw second;
            }
        }
    }

    private void reload() throws IOException {
        Accounts a = readAccounts(store);
        if (a == null || a.userSalt == null) throw new IOException("El contenido todavía no está configurado.");
        accounts = a;
    }

    private void checkKey(Unlocked u) throws IOException {
        if (u.keyVersion() != accounts.keyVersion || (u.admin() && u.adminVersion() != accounts.adminVersion)) throw new KeyChangedException();
    }

    private static void requireAdmin(Unlocked u) {
        if (u == null || !u.admin()) throw new SecurityException("Hace falta una cuenta de administrador.");
    }

    static String blobId(byte[] key, byte[] plain) throws GeneralSecurityException {
        byte[] sha = MessageDigest.getInstance("SHA-256").digest(plain);
        return VaultCrypto.hmacHex(key, "blob:" + HexFormat.of().formatHex(sha), 16);
    }

    private static List<String> referencedBlobs(Manifest m) {
        Set<String> ids = new LinkedHashSet<>(referencedBlobs(m, false));
        ids.addAll(referencedBlobs(m, true));
        return new ArrayList<>(ids);
    }

    private static List<String> referencedBlobs(Manifest m, boolean hidden) {
        Set<String> ids = new LinkedHashSet<>();
        for (Instance inst : m.instances) {
            if (inst.hidden != hidden) continue;
            for (PackFile f : inst.files) if (f.source == PackFile.Source.LOCAL && f.localFile != null) ids.add(f.localFile);
            if (inst.icon != null) ids.add(inst.icon);
            if (inst.banner != null) ids.add(inst.banner);
        }
        return new ArrayList<>(ids);
    }

    private static byte[] accountsJson(Accounts a) { return Json.GSON.toJson(a).getBytes(StandardCharsets.UTF_8); }

    private static byte[] encryptManifest(byte[] k, int version, Manifest m) throws GeneralSecurityException {
        return VaultCrypto.encrypt(k, Json.GSON.toJson(m).getBytes(StandardCharsets.UTF_8), "manifest:v" + version);
    }

    private static byte[] encryptHidden(byte[] a, int version, Manifest m) throws GeneralSecurityException {
        return VaultCrypto.encrypt(a, Json.GSON.toJson(m).getBytes(StandardCharsets.UTF_8), "hidden:v" + version);
    }

    private static byte[] encryptAdmin(byte[] a, int version, AdminSecrets s) throws GeneralSecurityException {
        return VaultCrypto.encrypt(a, Json.GSON.toJson(s).getBytes(StandardCharsets.UTF_8), "admin:v" + version);
    }

    private static String encryptProfile(byte[] k, String id, Profile p) throws GeneralSecurityException {
        return VaultCrypto.b64(VaultCrypto.encrypt(k, Json.GSON.toJson(p).getBytes(StandardCharsets.UTF_8), "profile:" + id));
    }

    private static Profile profile(byte[] k, User u) throws GeneralSecurityException {
        byte[] plain = VaultCrypto.decrypt(k, VaultCrypto.unb64(u.profile), "profile:" + u.id);
        return Json.GSON.fromJson(new String(plain, StandardCharsets.UTF_8), Profile.class);
    }

    private static String userId(Accounts a, String username) throws GeneralSecurityException {
        String norm = username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
        return VaultCrypto.hmacHex(VaultCrypto.unb64(a.userSalt), "user:" + norm, 16);
    }

    private static User find(Accounts a, String id) {
        for (User u : a.users) if (u.id.equals(id)) return u;
        return null;
    }

    private static User newUser(Accounts a, byte[] k, byte[] adminKey, String username, Role role, char[] password)
            throws GeneralSecurityException {
        User u = new User();
        u.id = userId(a, username);
        byte[] salt = VaultCrypto.random(16);
        u.salt = VaultCrypto.b64(salt);
        KeyPair kp = VaultCrypto.newKeyPair();
        byte[] kek = VaultCrypto.passwordKey(password, salt, a.iterations);
        u.priv = VaultCrypto.b64(VaultCrypto.encrypt(kek, kp.getPrivate().getEncoded(), "priv:" + u.id));
        Arrays.fill(kek, (byte) 0);
        u.pub = VaultCrypto.b64(kp.getPublic().getEncoded());
        u.key = VaultCrypto.b64(VaultCrypto.wrap(kp.getPublic(), k));
        if (adminKey != null) u.adminKey = VaultCrypto.b64(VaultCrypto.wrap(kp.getPublic(), adminKey));
        u.profile = encryptProfile(k, u.id, new Profile(username, role));
        u.created = System.currentTimeMillis();
        return u;
    }
}
