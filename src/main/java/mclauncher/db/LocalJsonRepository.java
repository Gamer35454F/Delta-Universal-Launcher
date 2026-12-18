package mclauncher.db;

import com.google.gson.annotations.SerializedName;
import mclauncher.AppPaths;
import mclauncher.model.Instance;
import mclauncher.model.PackFile;
import mclauncher.util.Hashing;
import mclauncher.util.IconImages;
import mclauncher.util.Json;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Base de datos local: database/instances.json + storage/&lt;id&gt;/ con los archivos subidos.
 */
public class LocalJsonRepository implements InstanceRepository {
    private static class DbFile {
        @SerializedName("schema") int schema = 1;
        @SerializedName("instances") List<Instance> instances = new ArrayList<>();
    }

    private final Path dbFile;

    public LocalJsonRepository() {
        this(AppPaths.databaseFile());
    }

    public LocalJsonRepository(Path dbFile) {
        this.dbFile = dbFile;
    }

    private synchronized DbFile readDb() throws IOException {
        if (!Files.isRegularFile(dbFile)) return new DbFile();
        DbFile db = Json.read(dbFile, DbFile.class);
        if (db == null) db = new DbFile();
        if (db.instances == null) db.instances = new ArrayList<>();
        for (Instance i : db.instances) {
            if (i.files == null) i.files = new ArrayList<>();
            if (i.cleanFolders == null) i.cleanFolders = new ArrayList<>();
        }
        return db;
    }

    @Override
    public synchronized List<Instance> list() throws IOException {
        List<Instance> list = new ArrayList<>(readDb().instances);
        list.sort(Comparator.comparing(i -> i.name == null ? "" : i.name.toLowerCase()));
        return list;
    }

    @Override
    public synchronized void save(Instance inst) throws IOException {
        DbFile db = readDb();
        if (inst.id == null || inst.id.isBlank()) inst.id = UUID.randomUUID().toString();

        Path storage = AppPaths.storage(inst.id);
        Set<String> referenced = new HashSet<>();
        for (PackFile f : inst.files) {
            if (f.source == PackFile.Source.LOCAL) {
                if (f.pendingSource != null) {
                    Path dest = storage.resolve(f.path).normalize();
                    if (!dest.startsWith(storage)) throw new IOException("Ruta no válida: " + f.path);
                    Files.createDirectories(dest.getParent());
                    if (!f.pendingSource.toAbsolutePath().normalize().equals(dest.toAbsolutePath().normalize())) {
                        Files.copy(f.pendingSource, dest, StandardCopyOption.REPLACE_EXISTING);
                    }
                    f.localFile = f.path;
                    f.sha1 = Hashing.sha1(dest);
                    f.size = Files.size(dest);
                    f.pendingSource = null;
                }
                referenced.add(storage.resolve(f.localFile).normalize().toString());
            }
        }
        // Borra del almacenamiento lo que la instancia ya no usa.
        if (Files.isDirectory(storage)) {
            try (Stream<Path> walk = Files.walk(storage)) {
                for (Path p : walk.filter(Files::isRegularFile).toList()) {
                    if (!referenced.contains(p.normalize().toString())) Files.deleteIfExists(p);
                }
            }
        }

        // Icono: se guarda como PNG de hasta 256 px en icons/<id>.png
        Path iconPath = AppPaths.icons().resolve(inst.id + ".png");
        if (inst.removeIcon) {
            Files.deleteIfExists(iconPath);
            inst.icon = null;
            inst.removeIcon = false;
        }
        if (inst.pendingIcon != null) {
            BufferedImage img = ImageIO.read(inst.pendingIcon.toFile());
            if (img == null) throw new IOException("No se pudo leer la imagen del icono: " + inst.pendingIcon);
            int s = Math.min(img.getWidth(), img.getHeight());
            BufferedImage square = img.getSubimage((img.getWidth() - s) / 2, (img.getHeight() - s) / 2, s, s);
            Files.createDirectories(iconPath.getParent());
            ImageIO.write(s > 256 ? IconImages.scale(square, 256) : square, "png", iconPath.toFile());
            inst.icon = iconPath.getFileName().toString();
            inst.pendingIcon = null;
        }

        // Fondo: PNG de hasta 1920 px de ancho en icons/<id>-banner.png
        Path bannerPath = AppPaths.icons().resolve(inst.id + "-banner.png");
        if (inst.removeBanner) {
            Files.deleteIfExists(bannerPath);
            inst.banner = null;
            inst.removeBanner = false;
        }
        if (inst.pendingBanner != null) {
            BufferedImage img = ImageIO.read(inst.pendingBanner.toFile());
            if (img == null) throw new IOException("No se pudo leer la imagen de fondo: " + inst.pendingBanner);
            if (img.getWidth() > 1920) {
                int h = Math.round(img.getHeight() * 1920f / img.getWidth());
                BufferedImage small = new BufferedImage(1920, h, BufferedImage.TYPE_INT_RGB);
                java.awt.Graphics2D g = small.createGraphics();
                g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                g.drawImage(img, 0, 0, 1920, h, null);
                g.dispose();
                img = small;
            }
            Files.createDirectories(bannerPath.getParent());
            ImageIO.write(img, "png", bannerPath.toFile());
            inst.banner = bannerPath.getFileName().toString();
            inst.pendingBanner = null;
        }

        inst.updatedAt = System.currentTimeMillis();
        db.instances.removeIf(i -> inst.id.equals(i.id));
        db.instances.add(inst);
        Json.write(dbFile, db);
    }

    @Override
    public synchronized void delete(String id) throws IOException {
        DbFile db = readDb();
        db.instances.removeIf(i -> id.equals(i.id));
        Json.write(dbFile, db);
        Files.deleteIfExists(AppPaths.icons().resolve(id + ".png"));
        Files.deleteIfExists(AppPaths.icons().resolve(id + "-banner.png"));
        Path storage = AppPaths.storage(id);
        if (Files.isDirectory(storage)) {
            try (Stream<Path> walk = Files.walk(storage)) {
                for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
            }
        }
    }

    @Override
    public Path localFile(Instance instance, PackFile file) {
        if (file.pendingSource != null) return file.pendingSource;
        Path storage = AppPaths.storage(instance.id);
        Path p = storage.resolve(file.localFile == null ? file.path : file.localFile).normalize();
        if (!p.startsWith(storage)) throw new IllegalArgumentException("Ruta no válida: " + file.localFile);
        return p;
    }

    @Override
    public Path iconFile(Instance instance) {
        if (instance.pendingIcon != null) return instance.pendingIcon;
        if (instance.removeIcon || instance.icon == null || instance.icon.isBlank()) return null;
        Path p = AppPaths.icons().resolve(instance.icon).normalize();
        return p.startsWith(AppPaths.icons()) && Files.isRegularFile(p) ? p : null;
    }

    @Override
    public Path bannerFile(Instance instance) {
        if (instance.pendingBanner != null) return instance.pendingBanner;
        if (instance.removeBanner || instance.banner == null || instance.banner.isBlank()) return null;
        Path p = AppPaths.icons().resolve(instance.banner).normalize();
        return p.startsWith(AppPaths.icons()) && Files.isRegularFile(p) ? p : null;
    }

    @Override
    public boolean isEditable() { return true; }
}
