package mclauncher.ui;

import com.formdev.flatlaf.FlatClientProperties;

import javax.swing.JComponent;
import javax.swing.JOptionPane;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import java.awt.Component;
import java.awt.Desktop;
import java.awt.Dimension;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

final class Ui {

    /**
     * Clic fiable para componentes propios: se dispara al soltar el botón izquierdo encima del componente, aunque el
     * ratón se haya movido un poco al pulsar. (El mouseClicked de Swing se pierde con 1 píxel de movimiento, y había
     * que pulsar varias veces.)
     */
    static void onClick(JComponent c, Runnable action) {
        c.addMouseListener(new java.awt.event.MouseAdapter() {
            private boolean armed;

            @Override public void mousePressed(java.awt.event.MouseEvent e) {
                armed = javax.swing.SwingUtilities.isLeftMouseButton(e) && !e.isPopupTrigger();
            }

            @Override public void mouseReleased(java.awt.event.MouseEvent e) {
                boolean fire = armed && javax.swing.SwingUtilities.isLeftMouseButton(e) && c.contains(e.getPoint());
                armed = false;
                if (fire) action.run();
            }
        });
    }
    private Ui() {}

    /** Añade estilo FlatLaf al que ya tenga el componente (las claves nuevas ganan). */
    static <T extends JComponent> T style(T c, String style) {
        Object old = c.getClientProperty(FlatClientProperties.STYLE);
        String merged = old instanceof String s && !s.isBlank() ? s.strip() + (s.strip().endsWith(";") ? " " : "; ") + style : style;
        c.putClientProperty(FlatClientProperties.STYLE, merged);
        return c;
    }

    static void error(Component parent, String title, Throwable e) {
        // Errores envueltos (UncheckedIOException…): se muestra el de dentro, sin nombres de clases.
        while (e instanceof java.io.UncheckedIOException && e.getCause() != null) e = e.getCause();
        String msg = e.getMessage() == null ? e.toString() : e.getMessage();
        error(parent, title, msg);
    }

    static void error(Component parent, String title, String msg) {
        JTextArea area = new JTextArea(msg);
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setOpaque(false);
        JScrollPane sp = new JScrollPane(area);
        sp.setBorder(null);
        sp.setPreferredSize(new Dimension(520, Math.min(320, 60 + msg.split("\n").length * 18)));
        JOptionPane.showMessageDialog(parent, sp, title, JOptionPane.ERROR_MESSAGE);
    }

    static void openFolder(Component parent, Path dir) {
        try {
            Files.createDirectories(dir);
            Desktop.getDesktop().open(dir.toFile());
        } catch (IOException | UnsupportedOperationException e) {
            error(parent, "No se pudo abrir la carpeta", e);
        }
    }

    static String humanSize(long bytes) {
        if (bytes <= 0) return "—";
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format("%.1f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024) return String.format("%.1f MB", bytes / (1024.0 * 1024));
        return String.format("%.2f GB", bytes / (1024.0 * 1024 * 1024));
    }
}
