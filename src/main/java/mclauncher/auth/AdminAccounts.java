package mclauncher.auth;

import mclauncher.AppPaths;
import mclauncher.util.Json;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Cuentas de administrador (las que pueden crear, editar y borrar instancias). Para jugar no hace falta ninguna.
 *
 * <p>Nunca se guarda la contraseña: solo un hash PBKDF2-SHA256 con sal aleatoria. Tras varios intentos fallidos
 * hay que esperar cada vez más antes de volver a probar.
 *
 * <p>Ojo: con la base de datos local esto protege la interfaz del launcher, no el archivo. Cuando la base de
 * datos esté en un servidor, la comprobación tiene que hacerla el servidor.
 */
public final class AdminAccounts {
    private static final int ITERATIONS = 210_000;
    private static final int KEY_BITS = 256;
    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9_.-]{3,24}");
    public static final int MIN_PASSWORD = 8;

    private final Path file;
    private final SecureRandom random = new SecureRandom();
    private int failures;
    private long lockedUntil;

    public AdminAccounts() { this(AppPaths.root().resolve("database").resolve("admins.json")); }

    public AdminAccounts(Path file) { this.file = file; }

    private static final class Store {
        List<Account> accounts = new ArrayList<>();
    }

    private static final class Account {
        String username;
        String salt;
        String hash;
        int iterations;
        long created;
    }

    /** ¿Hay ya algún administrador? Si no, el primero que entra crea la cuenta. */
    public synchronized boolean hasAccounts() {
        return !load().accounts.isEmpty();
    }

    public synchronized List<String> usernames() {
        List<String> out = new ArrayList<>();
        for (Account a : load().accounts) out.add(a.username);
        return out;
    }

    /** Problema con el nombre o la contraseña nuevos, o null si valen. */
    public static String validate(String username, char[] password, char[] repeat) {
        if (username == null || !USERNAME.matcher(username).matches()) {
            return "El usuario debe tener de 3 a 24 caracteres: letras, números, punto, guion o guion bajo.";
        }
        if (password == null || password.length < MIN_PASSWORD) return "La contraseña debe tener al menos " + MIN_PASSWORD + " caracteres.";
        if (repeat != null && !Arrays.equals(password, repeat)) return "Las contraseñas no coinciden.";
        return null;
    }

    public synchronized void create(String username, char[] password) throws IOException {
        String problem = validate(username, password, null);
        if (problem != null) throw new IllegalArgumentException(problem);
        Store s = load();
        for (Account a : s.accounts) {
            if (a.username.equalsIgnoreCase(username)) throw new IllegalArgumentException("Ya existe un administrador con ese usuario.");
        }
        Account a = new Account();
        a.username = username;
        setPassword(a, password);
        a.created = System.currentTimeMillis();
        s.accounts.add(a);
        save(s);
    }

    /**
     * Comprueba usuario y contraseña. Devuelve el nombre tal como se registró si son correctos.
     * @throws LockedException si hay que esperar por demasiados intentos fallidos
     */
    public synchronized String verify(String username, char[] password) throws LockedException {
        long wait = lockedUntil - System.currentTimeMillis();
        if (wait > 0) throw new LockedException((wait + 999) / 1000);
        Account match = null;
        for (Account a : load().accounts) if (a.username.equalsIgnoreCase(username == null ? "" : username.trim())) match = a;
        // Se calcula el hash aunque el usuario no exista, para no delatar qué usuarios hay por el tiempo de respuesta.
        byte[] salt = match != null ? Base64.getDecoder().decode(match.salt) : new byte[16];
        byte[] expected = match != null ? Base64.getDecoder().decode(match.hash) : new byte[KEY_BITS / 8];
        byte[] got = hash(password, salt, match != null ? match.iterations : ITERATIONS);
        boolean ok = match != null && MessageDigest.isEqual(expected, got);
        if (ok) {
            failures = 0;
            return match.username;
        }
        failures++;
        if (failures >= 3) lockedUntil = System.currentTimeMillis() + Math.min(300, 5L << (failures - 3)) * 1000;
        return null;
    }

    public synchronized void changePassword(String username, char[] current, char[] next) throws IOException, LockedException {
        if (verify(username, current) == null) throw new IllegalArgumentException("La contraseña actual no es correcta.");
        String problem = validate(username, next, null);
        if (problem != null) throw new IllegalArgumentException(problem);
        Store s = load();
        for (Account a : s.accounts) if (a.username.equalsIgnoreCase(username)) setPassword(a, next);
        save(s);
    }

    /** Hay que esperar estos segundos antes de volver a intentarlo. */
    public static final class LockedException extends Exception {
        public final long seconds;

        LockedException(long seconds) {
            super("Demasiados intentos. Espera " + seconds + " s.");
            this.seconds = seconds;
        }
    }

    // ------------------------------------------------------------------

    private void setPassword(Account a, char[] password) {
        byte[] salt = new byte[16];
        random.nextBytes(salt);
        a.salt = Base64.getEncoder().encodeToString(salt);
        a.iterations = ITERATIONS;
        a.hash = Base64.getEncoder().encodeToString(hash(password, salt, ITERATIONS));
    }

    private static byte[] hash(char[] password, byte[] salt, int iterations) {
        PBEKeySpec spec = new PBEKeySpec(password == null ? new char[0] : password, salt, iterations, KEY_BITS);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        } finally {
            spec.clearPassword();
        }
    }

    private Store load() {
        if (!Files.isRegularFile(file)) return new Store();
        try {
            Store s = Json.read(file, Store.class);
            if (s == null) return new Store();
            if (s.accounts == null) s.accounts = new ArrayList<>();
            return s;
        } catch (IOException e) {
            return new Store();
        }
    }

    private void save(Store s) throws IOException {
        Files.createDirectories(file.getParent());
        Json.write(file, s);
    }

    /** Para mostrar: "dan" → "D". */
    public static String initial(String username) {
        return username == null || username.isEmpty() ? "?" : username.substring(0, 1).toUpperCase(Locale.ROOT);
    }
}
