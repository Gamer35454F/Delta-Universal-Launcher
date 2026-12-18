package mclauncher.ui;

import javax.imageio.ImageIO;
import javax.swing.Icon;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Logo del launcher (icono de la ventana, de la barra de tareas y de la barra lateral). */
final class Logo {
    private Logo() {}

    private static final BufferedImage IMAGE = load();
    private static final Map<Integer, BufferedImage> SCALED = new HashMap<>();

    private static BufferedImage load() {
        try (InputStream in = Logo.class.getResourceAsStream("/mclauncher/logo.png")) {
            return in == null ? null : ImageIO.read(in);
        } catch (Exception e) {
            return null;
        }
    }

    static boolean available() { return IMAGE != null; }

    /** El logo a {@code size}×{@code size} píxeles, reducido por pasos para que no salga dentado. */
    static synchronized BufferedImage scaled(int size) {
        BufferedImage cached = SCALED.get(size);
        if (cached != null) return cached;
        BufferedImage img = IMAGE;
        int w = img.getWidth();
        while (w / 2 >= size) {
            w /= 2;
            img = resize(img, w);
        }
        if (w != size) img = resize(img, size);
        SCALED.put(size, img);
        return img;
    }

    private static BufferedImage resize(BufferedImage src, int size) {
        BufferedImage out = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(src, 0, 0, size, size, null);
        g.dispose();
        return out;
    }

    /** Tamaños para la ventana y la barra de tareas de Windows. */
    static List<Image> windowIcons() {
        List<Image> list = new ArrayList<>();
        if (IMAGE == null) return list;
        for (int s : new int[]{16, 20, 24, 32, 40, 48, 64, 128, 256}) list.add(scaled(s));
        return list;
    }

    /**
     * Pone el logo a toda ventana que se abra sin icono propio (diálogos, avisos de JOptionPane...),
     * para que nunca aparezca la taza de café de Java.
     */
    static void applyToAllWindows() {
        if (IMAGE == null) return;
        List<Image> icons = windowIcons();
        java.awt.Toolkit.getDefaultToolkit().addAWTEventListener(e -> {
            if (e.getID() == java.awt.event.WindowEvent.WINDOW_OPENED && e.getSource() instanceof java.awt.Window w
                    && w.getIconImages().isEmpty()) {
                w.setIconImages(icons);
            }
        }, java.awt.AWTEvent.WINDOW_EVENT_MASK);
    }

    /** Icono nítido con cualquier escala de pantalla. */
    static Icon icon(int size) {
        return new Icon() {
            @Override public void paintIcon(Component c, Graphics g0, int x, int y) {
                if (IMAGE == null) return;
                Graphics2D g = (Graphics2D) g0;
                AffineTransform t = g.getTransform();
                int device = (int) Math.round(size * Math.max(1, t.getScaleX()));
                g.drawImage(scaled(device), x, y, size, size, null);
            }

            @Override public int getIconWidth() { return size; }

            @Override public int getIconHeight() { return size; }
        };
    }
}
