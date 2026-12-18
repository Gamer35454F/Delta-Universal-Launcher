import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.LocalDate;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Publica una actualización del launcher (solo en el PC del desarrollador; no va dentro del launcher).
 *
 *   java tools/PublishUpdate.java keygen                      crea la llave de firma (una sola vez)
 *   java tools/PublishUpdate.java pubkey                      muestra la llave pública
 *   java tools/PublishUpdate.java publish --jar X --out updates --build N --version V [--notes "..."]
 *
 * La llave privada está en %USERPROFILE%/.delta-launcher/update-signing.key (o --key). Nunca va al repositorio:
 * quien la tenga puede publicar código que todos los launchers ejecutarán. Guarda una copia de seguridad: sin ella
 * no se pueden publicar más actualizaciones (habría que repartir un .exe nuevo con otra llave).
 */
public class PublishUpdate {
    /** Lo que va dentro del .exe pero nunca en una actualización publicada. */
    static final Set<String> SECRETS = Set.of("mclauncher/reader.token", "mclauncher/launcher.key");

    public static void main(String[] a) throws Exception {
        if (a.length == 0) {
            System.err.println("Uso: keygen | pubkey | publish --jar X --out DIR --build N --version V [--notes T]");
            System.exit(2);
        }
        Path key = Path.of(opt(a, "--key", Path.of(System.getProperty("user.home"), ".delta-launcher", "update-signing.key").toString()));
        switch (a[0]) {
            case "keygen" -> keygen(key);
            case "pubkey" -> System.out.println(Files.readAllLines(key).get(1).trim());
            case "publish" -> publish(key, Path.of(req(a, "--jar")), Path.of(req(a, "--out")),
                    Integer.parseInt(req(a, "--build")), req(a, "--version"), opt(a, "--notes", ""));
            default -> throw new IllegalArgumentException("Orden desconocida: " + a[0]);
        }
    }

    static void keygen(Path key) throws Exception {
        if (Files.exists(key)) {
            System.out.println("Ya existe " + key + " (no se sobrescribe). Llave pública:");
            System.out.println(Files.readAllLines(key).get(1).trim());
            return;
        }
        KeyPair kp = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        Files.createDirectories(key.getParent());
        Files.writeString(key, Base64.getEncoder().encodeToString(kp.getPrivate().getEncoded()) + "\n"
                + Base64.getEncoder().encodeToString(kp.getPublic().getEncoded()) + "\n");
        System.out.println("Llave creada en " + key + ". Llave pública:");
        System.out.println(Base64.getEncoder().encodeToString(kp.getPublic().getEncoded()));
    }

    static void publish(Path key, Path fatJar, Path out, int build, String version, String notes) throws Exception {
        if (build <= 0) throw new IllegalArgumentException("--build tiene que ser mayor que 0");
        Files.createDirectories(out);
        Path latest = out.resolve("latest.json");
        int previous = 0;
        if (Files.exists(latest)) {
            Matcher m = Pattern.compile("\"build\"\\s*:\\s*(\\d+)").matcher(Files.readString(latest));
            if (m.find()) previous = Integer.parseInt(m.group(1));
        }
        if (build <= previous) {
            throw new IllegalArgumentException("Ya hay publicada la compilación " + previous
                    + ": sube launcherBuild en gradle.properties (tiene que ser mayor).");
        }

        // El jar sin los secretos que solo van dentro del .exe (el launcher los sigue leyendo del suyo).
        byte[] jar = strip(Files.readAllBytes(fatJar));
        String file = "launcher-" + build + ".jar";
        Files.write(out.resolve(file), jar);
        String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(jar));
        String json = "{\n"
                + "  \"build\": " + build + ",\n"
                + "  \"version\": \"" + esc(version) + "\",\n"
                + "  \"file\": \"" + file + "\",\n"
                + "  \"sha256\": \"" + sha + "\",\n"
                + "  \"size\": " + jar.length + ",\n"
                + "  \"date\": \"" + LocalDate.now() + "\",\n"
                + "  \"notes\": \"" + esc(notes) + "\"\n"
                + "}\n";
        byte[] manifest = json.getBytes(StandardCharsets.UTF_8);
        PrivateKey pk = KeyFactory.getInstance("Ed25519").generatePrivate(
                new PKCS8EncodedKeySpec(Base64.getDecoder().decode(Files.readAllLines(key).get(0).trim())));
        Signature s = Signature.getInstance("Ed25519");
        s.initSign(pk);
        s.update(manifest);
        Files.write(latest, manifest);
        Files.writeString(out.resolve("latest.sig"), Base64.getEncoder().encodeToString(s.sign()) + "\n");

        // Se guardan la nueva y la anterior; las demás sobran (siguen en el historial de git).
        try (Stream<Path> files = Files.list(out)) {
            for (Path p : files.toList()) {
                Matcher m = Pattern.compile("launcher-(\\d+)\\.jar").matcher(p.getFileName().toString());
                if (m.matches()) {
                    int b = Integer.parseInt(m.group(1));
                    if (b != build && b != previous) Files.delete(p);
                }
            }
        }
        System.out.println("Publicada la compilación " + build + " (" + version + "): " + out.resolve(file)
                + ", " + jar.length / 1024 + " KB, sha256 " + sha);
    }

    static byte[] strip(byte[] jar) throws IOException {
        ByteArrayOutputStream bout = new ByteArrayOutputStream();
        int removed = 0;
        try (ZipInputStream in = new ZipInputStream(new java.io.ByteArrayInputStream(jar));
             ZipOutputStream out = new ZipOutputStream(bout)) {
            for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
                if (SECRETS.contains(e.getName())) {
                    removed++;
                    continue;
                }
                ZipEntry n = new ZipEntry(e.getName());
                n.setTime(e.getTime());
                out.putNextEntry(n);
                if (!e.isDirectory()) in.transferTo(out);
                out.closeEntry();
            }
        }
        System.out.println("Quitados del jar publicado: " + removed + " archivos secretos");
        return bout.toByteArray();
    }

    static String esc(String s) {
        StringBuilder sb = new StringBuilder();
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') sb.append('\\').append(c);
            else if (c == '\n') sb.append("\\n");
            else if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
            else sb.append(c);
        }
        return sb.toString();
    }

    static String req(String[] a, String name) {
        String v = opt(a, name, null);
        if (v == null) throw new IllegalArgumentException("Falta " + name);
        return v;
    }

    static String opt(String[] a, String name, String def) {
        List<String> l = List.of(a);
        int i = l.indexOf(name);
        return i >= 0 && i + 1 < a.length ? a[i + 1] : def;
    }
}
