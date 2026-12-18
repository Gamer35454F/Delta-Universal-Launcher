package mclauncher.ui;

import javax.swing.JComponent;
import javax.swing.JLayeredPane;
import javax.swing.JPanel;
import javax.swing.JRootPane;
import javax.swing.JViewport;
import javax.swing.RepaintManager;
import javax.swing.RootPaneContainer;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Frame;
import java.awt.Point;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.LayoutManager;
import java.awt.RadialGradientPaint;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.event.HierarchyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.Arrays;
import java.util.Random;

/**
 * Panel negro con estrellas que flotan despacio, titilan y, de vez en cuando, una estrella fugaz.
 *
 * <p>Para gastar poco:
 * <ul>
 *   <li>Lo que hay encima (botones, textos, tarjetas) se guarda en una imagen y solo se vuelve a pintar
 *       la parte que cambia; en cada fotograma solo se dibujan las estrellas y esa imagen.</li>
 *   <li>Cada estrella es una imagen pequeña ya preparada (con su halo), no una figura que haya que rasterizar.</li>
 *   <li>20 fotogramas por segundo, y nada cuando la ventana no está activa: la animación frena poco a poco
 *       hasta pararse y arranca igual de suave al volver.</li>
 * </ul>
 */
class Starfield extends JPanel {
    private static final int FRAME_MS = 50;
    /** Segundos que tarda en frenar o arrancar al cambiar de ventana. */
    private static final double EASE_SECONDS = 1.1;

    private static final class Star {
        float x, y, depth, size, phase, twinkle;
        int tint;
    }

    private static volatile boolean animationEnabled = true;
    private static final java.util.Set<Starfield> LIVE = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

    /** Activa o quita el movimiento de las estrellas en todas las ventanas (frenan o arrancan suave). */
    static void setAnimationEnabled(boolean on) {
        animationEnabled = on;
        for (Starfield s : java.util.List.copyOf(LIVE)) s.attach();
    }

    private final Random rnd = new Random();
    private Star[] stars = new Star[0];
    private final Timer timer = new Timer(FRAME_MS, e -> tick());
    private long last = System.nanoTime();
    private double time;
    private int width, height;
    // Velocidad de la animación (0 = parada, 1 = normal) y hacia dónde va.
    private double ease, easeTarget;
    private Window window;
    private final WindowAdapter windowWatcher = new WindowAdapter() {
        @Override public void windowActivated(WindowEvent e) { setRunning(true); }
        @Override public void windowDeactivated(WindowEvent e) { setRunning(false); }
        @Override public void windowIconified(WindowEvent e) { setRunning(false); }
        @Override public void windowDeiconified(WindowEvent e) { setRunning(window != null && window.isActive()); }
    };
    // Estrella fugaz
    private double shootAt = 6 + Math.random() * 8, shootStart = -1;
    private float sx, sy, svx, svy;

    // Imagen con todo lo que va encima de las estrellas.
    private BufferedImage layer;
    private double layerScaleX = 1, layerScaleY = 1;
    private Rectangle layerDirty;
    private boolean ticking;
    private static final int TILE = 32;
    private int tileCols, tileRows;
    private boolean[] tileFull = new boolean[0];
    private int[] scanBuf = new int[TILE * TILE];

    Starfield(LayoutManager layout) {
        super(layout);
        setOpaque(true);
        setBackground(Color.BLACK);
        Manager.install();
        LIVE.add(this);
        timer.setCoalesce(true);
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & (HierarchyEvent.SHOWING_CHANGED | HierarchyEvent.PARENT_CHANGED)) != 0) attach();
        });
    }

    // ------------------------------------------------------------------ marcha / paro suave

    private void attach() {
        Window w = isShowing() ? SwingUtilities.getWindowAncestor(this) : null;
        if (w != window) {
            if (window != null) {
                window.removeWindowListener(windowWatcher);
                window.removeWindowFocusListener(windowWatcher);
            }
            window = w;
            if (w != null) {
                w.addWindowListener(windowWatcher);
                w.addWindowFocusListener(windowWatcher);
            }
        }
        if (w == null) {
            timer.stop();
            return;
        }
        boolean active = w.isActive() && !(w instanceof Frame f && (f.getExtendedState() & Frame.ICONIFIED) != 0);
        // Al aparecer por primera vez empieza ya en marcha; después, siempre con transición.
        if (!timer.isRunning() && ease == 0 && active && time == 0 && animationEnabled) ease = 1;
        setRunning(active);
    }

    private void setRunning(boolean run) {
        run = run && animationEnabled;
        easeTarget = run ? 1 : 0;
        if ((run || ease != 0) && !timer.isRunning() && isShowing()) {
            last = System.nanoTime();
            timer.start();
        }
    }

    // ------------------------------------------------------------------ estrellas

    private void ensureStars(int w, int h) {
        if (w == width && h == height) return;
        int count = Math.max(110, Math.min(520, w * h / 2400));
        Star[] old = stars;
        Star[] now = new Star[count];
        for (int i = 0; i < count; i++) {
            if (i < old.length && width > 0 && height > 0) {
                Star s = old[i];
                s.x = s.x * w / width;
                s.y = s.y * h / height;
                now[i] = s;
            } else {
                now[i] = newStar(rnd.nextFloat() * w, rnd.nextFloat() * h);
            }
        }
        stars = now;
        width = w;
        height = h;
    }

    private Star newStar(float x, float y) {
        Star s = new Star();
        s.x = x;
        s.y = y;
        // depth: 0 = lejos (pequeña, lenta), 1 = cerca (grande, rápida)
        float d = rnd.nextFloat();
        s.depth = d * d;
        s.size = 0.7f + s.depth * 1.7f + (rnd.nextInt(14) == 0 ? 1.3f : 0f);
        s.phase = rnd.nextFloat() * 6.283f;
        s.twinkle = 0.6f + rnd.nextFloat() * 2.2f;
        int r = rnd.nextInt(10);
        s.tint = r == 0 ? 1 : r == 1 ? 2 : 0;
        return s;
    }

    private void tick() {
        long now = System.nanoTime();
        double dt = Math.min(0.1, (now - last) / 1e9);
        last = now;
        // Acelera o frena con una curva suave en vez de cortar de golpe.
        if (ease != easeTarget) {
            double step = dt / EASE_SECONDS;
            ease = easeTarget > ease ? Math.min(easeTarget, ease + step) : Math.max(easeTarget, ease - step);
        }
        double speed = ease * ease * (3 - 2 * ease);
        int w = getWidth(), h = getHeight();
        if (w > 0 && h > 0 && speed > 0) {
            double sdt = dt * speed;
            time += sdt;
            ensureStars(w, h);
            for (Star s : stars) {
                s.y -= (3f + s.depth * 16f) * sdt;
                s.x += (2f + s.depth * 5f) * sdt + Math.sin(time * 0.3 + s.phase) * 0.04f * speed;
                if (s.y < -6) { s.y = h + 6; s.x = rnd.nextFloat() * w; }
                if (s.x > w + 6) s.x = -6;
            }
            if (shootStart < 0 && time > shootAt && easeTarget > 0) {
                shootStart = time;
                sx = w * (0.15f + rnd.nextFloat() * 0.7f);
                sy = h * rnd.nextFloat() * 0.4f;
                float ang = (float) Math.toRadians(150 + rnd.nextFloat() * 25);
                float v = 520 + rnd.nextFloat() * 260;
                svx = (float) Math.cos(ang) * v;
                svy = (float) Math.sin(ang) * v;
            }
            if (shootStart >= 0 && time - shootStart > 1.1) {
                shootStart = -1;
                shootAt = time + 7 + rnd.nextDouble() * 12;
            }
            ticking = true;
            try { repaint(); } finally { ticking = false; }
        }
        if (ease == 0 && easeTarget == 0) timer.stop();
    }

    // Estrellas ya dibujadas en píxeles de pantalla, y en qué momento de la animación se dibujaron.
    private BufferedImage sky;
    private int[] skyPx;
    private double skyTime = -1, skyScaleX, skyScaleY;

    @Override protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        int w = getWidth(), h = getHeight();
        AffineTransform t = g.getTransform();
        if (w <= 0 || h <= 0 || t.getShearX() != 0 || t.getShearY() != 0) {
            g.setColor(Color.BLACK);
            g.fillRect(0, 0, w, h);
            g.dispose();
            return;
        }
        // Se dibuja en píxeles reales de pantalla para que las estrellas salgan nítidas con cualquier escala.
        double scx = t.getScaleX(), scy = t.getScaleY();
        int iw = (int) Math.ceil(w * scx), ih = (int) Math.ceil(h * scy);
        ensureStars(w, h);
        if (sky == null || sky.getWidth() != iw || sky.getHeight() != ih) {
            sky = new BufferedImage(iw, ih, BufferedImage.TYPE_INT_RGB);
            skyPx = ((DataBufferInt) sky.getRaster().getDataBuffer()).getData();
            skyTime = -1;
        }
        // Solo se vuelve a dibujar el cielo si la animación avanzó; un repintado parcial (un botón) solo lo copia.
        if (skyTime != time || skyScaleX != scx || skyScaleY != scy) {
            drawSky(iw, ih, scx, scy);
            skyTime = time;
            skyScaleX = scx;
            skyScaleY = scy;
        }
        g.setTransform(AffineTransform.getTranslateInstance(t.getTranslateX(), t.getTranslateY()));
        g.drawImage(sky, 0, 0, null);
        g.setTransform(t);
        if (shootStart >= 0) {
            float age = (float) (time - shootStart);
            float life = Math.min(1f, age / 0.15f) * Math.max(0f, 1f - age / 1.1f);
            float hx = sx + svx * age, hy = sy + svy * age;
            float tx = hx - svx * 0.16f, ty = hy - svy * 0.16f;
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setPaint(new GradientPaint(hx, hy, new Color(255, 255, 255, Math.round(230 * life)), tx, ty, new Color(255, 255, 255, 0)));
            g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.drawLine(Math.round(hx), Math.round(hy), Math.round(tx), Math.round(ty));
        }
        g.dispose();
    }

    /** Pinta las estrellas píxel a píxel sobre negro (mucho más barato que una llamada de dibujo por estrella). */
    private void drawSky(int iw, int ih, double scx, double scy) {
        int[] px = skyPx;
        Arrays.fill(px, 0);
        float scale = (float) ((scx + scy) / 2);
        for (Star s : stars) {
            float tw = 0.55f + 0.45f * (float) Math.sin(time * s.twinkle + s.phase);
            float bright = Math.min(1f, (0.5f + 0.6f * s.depth) * tw);
            int level = Math.round(bright * 256);
            if (level <= 0) continue;
            double x = s.x * scx, y = s.y * scy;
            int ix = (int) Math.floor(x), iy = (int) Math.floor(y);
            Sprite sp = sprite(s.tint, s.size * scale, (int) ((x - ix) * SUB), (int) ((y - iy) * SUB));
            int n = sp.n(), x0 = ix - sp.offset(), y0 = iy - sp.offset();
            int[] sd = sp.px();
            int ry0 = Math.max(0, -y0), ry1 = Math.min(n, ih - y0);
            int rx0 = Math.max(0, -x0), rx1 = Math.min(n, iw - x0);
            for (int ry = ry0; ry < ry1; ry++) {
                int si = ry * n, di = (y0 + ry) * iw + x0;
                for (int rx = rx0; rx < rx1; rx++) {
                    int v = sd[si + rx];
                    if (v == 0) continue;
                    int d = px[di + rx];
                    int r = (d >>> 16 & 255) + ((v >>> 16 & 255) * level >> 8);
                    int gr = (d >>> 8 & 255) + ((v >>> 8 & 255) * level >> 8);
                    int b = (d & 255) + ((v & 255) * level >> 8);
                    px[di + rx] = Math.min(255, r) << 16 | Math.min(255, gr) << 8 | Math.min(255, b);
                }
            }
        }
    }

    // ------------------------------------------------------------------ capa de contenido guardada

    /** Marca una zona del contenido como cambiada (la llama el RepaintManager). */
    synchronized void contentChanged(int x, int y, int w, int h) {
        Rectangle r = new Rectangle(x - 2, y - 2, w + 4, h + 4);
        layerDirty = layerDirty == null ? r : layerDirty.union(r);
    }

    @Override protected void paintChildren(Graphics g0) {
        int w = getWidth(), h = getHeight();
        Graphics2D g = (Graphics2D) g0;
        AffineTransform t = g.getTransform();
        if (w <= 0 || h <= 0 || t.getShearX() != 0 || t.getShearY() != 0) {
            super.paintChildren(g0);
            return;
        }
        double scx = t.getScaleX(), scy = t.getScaleY();
        int iw = (int) Math.ceil(w * scx), ih = (int) Math.ceil(h * scy);
        Rectangle dirty;
        synchronized (this) {
            if (layer == null || layer.getWidth() != iw || layer.getHeight() != ih || scx != layerScaleX || scy != layerScaleY) {
                layer = new BufferedImage(iw, ih, BufferedImage.TYPE_INT_ARGB_PRE);
                layerScaleX = scx;
                layerScaleY = scy;
                layerDirty = new Rectangle(0, 0, w, h);
                tileCols = (iw + TILE - 1) / TILE;
                tileRows = (ih + TILE - 1) / TILE;
                tileFull = new boolean[tileCols * tileRows];
            }
            dirty = layerDirty;
            layerDirty = null;
        }
        if (dirty != null) {
            dirty = dirty.intersection(new Rectangle(0, 0, w, h));
            if (!dirty.isEmpty()) {
                Graphics2D lg = layer.createGraphics();
                lg.scale(scx, scy);
                lg.setRenderingHints(g.getRenderingHints());
                lg.setClip(dirty);
                lg.setComposite(AlphaComposite.Clear);
                lg.fillRect(dirty.x - 1, dirty.y - 1, dirty.width + 2, dirty.height + 2);
                lg.setComposite(AlphaComposite.SrcOver);
                super.paintChildren(lg);
                lg.dispose();
                scanTiles((int) Math.floor(dirty.x * scx) - 1, (int) Math.floor(dirty.y * scy) - 1,
                        (int) Math.ceil((dirty.x + dirty.width) * scx) + 1, (int) Math.ceil((dirty.y + dirty.height) * scy) + 1);
            }
        }
        Graphics2D d = (Graphics2D) g.create();
        d.setTransform(AffineTransform.getTranslateInstance(t.getTranslateX(), t.getTranslateY()));
        Rectangle clip = g.getClipBounds();
        if (clip == null) clip = new Rectangle(0, 0, w, h);
        int x0 = Math.max(0, (int) Math.floor(clip.x * scx)), y0 = Math.max(0, (int) Math.floor(clip.y * scy));
        int x1 = Math.min(iw, (int) Math.ceil((clip.x + clip.width) * scx));
        int y1 = Math.min(ih, (int) Math.ceil((clip.y + clip.height) * scy));
        d.clipRect(x0, y0, x1 - x0, y1 - y0);
        // Solo se copian los trozos con algo dibujado; las zonas vacías dejan ver las estrellas sin coste.
        for (int ty = y0 / TILE; ty <= (y1 - 1) / TILE && ty < tileRows; ty++) {
            int run = -1;
            for (int tx = x0 / TILE; tx <= (x1 - 1) / TILE + 1; tx++) {
                boolean full = tx <= (x1 - 1) / TILE && tx < tileCols && tileFull[ty * tileCols + tx];
                if (full && run < 0) run = tx;
                else if (!full && run >= 0) {
                    int sx0 = run * TILE, sy0 = ty * TILE;
                    int sx1 = Math.min(iw, tx * TILE), sy1 = Math.min(ih, sy0 + TILE);
                    d.drawImage(layer, sx0, sy0, sx1, sy1, sx0, sy0, sx1, sy1, null);
                    run = -1;
                }
            }
        }
        d.dispose();
    }

    /** Anota qué trozos de la capa tienen algo dibujado (rectángulo en píxeles de la imagen). */
    private void scanTiles(int x0, int y0, int x1, int y1) {
        int iw = layer.getWidth(), ih = layer.getHeight();
        var raster = layer.getRaster();
        for (int ty = Math.max(0, y0 / TILE); ty < tileRows && ty * TILE < y1; ty++) {
            for (int tx = Math.max(0, x0 / TILE); tx < tileCols && tx * TILE < x1; tx++) {
                int px = tx * TILE, py = ty * TILE;
                int tw = Math.min(TILE, iw - px), th = Math.min(TILE, ih - py);
                raster.getDataElements(px, py, tw, th, scanBuf);
                boolean any = false;
                for (int i = 0, n = tw * th; i < n; i++) if (scanBuf[i] != 0) { any = true; break; }
                tileFull[ty * tileCols + tx] = any;
            }
        }
    }

    // ------------------------------------------------------------------ estrellas preparadas

    private static final int SUB = 3;
    private static final Color[] TINTS = {Color.WHITE, new Color(0xC9DAFF), new Color(0xFFE6C7)};
    private static final java.util.Map<Integer, Sprite> SPRITES = new java.util.HashMap<>();

    /** Estrella (con su halo si es grande) a brillo máximo: color ya multiplicado por su opacidad, fila a fila. */
    private record Sprite(int[] px, int n, int offset) {}

    /** Estrella dibujada una sola vez por color, tamaño y posición dentro del píxel; luego solo se copia. */
    private static Sprite sprite(int tint, float size, int fx, int fy) {
        int sizeIdx = Math.max(0, Math.min(60, Math.round(size * 8)));
        int key = ((tint * 64 + sizeIdx) * SUB + fx) * SUB + fy;
        Sprite sp = SPRITES.get(key);
        if (sp != null) return sp;
        float sz = sizeIdx / 8f;
        boolean halo = sz > 1.3f;
        float r = halo ? sz * 4.5f : sz / 2 + 1;
        int off = (int) Math.ceil(r) + 1;
        int n = off * 2 + 1;
        BufferedImage img = new BufferedImage(n, n, BufferedImage.TYPE_INT_ARGB_PRE);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        float cx = off + (fx + 0.5f) / SUB, cy = off + (fy + 0.5f) / SUB;
        if (halo) {
            g.setPaint(new RadialGradientPaint(cx, cy, r, new float[]{0f, 0.25f, 1f},
                    new Color[]{new Color(255, 255, 255, 82), new Color(220, 230, 255, 25), new Color(255, 255, 255, 0)}));
            g.fill(new Ellipse2D.Float(cx - r, cy - r, 2 * r, 2 * r));
        }
        g.setColor(TINTS[tint]);
        g.fill(new Ellipse2D.Float(cx - sz / 2, cy - sz / 2, sz, sz));
        g.dispose();
        int[] px = img.getRGB(0, 0, n, n, null, 0, n);
        // getRGB devuelve el color sin multiplicar: sobre negro, lo que se ve es color × opacidad.
        for (int i = 0; i < px.length; i++) {
            int a = px[i] >>> 24;
            px[i] = a == 0 ? 0 : ((px[i] >>> 16 & 255) * a / 255) << 16 | ((px[i] >>> 8 & 255) * a / 255) << 8 | (px[i] & 255) * a / 255;
        }
        sp = new Sprite(px, n, off);
        SPRITES.put(key, sp);
        return sp;
    }

    // ------------------------------------------------------------------ aviso de cambios

    /**
     * Se entera de cada {@code repaint()} de la aplicación y avisa al fondo de estrellas que tenga debajo,
     * para que vuelva a pintar solo esa parte de su imagen de contenido.
     */
    static class Manager extends RepaintManager {
        static void install() {
            if (!(RepaintManager.currentManager((JComponent) null) instanceof Manager)) {
                RepaintManager.setCurrentManager(new Manager());
            }
        }

        @Override public void addDirtyRegion(JComponent c, int x, int y, int w, int h) {
            note(c, x, y, w, h);
            super.addDirtyRegion(c, x, y, w, h);
        }

        @Override public void addDirtyRegion(Window window, int x, int y, int w, int h) {
            if (window instanceof RootPaneContainer rpc && rpc.getContentPane() instanceof Starfield sf) {
                Point p = SwingUtilities.convertPoint(window, x, y, sf);
                sf.contentChanged(p.x, p.y, w, h);
            }
            super.addDirtyRegion(window, x, y, w, h);
        }

        private static void note(JComponent c, int x, int y, int w, int h) {
            if (w <= 0 || h <= 0) return;
            if (c instanceof Starfield sf && sf.ticking) return; // solo se mueven las estrellas
            if (c instanceof JViewport vp && vp.getScrollMode() != JViewport.SIMPLE_SCROLL_MODE && inStarfield(vp)) {
                // El modo "blit" pinta sin avisar; aquí se necesita saber qué cambia.
                vp.setScrollMode(JViewport.SIMPLE_SCROLL_MODE);
            }
            if (c instanceof JRootPane || c instanceof JLayeredPane) {
                JRootPane rp = SwingUtilities.getRootPane(c);
                if (rp != null && rp.getContentPane() instanceof Starfield sf) {
                    Point p = SwingUtilities.convertPoint(c, x, y, sf);
                    sf.contentChanged(p.x, p.y, w, h);
                }
                return;
            }
            int ox = x, oy = y;
            for (Component p = c; p != null; p = p.getParent()) {
                if (!p.isVisible()) return;
                if (p instanceof Starfield sf) {
                    sf.contentChanged(ox, oy, w, h);
                    return;
                }
                if (p instanceof Window) return;
                ox += p.getX();
                oy += p.getY();
            }
        }

        private static boolean inStarfield(Component c) {
            for (Container p = c.getParent(); p != null; p = p.getParent()) if (p instanceof Starfield) return true;
            return false;
        }

    }
}
