package mclauncher.ui;

import mclauncher.AppPaths;
import mclauncher.install.FileMetadata;
import mclauncher.model.PackFile;
import mclauncher.util.Hashing;
import mclauncher.util.Http;
import mclauncher.util.IconImages;

import javax.imageio.ImageIO;
import javax.swing.Icon;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Iconos de mods / packs: el extraído del archivo, el de Modrinth (descargado una vez) o uno de reserva. */
final class FileIcons {
    private static final ExecutorService LOADER = Executors.newFixedThreadPool(4, r -> {
        Thread t = new Thread(r, "file-icons");
        t.setDaemon(true);
        return t;
    });
    private static final Map<String, BufferedImage> IMAGES = new ConcurrentHashMap<>();
    private static final Set<String> MISSING = ConcurrentHashMap.newKeySet();
    private static final Set<String> LOADING = ConcurrentHashMap.newKeySet();

    private FileIcons() {}

    /** Icono de size×size. Si hay que descargarlo, devuelve el de reserva y llama a repaint del componente después. */
    static Icon get(PackFile f, int size, Component repaintTarget) {
        String key = key(f);
        BufferedImage img = key == null ? null : IMAGES.get(key);
        if (img == null && key != null && !MISSING.contains(key) && LOADING.add(key)) {
            LOADER.submit(() -> {
                BufferedImage loaded = load(f);
                if (loaded != null) IMAGES.put(key, loaded);
                else MISSING.add(key);
                LOADING.remove(key);
                if (loaded != null && repaintTarget != null) SwingUtilities.invokeLater(repaintTarget::repaint);
            });
        }
        return new Icon() {
            @Override public void paintIcon(Component c, Graphics g0, int x, int y) {
                BufferedImage now = key == null ? null : IMAGES.get(key);
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                RoundRectangle2D shape = new RoundRectangle2D.Float(x, y, size, size, size * 0.28f, size * 0.28f);
                if (now != null) {
                    g.setClip(shape);
                    boolean pixel = now.getWidth() < size;
                    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, pixel
                            ? RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR : RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                    g.setColor(Theme.BADGE);
                    g.fill(shape);
                    g.drawImage(now, x, y, size, size, null);
                    g.setClip(null);
                } else {
                    placeholder(g, f, x, y, size, shape);
                }
                g.setColor(new Color(255, 255, 255, 22));
                g.draw(shape);
                g.dispose();
            }
            @Override public int getIconWidth() { return size; }
            @Override public int getIconHeight() { return size; }
        };
    }

    private static void placeholder(Graphics2D g, PackFile f, int x, int y, int size, RoundRectangle2D shape) {
        boolean mod = f.category() == PackFile.Category.MODS;
        g.setColor(mod ? new Color(0x1A1A20) : new Color(0x15151A));
        g.fill(shape);
        String text = mod ? "?" : initials(f.displayName());
        g.setColor(mod ? new Color(0xD8D8DE) : new Color(0xB8B8C0));
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, Math.round(size * (text.length() > 1 ? 0.32f : 0.36f))));
        FontMetrics fm = g.getFontMetrics();
        g.drawString(text, x + (size - fm.stringWidth(text)) / 2f, y + (size - fm.getHeight()) / 2f + fm.getAscent());
    }

    private static String initials(String name) {
        StringBuilder sb = new StringBuilder();
        for (String w : name.split("[\\s_\\-.]+")) {
            if (!w.isEmpty() && Character.isLetterOrDigit(w.charAt(0))) sb.append(Character.toUpperCase(w.charAt(0)));
            if (sb.length() == 2) break;
        }
        return sb.isEmpty() ? "?" : sb.toString();
    }

    private static String key(PackFile f) {
        if (f.iconFile != null && !f.iconFile.isBlank()) return "file:" + f.iconFile;
        if (f.iconUrl != null && !f.iconUrl.isBlank()) return "url:" + f.iconUrl;
        return null;
    }

    private static BufferedImage load(PackFile f) {
        try {
            Path p;
            if (f.iconFile != null && !f.iconFile.isBlank()) {
                p = FileMetadata.iconsDir().resolve(f.iconFile).normalize();
                if (!p.startsWith(FileMetadata.iconsDir())) return null;
            } else {
                p = AppPaths.cache().resolve("icons").resolve(Hashing.sha1(f.iconUrl) + ".img");
                if (!Files.isRegularFile(p)) Http.download(f.iconUrl, p, null, 0);
            }
            if (!Files.isRegularFile(p)) return null;
            BufferedImage img = ImageIO.read(p.toFile());
            if (img == null) return null;
            int s = Math.min(img.getWidth(), img.getHeight());
            BufferedImage sq = img.getSubimage((img.getWidth() - s) / 2, (img.getHeight() - s) / 2, s, s);
            return s > 128 ? IconImages.scale(sq, 128) : sq;
        } catch (Exception e) {
            return null;
        }
    }
}
