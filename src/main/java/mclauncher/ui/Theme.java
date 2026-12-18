package mclauncher.ui;

import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GradientPaint;
import java.awt.LayoutManager;
import java.awt.RadialGradientPaint;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.event.HierarchyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.net.URI;
import java.util.Random;

/** Colores y piezas comunes: fondo negro con estrellas, tarjetas translúcidas y botones blancos con brillo. */
final class Theme {
    private Theme() {}

    static final Color BG = new Color(0x000000);
    static final Color CARD = new Color(14, 14, 18, 215);
    static final Color CARD_HOVER = new Color(26, 26, 32, 230);
    static final Color BORDER = new Color(0x222228);
    static final Color TEXT = new Color(0xF5F5F7);
    static final Color MUTED = new Color(0x9A9AA3);
    static final Color DIM = new Color(0x6A6A73);
    static final Color ACCENT = new Color(0xFFFFFF);
    static final Color LINK = new Color(0xE2E2E8);
    static final Color BADGE = new Color(0x17171C);
    static final Color BADGE_BORDER = new Color(0x34343C);
    static final Color GREEN = new Color(0x4ADE9B);
    static final Color RED = new Color(0xF0727A);

    /** Botón blanco principal (como "Subir archivo(s)"). */
    static JButton primary(String text) { return new GlowButton(text, null, GlowButton.Kind.PRIMARY); }

    /** Botón con borde blanco (como "Buscar en Modrinth"). */
    static JButton outline(String text) { return new GlowButton(text, null, GlowButton.Kind.OUTLINE); }

    /** Botón con borde, pequeño (para filas de formulario o barras). */
    static JButton small(String text) {
        GlowButton b = new GlowButton(text, null, GlowButton.Kind.OUTLINE, 5);
        b.padding(5, 12);
        return b;
    }

    /** Quita el fondo a los paneles para que se vean las estrellas (los campos de texto lo conservan). */
    static void seeThrough(java.awt.Container c) {
        for (java.awt.Component ch : c.getComponents()) {
            if (ch instanceof JPanel p && !(ch instanceof Card) && !(ch instanceof Starfield)) p.setOpaque(false);
            if (ch instanceof javax.swing.AbstractButton b && !(ch instanceof GlowButton)
                    && (ch instanceof javax.swing.JCheckBox || ch instanceof javax.swing.JRadioButton)) b.setOpaque(false);
            if (ch instanceof JLabel l) l.setOpaque(false);
            if (ch instanceof JScrollPane sp) {
                if (sp.getViewport().getView() instanceof JPanel) clear(sp);
                continue;
            }
            if (ch instanceof java.awt.Container cc) seeThrough(cc);
        }
    }

    /** Botón pequeño solo con icono (reemplazar, editar, eliminar). */
    static JButton iconButton(VIcon.Kind kind, String tooltip) {
        JButton b = new GlowButton(null, new VIcon(kind, 16, MUTED), GlowButton.Kind.ICON);
        b.setRolloverIcon(new VIcon(kind, 16, TEXT));
        b.setToolTipText(tooltip);
        return b;
    }

    /** Hace transparente un JScrollPane para que se vean las estrellas detrás. */
    static JScrollPane clear(JScrollPane sp) {
        sp.setOpaque(false);
        sp.getViewport().setOpaque(false);
        // Con fondo transparente no se puede copiar lo ya pintado al desplazar.
        sp.getViewport().setScrollMode(JViewport.SIMPLE_SCROLL_MODE);
        return sp;
    }

    static JLabel label(String text, Color color, String style) {
        JLabel l = new JLabel(text);
        l.setForeground(color);
        if (style != null) Ui.style(l, style);
        return l;
    }

    // ================================================================== botones

    /**
     * Botón dibujado a mano: blanco (o con borde blanco) y con un halo que aparece al pasar el ratón.
     * Deja un margen alrededor para poder pintar el halo dentro de sus propios límites.
     */
    static final class GlowButton extends JButton {
        enum Kind { PRIMARY, OUTLINE, ICON }

        private final Kind kind;
        private final int halo;
        private float glow, target;
        private final Timer anim;

        GlowButton(String text, Icon icon, Kind kind) {
            this(text, icon, kind, kind == Kind.ICON ? 5 : 9);
        }

        GlowButton(String text, Icon icon, Kind kind, int halo) {
            super(text, icon);
            this.kind = kind;
            this.halo = halo;
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setFocusable(false);
            setOpaque(false);
            setRolloverEnabled(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setForeground(kind == Kind.PRIMARY ? new Color(0x0A0A0C) : TEXT);
            if (kind != Kind.ICON) Ui.style(this, "font: bold");
            if (kind == Kind.ICON) padding(5, 5);
            else padding(10, 18);
            anim = new Timer(15, e -> step());
            getModel().addChangeListener(e -> {
                float t = isEnabled() && getModel().isRollover() ? 1f : 0f;
                if (t != target) {
                    target = t;
                    anim.start();
                }
            });
        }

        /** Relleno interior (sin contar el halo). */
        GlowButton padding(int vertical, int horizontal) {
            setBorder(BorderFactory.createEmptyBorder(halo + vertical, halo + horizontal, halo + vertical, halo + horizontal));
            return this;
        }

        /** Espacio que ocupa el halo alrededor del botón visible. */
        int halo() { return halo; }

        private void step() {
            float speed = target > glow ? 0.16f : 0.10f;
            if (Math.abs(target - glow) <= speed) {
                glow = target;
                anim.stop();
            } else {
                glow += target > glow ? speed : -speed;
            }
            repaint();
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            float p = halo, x = p, y = p, w = getWidth() - 2 * p, h = getHeight() - 2 * p;
            float arc = kind == Kind.ICON ? 10 : 12;
            boolean enabled = isEnabled();
            boolean pressed = getModel().isPressed() && getModel().isArmed();
            float t = enabled ? glow : 0f;

            RoundRectangle2D body = new RoundRectangle2D.Float(x, y, w, h, arc, arc);
            // Halo: capas cada vez más grandes y tenues, solo por fuera del botón.
            if (t > 0f) {
                java.awt.geom.Area outside = new java.awt.geom.Area(new java.awt.Rectangle(0, 0, getWidth(), getHeight()));
                outside.subtract(new java.awt.geom.Area(body));
                java.awt.Shape oldClip = g.getClip();
                g.clip(outside);
                int strength = kind == Kind.PRIMARY ? 46 : kind == Kind.OUTLINE ? 34 : 24;
                for (int i = halo; i >= 1; i--) {
                    float k = 1f - (i - 1f) / halo;
                    int a = Math.round(t * strength * k * k);
                    if (a <= 0) continue;
                    g.setColor(new Color(255, 255, 255, a));
                    g.fill(new RoundRectangle2D.Float(x - i, y - i, w + 2 * i, h + 2 * i, arc + 2 * i, arc + 2 * i));
                }
                g.setClip(oldClip);
            }

            switch (kind) {
                case PRIMARY -> {
                    g.setColor(!enabled ? new Color(0x2A2A30) : pressed ? new Color(0xD6D6DC) : mix(0xE9E9ED, 0xFFFFFF, t));
                    g.fill(body);
                }
                case OUTLINE -> {
                    g.setColor(new Color(255, 255, 255, pressed ? 34 : Math.round(8 + 14 * t)));
                    g.fill(body);
                    g.setColor(new Color(255, 255, 255, enabled ? Math.round(80 + 160 * t) : 40));
                    g.setStroke(new BasicStroke(1.2f));
                    g.draw(new RoundRectangle2D.Float(x + 0.6f, y + 0.6f, w - 1.2f, h - 1.2f, arc, arc));
                }
                case ICON -> {
                    int a = pressed ? 40 : Math.round(26 * t);
                    if (a > 0) {
                        g.setColor(new Color(255, 255, 255, a));
                        g.fill(body);
                    }
                }
            }
            g.dispose();
            super.paintComponent(g0);
        }

        private static Color mix(int from, int to, float t) {
            Color a = new Color(from), b = new Color(to);
            return new Color(Math.round(a.getRed() + (b.getRed() - a.getRed()) * t),
                    Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                    Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * t));
        }
    }

    // ================================================================== otras piezas

    /** Etiqueta con fondo redondeado ("1.0.0", "Neoforge", "Se activa solo"). */
    static final class Badge extends JLabel {
        private final Color bg, border;

        Badge(String text, Color fg, Color bg, Color border, boolean mono) {
            super(text);
            this.bg = bg;
            this.border = border;
            setForeground(fg);
            if (mono) setFont(new Font(Font.MONOSPACED, Font.PLAIN, getFont().getSize() - 1));
            else Ui.style(this, "font: -1 bold");
            setBorder(BorderFactory.createEmptyBorder(2, 8, 2, 8));
        }

        static Badge plain(String text) { return new Badge(text, TEXT, BADGE, BADGE_BORDER, false); }
        static Badge mono(String text) { return new Badge(text, new Color(0xCFCFD6), BADGE, null, true); }
        static Badge green(String text) { return new Badge(text, GREEN, new Color(0x0D2A20), new Color(0x2C6B52), false); }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int arc = getHeight();
            g.setColor(bg);
            g.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
            if (border != null) {
                g.setColor(border);
                g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
            }
            g.dispose();
            super.paintComponent(g0);
        }
    }

    /** Enlace que abre una URL en el navegador. */
    static JLabel link(String text, String url) {
        JLabel l = new JLabel(text, new VIcon(VIcon.Kind.EXTERNAL, 12, LINK), JLabel.LEFT);
        l.setHorizontalTextPosition(JLabel.LEFT);
        l.setIconTextGap(3);
        l.setForeground(LINK);
        Ui.style(l, "font: -1 bold");
        l.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        l.setToolTipText(url);
        l.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) { browse(l, url); }
            @Override public void mouseEntered(MouseEvent e) { l.setForeground(Color.WHITE); }
            @Override public void mouseExited(MouseEvent e) { l.setForeground(LINK); }
        });
        return l;
    }

    static void browse(JComponent parent, String url) {
        try {
            Desktop.getDesktop().browse(URI.create(url));
        } catch (Exception e) {
            Ui.error(parent, "No se pudo abrir el enlace", e);
        }
    }

    /** Panel con fondo de tarjeta redondeada y translúcida. */
    static class Card extends JPanel {
        boolean hover;
        private final int arc;

        Card(LayoutManager layout, int arc) {
            super(layout);
            this.arc = arc;
            setOpaque(false);
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(hover ? CARD_HOVER : CARD);
            g.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
            g.setColor(hover ? new Color(255, 255, 255, 60) : BORDER);
            g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
            g.dispose();
        }
    }

    static Dimension size(int w, int h) { return new Dimension(w, h); }

    /** "hace 20 h", "hace 3 d"... */
    static String ago(long ts) {
        if (ts <= 0) return "";
        long s = Math.max(0, (System.currentTimeMillis() - ts) / 1000);
        if (s < 60) return "ahora";
        if (s < 3600) return "hace " + s / 60 + " min";
        if (s < 86400) return "hace " + s / 3600 + " h";
        if (s < 86400L * 30) return "hace " + s / 86400 + " d";
        if (s < 86400L * 365) return "hace " + s / (86400L * 30) + " mes" + (s / (86400L * 30) == 1 ? "" : "es");
        return "hace " + s / (86400L * 365) + " año" + (s / (86400L * 365) == 1 ? "" : "s");
    }
}
