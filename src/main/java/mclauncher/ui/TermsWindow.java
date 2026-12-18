package mclauncher.ui;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.Scrollable;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

/**
 * Condiciones de uso. Al abrir el launcher se muestran hasta que el jugador las acepta; si cambia el texto
 * ({@code /mclauncher/terms.txt}) se vuelven a pedir. También se pueden leer desde Ajustes → Soporte.
 */
public final class TermsWindow {
    private TermsWindow() {}

    private static String text;

    /** Texto de las condiciones (recurso del launcher). */
    public static synchronized String text() {
        if (text == null) {
            try (InputStream in = TermsWindow.class.getResourceAsStream("/mclauncher/terms.txt")) {
                text = in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n").strip();
            } catch (IOException e) {
                text = "";
            }
        }
        return text;
    }

    /** Huella del texto: si se cambian las condiciones, hay que aceptarlas otra vez. */
    public static String version() {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(text().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(d, 0, 8);
        } catch (Exception e) {
            return "?";
        }
    }

    /**
     * Pantalla de inicio: el jugador acepta (se llama a {@code onAccept}) o sale del launcher.
     */
    public static void showAtStartup(Runnable onAccept) {
        JFrame f = buildStartup(onAccept);
        f.setVisible(true);
    }

    /** La ventana de inicio, sin mostrarla. */
    static JFrame buildStartup(Runnable onAccept) {
        JFrame f = new JFrame("Condiciones de uso");
        f.setIconImages(Logo.windowIcons());
        f.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        f.addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) { System.exit(0); }
        });

        JCheckBox agree = new JCheckBox("He leído y acepto las condiciones de uso");
        agree.setOpaque(false);
        agree.setEnabled(false);
        JLabel scrollHint = new JLabel("Lee hasta el final para poder aceptar.");
        scrollHint.setForeground(Theme.DIM);

        JButton exit = Theme.outline("Salir");
        exit.addActionListener(e -> System.exit(0));
        JButton accept = Theme.primary("Aceptar y continuar");
        accept.setEnabled(false);
        agree.addActionListener(e -> accept.setEnabled(agree.isSelected()));
        accept.addActionListener(e -> {
            if (!agree.isSelected()) return;
            f.dispose();
            onAccept.run();
        });

        JScrollPane scroll = body();
        // La casilla se activa al llegar al final del texto (o enseguida si cabe entero).
        boolean[] ready = {false};
        Runnable checkEnd = () -> {
            if (!ready[0]) return; // hasta que el texto tenga su tamaño final
            var bar = scroll.getVerticalScrollBar();
            boolean atEnd = bar.getValue() + bar.getVisibleAmount() >= bar.getMaximum() - 8;
            if (atEnd && !agree.isEnabled()) {
                agree.setEnabled(true);
                scrollHint.setText(" ");
            }
        };
        scroll.getVerticalScrollBar().getModel().addChangeListener(e -> checkEnd.run());

        JPanel bottom = new JPanel(new BorderLayout(0, 10));
        bottom.setOpaque(false);
        bottom.setBorder(BorderFactory.createEmptyBorder(14, 32, 22, 32));
        JPanel checks = new JPanel();
        checks.setOpaque(false);
        checks.setLayout(new BoxLayout(checks, BoxLayout.Y_AXIS));
        agree.setAlignmentX(Component.LEFT_ALIGNMENT);
        scrollHint.setAlignmentX(Component.LEFT_ALIGNMENT);
        checks.add(agree);
        checks.add(Box.createVerticalStrut(4));
        checks.add(scrollHint);
        bottom.add(checks, BorderLayout.CENTER);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        buttons.setOpaque(false);
        buttons.add(exit);
        buttons.add(accept);
        bottom.add(buttons, BorderLayout.SOUTH);

        f.setContentPane(frame(scroll, bottom));
        f.getRootPane().setDefaultButton(accept);
        f.setSize(760, 700);
        f.setMinimumSize(new Dimension(560, 480));
        f.setLocationRelativeTo(null);
        f.addWindowListener(new WindowAdapter() {
            @Override public void windowOpened(WindowEvent e) {
                scroll.getVerticalScrollBar().setValue(0);
                javax.swing.Timer t = new javax.swing.Timer(350, ev -> {
                    scroll.getVerticalScrollBar().setValue(0);
                    ready[0] = true;
                    checkEnd.run();
                });
                t.setRepeats(false);
                t.start();
            }
        });
        return f;
    }

    /** Solo para leer (desde Ajustes). */
    public static void showReadOnly(Component parent, String acceptedAt) {
        Window owner = parent instanceof Window w ? w : SwingUtilities.getWindowAncestor(parent);
        JDialog d = new JDialog(owner, "Condiciones de uso", JDialog.ModalityType.APPLICATION_MODAL);
        JButton close = Theme.primary("Cerrar");
        close.addActionListener(e -> d.dispose());
        JPanel bottom = new JPanel(new BorderLayout());
        bottom.setOpaque(false);
        bottom.setBorder(BorderFactory.createEmptyBorder(14, 32, 20, 32));
        if (acceptedAt != null && !acceptedAt.isBlank()) {
            JLabel when = new JLabel("Aceptadas el " + acceptedAt + ".");
            when.setForeground(Theme.MUTED);
            bottom.add(when, BorderLayout.WEST);
        }
        bottom.add(close, BorderLayout.EAST);
        d.setContentPane(frame(body(), bottom));
        d.getRootPane().setDefaultButton(close);
        d.setSize(720, 640);
        d.setLocationRelativeTo(owner);
        d.setVisible(true);
    }

    // ------------------------------------------------------------------

    private static JComponent frame(JScrollPane body, JComponent bottom) {
        JPanel root = new Starfield(new BorderLayout());
        JPanel header = new JPanel(new BorderLayout(16, 0));
        header.setOpaque(false);
        header.setBorder(BorderFactory.createEmptyBorder(26, 32, 14, 32));
        header.add(new JLabel(Logo.icon(52)), BorderLayout.WEST);
        JPanel titles = new JPanel();
        titles.setOpaque(false);
        titles.setLayout(new BoxLayout(titles, BoxLayout.Y_AXIS));
        titles.add(Box.createVerticalGlue());
        titles.add(Ui.style(new JLabel(firstLine()), "font: +12 bold"));
        JLabel sub = new JLabel("Léelas antes de usar el launcher.");
        sub.setForeground(Theme.MUTED);
        titles.add(sub);
        titles.add(Box.createVerticalGlue());
        header.add(titles, BorderLayout.CENTER);

        Theme.Card card = new Theme.Card(new BorderLayout(), 16);
        card.add(body, BorderLayout.CENTER);
        JPanel middle = new JPanel(new BorderLayout());
        middle.setOpaque(false);
        middle.setBorder(BorderFactory.createEmptyBorder(0, 32, 0, 32));
        middle.add(card, BorderLayout.CENTER);

        root.add(header, BorderLayout.NORTH);
        root.add(middle, BorderLayout.CENTER);
        root.add(bottom, BorderLayout.SOUTH);
        return root;
    }

    private static String firstLine() {
        String t = text();
        int nl = t.indexOf('\n');
        return nl < 0 ? t : t.substring(0, nl).strip();
    }

    /** El texto, con cada apartado ("1. Independencia") como título y su párrafo debajo. */
    private static JScrollPane body() {
        Column col = new Column();
        col.setBorder(BorderFactory.createEmptyBorder(20, 24, 22, 24));
        String t = text();
        int nl = t.indexOf('\n');
        String rest = nl < 0 ? "" : t.substring(nl + 1).strip();
        boolean first = true;
        for (String block : rest.split("\n\\s*\n")) {
            String b = block.strip();
            if (b.isEmpty()) continue;
            String[] lines = b.split("\n", 2);
            if (!first) col.add(Box.createVerticalStrut(14));
            first = false;
            if (lines.length == 2 && lines[0].matches("\\d+\\.\\s+.*")) {
                JLabel h = Ui.style(new JLabel(lines[0].strip()), "font: +2 bold");
                h.setForeground(Theme.TEXT);
                h.setAlignmentX(Component.LEFT_ALIGNMENT);
                col.add(h);
                col.add(Box.createVerticalStrut(5));
                col.add(paragraph(lines[1].strip(), false));
            } else {
                col.add(paragraph(b, true));
            }
        }
        JScrollPane sp = new JScrollPane(col);
        sp.setBorder(null);
        Theme.clear(sp);
        sp.getVerticalScrollBar().setUnitIncrement(24);
        return sp;
    }

    private static JTextArea paragraph(String s, boolean plain) {
        // La altura se calcula con el ancho real de la columna (si no, el final del texto se corta).
        JTextArea a = new JTextArea(s.replace("\n", " ")) {
            @Override public Dimension getPreferredSize() {
                java.awt.Container p = getParent();
                if (p == null || p.getWidth() <= 0) return super.getPreferredSize();
                java.awt.Insets pi = p.getInsets(), in = getInsets();
                int w = p.getWidth() - pi.left - pi.right;
                javax.swing.text.View v = getUI().getRootView(this);
                v.setSize(w - in.left - in.right, Integer.MAX_VALUE);
                int h = (int) Math.ceil(v.getPreferredSpan(javax.swing.text.View.Y_AXIS)) + in.top + in.bottom;
                return new Dimension(w, h);
            }

            @Override public Dimension getMaximumSize() { return getPreferredSize(); }
        };
        a.setEditable(false);
        // Sin esto el cursor de cada párrafo mueve la vista hacia abajo al abrir.
        ((javax.swing.text.DefaultCaret) a.getCaret()).setUpdatePolicy(javax.swing.text.DefaultCaret.NEVER_UPDATE);
        a.setCaretPosition(0);
        a.setFocusable(false);
        a.setLineWrap(true);
        a.setWrapStyleWord(true);
        a.setOpaque(false);
        a.setBorder(null);
        a.setFont(new JLabel().getFont().deriveFont(13.5f));
        a.setForeground(plain ? Theme.TEXT : new Color(0xC8C8D0));
        a.setAlignmentX(Component.LEFT_ALIGNMENT);
        return a;
    }

    private static final class Column extends JPanel implements Scrollable {
        Column() {
            setOpaque(false);
            setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        }

        @Override public void setBounds(int x, int y, int width, int height) {
            boolean resized = width != getWidth();
            super.setBounds(x, y, width, height);
            if (resized) SwingUtilities.invokeLater(this::revalidate);
        }

        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 24; }
        @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return r.height - 40; }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }
}
