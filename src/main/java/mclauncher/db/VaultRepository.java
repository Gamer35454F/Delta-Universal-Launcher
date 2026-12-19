package mclauncher.db;

import mclauncher.AppPaths;
import mclauncher.model.Instance;
import mclauncher.model.PackFile;
import mclauncher.util.Hashing;
import mclauncher.util.IconImages;
import mclauncher.util.Json;
import mclauncher.vault.AdminSession;
import mclauncher.vault.Vault;
import mclauncher.vault.VaultContext;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * Las instancias, directamente desde el repositorio de GitHub (cifradas). No hay copia local: la lista se descarga
 * con {@link #refresh} y, con la sesión de administrador abierta, cada cambio se guarda en GitHub al momento.
 * Los archivos se descifran solo cuando hacen falta, en una carpeta temporal que se vacía tras cada instalación.
 */
public final class VaultRepository implements InstanceRepository {
    private final VaultContext ctx;
    private final Map<String, Path> images = new ConcurrentHashMap<>();
    private volatile String lastHead;

    public VaultRepository(VaultContext ctx) { this.ctx = ctx; }

    public static Path tempDir() { return AppPaths.cache().resolve("vault-tmp"); }

    private static Path imageDir() { return AppPaths.cache().resolve("vault-img"); }

    @Override public List<Instance> list() {
        Vault.Manifest m = ctx.manifest;
        List<Instance> list = new ArrayList<>();
        if (m == null) return list;
        // Copias: quien las use no puede cambiar lo cargado.
        boolean admin = ctx.adminActive();
        for (Instance i : m.instances) if (!i.hidden || admin) list.add(Json.GSON.fromJson(Json.GSON.toJson(i), Instance.class));
        list.sort(Comparator.comparing(i -> i.name == null ? "" : i.name.toLowerCase()));
        return list;
    }

    /** Guarda la instancia en GitHub (solo con la sesión de administrador). Nunca en el hilo de la interfaz. */
    @Override public void save(Instance inst) throws IOException {
        save(inst, null);
    }

    @Override public void save(Instance inst, java.util.function.Consumer<PackFile> saved) throws IOException {
        Vault.Unlocked u = admin();
        Map<String, List<PackFile>> byBlob = new java.util.HashMap<>();
        if (inst.id == null || inst.id.isBlank()) inst.id = UUID.randomUUID().toString();
        Map<String, byte[]> blobs = new LinkedHashMap<>();
        for (PackFile f : inst.files) {
            if (f.source != PackFile.Source.LOCAL || f.pendingSource == null) continue;
            byte[] data = Files.readAllBytes(f.pendingSource);
            f.localFile = Vault.blobId(u, data);
            f.sha1 = Hashing.sha1(data);
            f.size = data.length;
            blobs.put(f.localFile, data);
            byBlob.computeIfAbsent(f.localFile, k -> new ArrayList<>()).add(f);
        }
        if (inst.removeIcon) inst.icon = null;
        if (inst.pendingIcon != null) inst.icon = image(u, iconPng(inst.pendingIcon), blobs);
        if (inst.removeBanner) inst.banner = null;
        if (inst.pendingBanner != null) inst.banner = image(u, bannerPng(inst.pendingBanner), blobs);
        inst.updatedAt = System.currentTimeMillis();
        Instance stored = Json.GSON.fromJson(Json.GSON.toJson(inst), Instance.class);
        ctx.manifest = ctx.vault.edit(u, m -> {
            // Oculta o publicada solo se cambia con setHidden: quien edita puede tener una copia de antes.
            for (Instance i : m.instances) if (stored.id.equals(i.id)) stored.hidden = i.hidden;
            m.instances.removeIf(i -> stored.id.equals(i.id));
            m.instances.add(stored);
        }, blobs, "Actualizar contenido", saved == null ? null : id -> {
            for (PackFile f : byBlob.getOrDefault(id, List.of())) saved.accept(f);
        });
        hiddenLoaded = true;
        inst.hidden = stored.hidden;
        // Ya está en GitHub: lo pendiente pasa a ser lo guardado.
        for (PackFile f : inst.files) f.pendingSource = null;
        inst.pendingIcon = null;
        inst.pendingBanner = null;
        inst.removeIcon = false;
        inst.removeBanner = false;
    }

    @Override public void delete(String id) throws IOException {
        Vault.Unlocked u = admin();
        ctx.manifest = ctx.vault.edit(u, m -> m.instances.removeIf(i -> id.equals(i.id)), Map.of(), "Actualizar contenido");
        hiddenLoaded = true;
    }

    /** Oculta una instancia a los jugadores o la publica (solo administradores). No vuelve a subir ni descargar nada. */
    public void setHidden(String id, boolean hidden) throws IOException {
        Vault.Unlocked u = admin();
        ctx.manifest = ctx.vault.edit(u, m -> {
            for (Instance i : m.instances) {
                if (!id.equals(i.id)) continue;
                i.hidden = hidden;
                i.updatedAt = System.currentTimeMillis();
            }
        }, Map.of(), "Actualizar contenido");
        hiddenLoaded = true;
    }

    /** true si lo cargado incluye las instancias ocultas (se leyeron con la sesión de administrador). */
    private volatile boolean hiddenLoaded;

    /** Al cerrar la sesión de administrador: fuera de la memoria y del disco todo lo de las instancias ocultas. */
    public void forgetHidden() {
        hiddenLoaded = false;
        Vault.Manifest m = ctx.manifest;
        if (ctx.vault != null) ctx.vault.forgetHidden();
        if (m == null) return;
        Vault.Manifest open = new Vault.Manifest();
        open.publishedAt = m.publishedAt;
        open.publishedBy = m.publishedBy;
        java.util.Set<String> keep = new java.util.HashSet<>(), gone = new java.util.HashSet<>();
        for (Instance i : m.instances) {
            if (!i.hidden) open.instances.add(i);
            for (String id : new String[]{i.icon, i.banner}) if (id != null) (i.hidden ? gone : keep).add(id);
        }
        ctx.manifest = open;
        gone.removeAll(keep);
        for (String id : gone) {
            Path p = images.remove(id);
            try {
                if (p != null) Files.deleteIfExists(p);
            } catch (IOException ignored) {
                // se borra al abrir el launcher
            }
        }
    }

    private Vault.Unlocked admin() {
        AdminSession s = ctx.admin;
        if (s == null) throw new SecurityException("Inicia sesión como administrador para editar.");
        return s.require();
    }

    @Override public Path localFile(Instance instance, PackFile file) {
        if (file.pendingSource != null) return file.pendingSource;
        try {
            Files.createDirectories(tempDir());
            Path tmp = Files.createTempFile(tempDir(), "f", ".tmp");
            byte[] data;
            try {
                data = ctx.vault.blob(ctx.unlocked, file.localFile);
            } catch (Vault.KeyChangedException e) {
                // Jugador sin cuenta: si de verdad cambiaron las claves, se abren las nuevas con la llave del launcher.
                Vault.Unlocked fresh = ctx.unlocked == null || ctx.unlocked.username() == null ? ctx.vault.reopenPublic() : null;
                if (fresh == null) throw e;
                ctx.unlocked = fresh;
                data = ctx.vault.blob(fresh, file.localFile);
            }
            Files.write(tmp, data);
            return tmp;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override public Path iconFile(Instance instance) {
        if (instance.pendingIcon != null) return instance.pendingIcon;
        if (instance.removeIcon) return null;
        return image(instance.icon);
    }

    @Override public Path bannerFile(Instance instance) {
        if (instance.pendingBanner != null) return instance.pendingBanner;
        if (instance.removeBanner) return null;
        return image(instance.banner);
    }

    /** Solo lo ya descifrado por {@link #refresh}: pintar nunca espera a la red. */
    private Path image(String id) {
        return id == null ? null : images.get(id);
    }

    @Override public boolean sharesFiles() { return true; }

    @Override public boolean isEditable() { return ctx.adminActive(); }

    /**
     * Vuelve a leer las instancias de GitHub y descifra iconos y fondos. Nunca en el hilo de la interfaz.
     * @return true si hay cambios desde la última vez
     */
    public boolean refresh() throws IOException {
        Vault.Unlocked u = ctx.unlocked;
        if (u == null || ctx.vault == null) return false;
        // Sin commits nuevos no se descarga nada (se mira cada pocos segundos).
        String head = ctx.vault.head();
        AdminSession s = ctx.admin;
        Vault.Unlocked adm = s != null && s.active() ? s.unlockedIfActive() : null;
        if (head != null && head.equals(lastHead) && ctx.manifest != null && (adm == null || hiddenLoaded)) return loadImages(u, ctx.manifest);
        Vault.Manifest m;
        try {
            m = ctx.vault.manifest(u);
        } catch (Vault.KeyChangedException e) {
            // Sin cuenta (jugador): las claves nuevas se abren igual con la llave del launcher.
            if (u.username() != null) throw e;
            Vault.Unlocked fresh = ctx.vault.reopenPublic();
            if (fresh == null) throw e;
            ctx.unlocked = u = fresh;
            m = ctx.vault.manifest(u);
        }
        boolean withHidden = false;
        if (adm != null) {
            m = ctx.vault.withHidden(adm, m);
            withHidden = true;
        }
        lastHead = head;
        loadImages(u, m);
        Vault.Manifest old = ctx.manifest;
        boolean hadHidden = hiddenLoaded;
        // Nunca se vuelve atrás: una lectura de un commit anterior no tapa lo que ya se tiene.
        if (old != null && m.publishedAt < old.publishedAt) return false;
        // Si la sesión se cerró mientras tanto, lo oculto no se queda.
        boolean stillAdmin = ctx.adminActive();
        ctx.manifest = m;
        hiddenLoaded = withHidden && stillAdmin;
        if (withHidden && !stillAdmin) forgetHidden();
        return old == null || old.publishedAt != m.publishedAt || hiddenLoaded != hadHidden;
    }

    /** Cuándo se volvió a probar una imagen que no se pudo cargar. */
    private final Map<String, Long> imageFailedAt = new ConcurrentHashMap<>();

    /**
     * Descifra los iconos y fondos que aún no estén. Una imagen que falló se vuelve a probar en la siguiente vuelta
     * (como mucho cada 20 s), no solo cuando haya contenido nuevo. true si se cargó alguna (hay que repintar).
     */
    private boolean loadImages(Vault.Unlocked u, Vault.Manifest m) throws IOException {
        boolean any = false;
        for (Instance i : m.instances) {
            for (String id : new String[]{i.icon, i.banner}) {
                if (id == null || images.containsKey(id)) continue;
                Long failed = imageFailedAt.get(id);
                if (failed != null && System.currentTimeMillis() - failed < 20_000) continue;
                try {
                    Files.createDirectories(imageDir());
                    Path p = imageDir().resolve(UUID.randomUUID() + ".img");
                    Files.write(p, ctx.vault.blob(u, id));
                    images.put(id, p);
                    imageFailedAt.remove(id);
                    any = true;
                } catch (IOException e) {
                    // sin imagen por ahora: se dibuja la inicial y se vuelve a probar
                    if (failed == null) Vault.diagnostics.accept("No se pudo cargar una imagen de «" + i.name + "»: " + e.getMessage());
                    imageFailedAt.put(id, System.currentTimeMillis());
                }
            }
        }
        return any;
    }

    private String image(Vault.Unlocked u, byte[] png, Map<String, byte[]> blobs) throws IOException {
        String id = Vault.blobId(u, png);
        blobs.put(id, png);
        Files.createDirectories(imageDir());
        Path p = imageDir().resolve(UUID.randomUUID() + ".img");
        Files.write(p, png);
        images.put(id, p);
        return id;
    }

    /** Icono: PNG cuadrado de hasta 256 px. */
    static byte[] iconPng(Path file) throws IOException {
        BufferedImage img = ImageIO.read(file.toFile());
        if (img == null) throw new IOException("No se pudo leer la imagen del icono: " + file);
        int s = Math.min(img.getWidth(), img.getHeight());
        BufferedImage square = img.getSubimage((img.getWidth() - s) / 2, (img.getHeight() - s) / 2, s, s);
        return png(s > 256 ? IconImages.scale(square, 256) : square);
    }

    /** Fondo: PNG de hasta 1920 px de ancho. */
    static byte[] bannerPng(Path file) throws IOException {
        BufferedImage img = ImageIO.read(file.toFile());
        if (img == null) throw new IOException("No se pudo leer la imagen de fondo: " + file);
        if (img.getWidth() > 1920) {
            int h = Math.round(img.getHeight() * 1920f / img.getWidth());
            BufferedImage small = new BufferedImage(1920, h, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = small.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.drawImage(img, 0, 0, 1920, h, null);
            g.dispose();
            img = small;
        }
        return png(img);
    }

    private static byte[] png(BufferedImage img) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    /** Borra los archivos descifrados temporales (tras instalar o preparar una sesión, y al abrir el launcher). */
    public static void cleanTemp(boolean includingImages) {
        List<Path> dirs = includingImages ? List.of(tempDir(), imageDir()) : List.of(tempDir());
        for (Path dir : dirs) {
            if (!Files.isDirectory(dir)) continue;
            try (Stream<Path> walk = Files.walk(dir)) {
                for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
                    if (!p.equals(dir)) Files.deleteIfExists(p);
                }
            } catch (IOException ignored) {
                // se intenta la próxima vez
            }
        }
    }
}
