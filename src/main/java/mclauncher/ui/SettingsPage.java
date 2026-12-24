package mclauncher.ui;

import mclauncher.AppPaths;
import mclauncher.mc.MinecraftRoot;
import mclauncher.model.Settings;
import mclauncher.util.Downloads;
import mclauncher.util.JvmArgs;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JSpinner;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.Scrollable;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * Pantalla de ajustes del launcher (para todas las instancias de esta PC): General a la izquierda y el resto en tarjetas a la derecha.
 * Cada cambio se guarda solo; los que afectan al juego también actualizan los perfiles del launcher oficial.
 */
final class SettingsPage extends JPanel {
    private final Settings settings;
    private final Runnable save;
    private final Runnable profilesChanged;
    private final Timer saveTimer;
    private boolean profilesDirty;

    // Almacenamiento: tamaños que se calculan al abrir la pantalla
    private final JLabel storageSize = muted("…"), runtimeSize = muted("…"), cacheSize = muted("…");

    SettingsPage(Settings settings, Runnable save, Runnable profilesChanged) {
        super(null);
        this.settings = settings;
        this.save = save;
        this.profilesChanged = profilesChanged;
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(12, 16, 12, 6));
        saveTimer = new Timer(600, e -> flush());
        saveTimer.setRepeats(false);

        // General, fijo a la izquierda; lo demás, a la derecha en tarjetas que se desplazan.
        generalCard = new Theme.Card(new BorderLayout(), 100);
        generalCard.setBorder(BorderFactory.createEmptyBorder(26, 30, 26, 14));
        generalCard.add(scroll(general()), BorderLayout.CENTER);
        Stack column = new Stack(12);
        column.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 6));
        column.add(memory());
        column.add(support());
        column.add(updates());
        column.add(storage());
        column.add(jvmArgs());
        column.add(terms());
        rest = scroll(column);
        add(generalCard);
        add(rest);
        addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override public void componentShown(java.awt.event.ComponentEvent e) { refreshSizes(); }
        });
    }

    private final JComponent generalCard, rest;

    @Override public void doLayout() {
        var in = getInsets();
        int w = getWidth() - in.left - in.right, h = getHeight() - in.top - in.bottom, gap = 14;
        int left = Math.round((w - gap) * 0.54f);
        generalCard.setBounds(in.left, in.top, left, h);
        rest.setBounds(in.left + left + gap, in.top, w - left - gap, h);
    }

    /** Guarda lo pendiente (al salir de la pantalla). */
    void flush() {
        saveTimer.stop();
        save.run();
        if (profilesDirty) {
            profilesDirty = false;
            profilesChanged.run();
        }
    }

    private void changed(boolean affectsProfiles) {
        profilesDirty |= affectsProfiles;
        saveTimer.restart();
    }

    // ================================================================== tarjetas

    private Stack general() {
        Toggle anim = new Toggle("Estrellas en movimiento", settings.animatedBackground, on -> {
            settings.animatedBackground = on;
            Starfield.setAnimationEnabled(on);
            changed(false);
        });

        JTextField mcDir = new JTextField(settings.minecraftDir);
        mcDir.putClientProperty("JTextField.placeholderText", MinecraftRoot.defaultMinecraftDir().toString());
        onText(mcDir, t -> { settings.minecraftDir = t.trim(); changed(true); });
        JButton browseMc = Theme.small("Examinar...");
        browseMc.addActionListener(e -> {
            String cur = mcDir.getText().trim();
            Path p = FilePicker.folder(this, "Carpeta .minecraft del launcher oficial",
                    cur.isEmpty() ? MinecraftRoot.defaultMinecraftDir() : Path.of(cur));
            if (p != null) mcDir.setText(p.toString());
        });

        JSpinner w = number(settings.defaultWidth, 7680), h = number(settings.defaultHeight, 4320);
        w.addChangeListener(e -> { settings.defaultWidth = (int) w.getValue(); changed(true); });
        h.addChangeListener(e -> { settings.defaultHeight = (int) h.getValue(); changed(true); });
        JPanel size = new JPanel(new GridLayout(1, 2, 14, 0));
        size.setOpaque(false);
        size.add(labeled("Ancho", w));
        size.add(labeled("Alto", h));
        Toggle full = new Toggle("Abrir en pantalla completa", settings.fullscreen, on -> {
            settings.fullscreen = on;
            changed(false);
        });

        JLabel value = muted("");
        JSlider threads = new JSlider(1, 16, Math.max(1, Math.min(16, settings.downloadThreads)));
        threads.setOpaque(false);
        threads.setSnapToTicks(true);
        threads.setMinorTickSpacing(1);
        Runnable show = () -> value.setText(threads.getValue() == 1 ? "1 archivo a la vez" : threads.getValue() + " archivos a la vez");
        show.run();
        threads.addChangeListener(e -> {
            show.run();
            if (!threads.getValueIsAdjusting()) {
                settings.downloadThreads = threads.getValue();
                Downloads.setParallel(settings.downloadThreads);
                changed(false);
            }
        });

        Stack s = new Stack(20);
        s.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 14));
        s.add(group(4, title("General"), new Text("Para todas las instancias de esta PC.", Theme.MUTED, 0)));
        s.add(group(8, subtitle("Fondo animado"), anim));
        s.add(group(8, subtitle("Launcher oficial de Minecraft"), fieldRow(mcDir, browseMc),
                hint("Su carpeta .minecraft, donde está versions/.")));
        s.add(group(8, subtitle("Ventana del juego"), size, hint("Deja 0 para usar el tamaño normal de Minecraft."), full,
                hint("La pantalla completa se aplica al instalar o reparar.")));
        s.add(group(6, titleRow(subtitle("Descargas simultáneas"), value), threads,
                hint("Bájalo si tu conexión es lenta o se corta.")));
        s.add(hint("Fabric, Forge y NeoForge no los instala este launcher: cada jugador instala el que pide la instancia."));
        return s;
    }

    private JComponent memory() {
        long totalMb = totalMemoryMb();
        int maxMb = (int) Math.max(4096, Math.min(32768, totalMb - 2048) / 512 * 512);
        JLabel ramValue = Ui.style(new JLabel(), "font: +2 bold");
        JSlider ram = new JSlider(0, maxMb, Math.min(maxMb, settings.defaultRamMb));
        ram.setOpaque(false);
        ram.setMinorTickSpacing(512);
        ram.setSnapToTicks(true);
        Runnable showRam = () -> ramValue.setText(ram.getValue() == 0 ? "La que recomienda cada instancia" : gb(ram.getValue()));
        showRam.run();
        ram.addChangeListener(e -> {
            showRam.run();
            if (!ram.getValueIsAdjusting()) {
                settings.defaultRamMb = ram.getValue();
                changed(true);
            }
        });
        return card("Memoria", ramValue, ram, hint("Tu PC tiene " + gb(totalMb) + ". Deja libre al menos 2 GB para "
                + (mclauncher.util.OsInfo.isWindows() ? "Windows." : "el sistema.")));
    }

    private JComponent support() {
        String info = AppPaths.APP_NAME + " " + mclauncher.update.Version.describe()
                + "\nJava " + System.getProperty("java.version") + " (" + System.getProperty("java.vendor") + ")"
                + "\n" + System.getProperty("os.name") + " " + System.getProperty("os.version") + " " + System.getProperty("os.arch")
                + "\nMemoria: " + gb(totalMemoryMb());
        JButton copy = Theme.small("Copiar información");
        copy.addActionListener(e -> {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(info), null);
            copy.setText("Copiado");
            Timer t = new Timer(1500, ev -> copy.setText("Copiar información"));
            t.setRepeats(false);
            t.start();
        });
        copy.setToolTipText("Si algo falla, pégalo junto con el registro al pedir ayuda");

        JButton openLog = Theme.small("Abrir registro");
        openLog.setToolTipText("Lo que hace el launcher: descargas, instalaciones y errores");
        openLog.addActionListener(e -> {
            Path log = AppPaths.logs().resolve("launcher.log");
            try {
                if (!Files.isRegularFile(log)) {
                    JOptionPane.showMessageDialog(this, "Todavía no hay nada en el registro.", "Registro", JOptionPane.INFORMATION_MESSAGE);
                    return;
                }
                mclauncher.util.SystemOpen.path(log);
            } catch (Exception ex) {
                Ui.error(this, "No se pudo abrir el registro", ex);
            }
        });
        JButton openLogs = Theme.small("Carpeta de registros");
        openLogs.addActionListener(e -> {
            try {
                Files.createDirectories(AppPaths.logs());
            } catch (IOException ignored) {
                // se intenta abrir igualmente
            }
            Ui.openFolder(this, AppPaths.logs());
        });
        return card("Soporte", new Text(info, Theme.TEXT, 0), new Buttons(openLog, copy, openLogs));
    }

    private static String updateText() {
        mclauncher.update.Release r = mclauncher.update.Updater.downloaded();
        String now = "Versión " + mclauncher.update.Version.describe() + ".";
        return r != null && r.build() > mclauncher.update.Version.BUILD
                ? now + " Descargada la " + r.version() + " (compilación " + r.build() + "): se usa al reiniciar." : now;
    }

    /** Se buscan solas; aquí se puede buscar ya. */
    private JComponent updates() {
        Text state = new Text(updateText(), Theme.TEXT, 0);
        state.addHierarchyListener(e -> {
            if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) != 0 && state.isShowing()) state.setText(updateText());
        });
        JButton check = Theme.small("Buscar ahora");
        check.addActionListener(e -> {
            check.setEnabled(false);
            state.setText("Buscando…");
            Thread t = new Thread(() -> {
                String msg;
                mclauncher.update.Release found = null;
                try {
                    found = mclauncher.update.Updater.check(mclauncher.vault.VaultConfig.get());
                    msg = found == null ? "Tienes la última versión (" + mclauncher.update.Version.describe() + ")." : null;
                } catch (Exception ex) {
                    msg = "No se pudo buscar: " + ex.getMessage();
                }
                mclauncher.update.Release r = found;
                String m = msg;
                SwingUtilities.invokeLater(() -> {
                    check.setEnabled(true);
                    state.setText(r != null ? updateText() : m);
                    if (r != null) UpdatePrompt.offer(this, r);
                });
            }, "buscar-actualizacion");
            t.setDaemon(true);
            t.start();
        });
        return card("Actualizaciones", state, hint("El launcher las busca e instala solo."), new Buttons(check));
    }

    private JComponent storage() {
        JButton open = Theme.small("Abrir carpeta del launcher");
        open.setToolTipText(AppPaths.root().toString());
        open.addActionListener(e -> Ui.openFolder(this, AppPaths.root()));
        JButton delRuntime = Theme.small("Borrar");
        delRuntime.setToolTipText("Ya no se usa: se puede borrar");
        delRuntime.addActionListener(e -> clearFolder(AppPaths.runtimes(), "el Java que descargaban versiones anteriores",
                "Ya no se usa."));
        JButton delCache = Theme.small("Vaciar");
        delCache.setToolTipText("Se puede vaciar sin perder nada");
        delCache.addActionListener(e -> clearFolder(AppPaths.cache(), "la caché de descargas",
                "Los archivos se vuelven a descargar cuando hagan falta."));
        JButton openStorage = Theme.small("Abrir");
        openStorage.setToolTipText("Mods, configs y packs propios de cada instancia");
        openStorage.addActionListener(e -> Ui.openFolder(this, AppPaths.root().resolve("storage")));
        return card("Almacenamiento",
                sizeRow("Caché de descargas", cacheSize, delCache),
                sizeRow("Archivos de las instancias", storageSize, openStorage),
                sizeRow("Java de versiones anteriores", runtimeSize, delRuntime),
                new Buttons(open));
    }

    private JComponent jvmArgs() {
        String example = "-XX:+UseG1GC -XX:MaxGCPauseMillis=100";
        Text jvm = new Text(settings.defaultJvmArgs, Theme.TEXT, 3) {
            @Override protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                if (getText().isEmpty()) {
                    // Ejemplo en gris mientras está vacío.
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                    g2.setColor(Theme.DIM);
                    var in = getInsets();
                    g2.drawString(example, in.left, in.top + g2.getFontMetrics().getAscent());
                    g2.dispose();
                }
            }
        };
        jvm.setFont(new java.awt.Font(java.awt.Font.MONOSPACED, java.awt.Font.PLAIN, jvm.getFont().getSize() - 1));
        Text warn = new Text("", Theme.RED, 0);
        Runnable check = () -> {
            List<String> bad = JvmArgs.removed(jvm.getText());
            warn.setText(bad.isEmpty() ? "" : "Se quitarán: " + String.join(" ", bad));
            warn.setVisible(!bad.isEmpty());
        };
        check.run();
        onText(jvm, t -> { settings.defaultJvmArgs = t.trim(); check.run(); changed(true); });
        return card("Argumentos de Java", jvm, warn,
                hint("Avanzado. Se quitan las opciones que ejecutan programas y -Xmx/-Xms (la memoria se elige arriba)."));
    }

    private JComponent terms() {
        JButton terms = Theme.small("Ver condiciones");
        terms.addActionListener(e -> TermsWindow.showReadOnly(this, settings.termsAcceptedAt));
        return card("Condiciones de uso", new Text(settings.termsAcceptedAt == null || settings.termsAcceptedAt.isBlank()
                ? "Las que aceptaste al abrir el launcher." : "Aceptadas el " + settings.termsAcceptedAt + ".", Theme.TEXT, 0), new Buttons(terms));
    }

    // ================================================================== almacenamiento

    private void refreshSizes() {
        for (JLabel l : new JLabel[]{storageSize, runtimeSize, cacheSize}) l.setText("calculando…");
        Thread t = new Thread(() -> {
            String s = human(folderSize(AppPaths.root().resolve("storage")));
            String r = human(folderSize(AppPaths.runtimes()));
            String c = human(folderSize(AppPaths.cache()));
            SwingUtilities.invokeLater(() -> {
                storageSize.setText(s);
                runtimeSize.setText(r);
                cacheSize.setText(c);
            });
        }, "tamaños");
        t.setDaemon(true);
        t.start();
    }

    private void clearFolder(Path dir, String what, String note) {
        int r = JOptionPane.showConfirmDialog(this, "¿Borrar " + what + "?\n" + note, "Liberar espacio",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (r != JOptionPane.OK_OPTION) return;
        Thread t = new Thread(() -> {
            int failed = 0;
            if (Files.isDirectory(dir)) {
                try (Stream<Path> walk = Files.walk(dir)) {
                    for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
                        if (p.equals(dir)) continue;
                        try {
                            Files.delete(p);
                        } catch (IOException e) {
                            failed++;
                        }
                    }
                } catch (IOException e) {
                    failed++;
                }
            }
            int f = failed;
            SwingUtilities.invokeLater(() -> {
                refreshSizes();
                if (f > 0) {
                    JOptionPane.showMessageDialog(this, f + " archivo(s) no se pudieron borrar porque están en uso.",
                            "Liberar espacio", JOptionPane.WARNING_MESSAGE);
                }
            });
        }, "liberar-espacio");
        t.setDaemon(true);
        t.start();
    }

    private static long folderSize(Path dir) {
        if (!Files.isDirectory(dir)) return 0;
        try (Stream<Path> walk = Files.walk(dir)) {
            return walk.filter(Files::isRegularFile).mapToLong(p -> {
                try {
                    return Files.size(p);
                } catch (IOException e) {
                    return 0;
                }
            }).sum();
        } catch (IOException | RuntimeException e) {
            return 0;
        }
    }

    private static String human(long bytes) {
        if (bytes < 1024 * 1024) return Math.max(0, bytes / 1024) + " KB";
        if (bytes < 1024L * 1024 * 1024) return String.format("%.1f MB", bytes / 1048576.0);
        return String.format("%.2f GB", bytes / 1073741824.0);
    }

    private static long totalMemoryMb() {
        try {
            var os = (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
            return os.getTotalMemorySize() / (1024 * 1024);
        } catch (Throwable e) {
            return 8192;
        }
    }

    private static String gb(long mb) {
        return mb % 1024 == 0 ? mb / 1024 + " GB" : String.format("%.1f GB", mb / 1024.0);
    }

    // ================================================================== piezas

    /** Tarjeta redondeada con su título y lo que lleva debajo. */
    private static JComponent card(String title, JComponent... body) {
        Theme.Card card = new Theme.Card(new BorderLayout(), 56);
        card.setBorder(BorderFactory.createEmptyBorder(18, 22, 18, 22));
        Stack s = new Stack(10);
        s.add(title(title));
        for (JComponent c : body) s.add(c);
        card.add(s);
        return card;
    }

    private static Stack group(int gap, JComponent... items) {
        Stack s = new Stack(gap);
        for (JComponent c : items) s.add(c);
        return s;
    }

    /** Alto que necesita algo cuyo texto o botones pasan a otra línea según el ancho. */
    private interface Fluid { int heightFor(int width); }

    private static int heightFor(Component c, int width) {
        if (c instanceof Theme.Card card) {
            var in = card.getInsets();
            return ((Fluid) card.getComponent(0)).heightFor(width - in.left - in.right) + in.top + in.bottom;
        }
        return c instanceof Fluid f ? f.heightFor(width) : c.getPreferredSize().height;
    }

    /** Uno debajo de otro, a todo el ancho y con el alto que pida cada uno para ese ancho. */
    private static final class Stack extends JPanel implements Scrollable, Fluid {
        private final int gap;

        Stack(int gap) {
            super(null);
            this.gap = gap;
            setOpaque(false);
        }

        @Override public int heightFor(int width) {
            var in = getInsets();
            int h = 0;
            for (Component c : getComponents()) {
                if (c.isVisible()) h += (h == 0 ? 0 : gap) + SettingsPage.heightFor(c, width - in.left - in.right);
            }
            return h + in.top + in.bottom;
        }

        @Override public void doLayout() {
            var in = getInsets();
            int w = getWidth() - in.left - in.right, y = in.top;
            for (Component c : getComponents()) {
                if (!c.isVisible()) continue;
                int h = SettingsPage.heightFor(c, w);
                c.setBounds(in.left, y, c instanceof Toggle ? Math.min(w, c.getPreferredSize().width) : w, h);
                y += h + gap;
            }
        }

        @Override public Dimension getPreferredSize() {
            int w = getParent() instanceof javax.swing.JViewport v ? v.getWidth() : getWidth();
            return new Dimension(100, heightFor(Math.max(60, w)));
        }

        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 24; }
        @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return r.height - 40; }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }

    /** Texto que pasa de línea. Con rows > 0 se puede escribir en él y ocupa al menos esas líneas. */
    private static class Text extends JTextArea implements Fluid {
        private final int rows;

        Text(String text, Color color, int rows) {
            super(text);
            this.rows = rows;
            setLineWrap(true);
            setWrapStyleWord(rows == 0);
            setForeground(color);
            setFont(new JLabel().getFont());
            if (rows > 0) {
                setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(new Color(0x2A2A31)),
                        BorderFactory.createEmptyBorder(7, 9, 7, 9)));
                return;
            }
            setEditable(false);
            setFocusable(false);
            setOpaque(false);
            setBorder(null);
            setCursor(Cursor.getDefaultCursor());
            // Cambiar el texto no debe desplazar la columna hasta aquí.
            ((javax.swing.text.DefaultCaret) getCaret()).setUpdatePolicy(javax.swing.text.DefaultCaret.NEVER_UPDATE);
        }

        @Override public int heightFor(int width) {
            var in = getInsets();
            javax.swing.text.View v = getUI().getRootView(this);
            v.setSize(Math.max(20, width - in.left - in.right), Integer.MAX_VALUE);
            return Math.max((int) Math.ceil(v.getPreferredSpan(javax.swing.text.View.Y_AXIS)), rows * getRowHeight()) + in.top + in.bottom;
        }
    }

    /** Botones pequeños seguidos; los que no caben pasan a la línea de abajo. */
    private static final class Buttons extends JPanel implements Fluid {
        private static final int HALO = 5;

        Buttons(JButton... buttons) {
            super(null);
            setOpaque(false);
            for (JButton b : buttons) add(b);
        }

        @Override public int heightFor(int width) { return place(width, false); }

        @Override public void doLayout() { place(getWidth(), true); }

        /** El margen del brillo del primer botón queda fuera, para que se vea alineado con el texto. */
        private int place(int width, boolean move) {
            int x = -HALO, y = 0, row = 0;
            for (Component c : getComponents()) {
                Dimension d = c.getPreferredSize();
                if (x > 0 && x + d.width > width + HALO) {
                    x = -HALO;
                    y += row;
                }
                if (move) c.setBounds(x, y, d.width, d.height);
                x += d.width;
                row = d.height;
            }
            return y + row;
        }
    }

    private static JScrollPane scroll(JComponent c) {
        JScrollPane sp = new JScrollPane(c);
        sp.setBorder(null);
        Theme.clear(sp);
        sp.getVerticalScrollBar().setUnitIncrement(24);
        sp.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        return sp;
    }

    private static JLabel title(String text) { return Ui.style(new JLabel(text), "font: +7 bold"); }

    private static JLabel subtitle(String text) { return Ui.style(new JLabel(text), "font: +1 bold"); }

    private static JLabel muted(String text) {
        JLabel l = new JLabel(text);
        l.setForeground(Theme.MUTED);
        return l;
    }

    private static JComponent hint(String text) {
        Text t = new Text(text, Theme.MUTED, 0);
        t.setFont(t.getFont().deriveFont(t.getFont().getSize2D() - 1));
        return t;
    }

    private static JPanel titleRow(JLabel title, JLabel value) {
        JPanel p = new JPanel(new BorderLayout(10, 0));
        p.setOpaque(false);
        p.add(title, BorderLayout.WEST);
        p.add(value, BorderLayout.EAST);
        return p;
    }

    private static JPanel fieldRow(JTextField field, JButton button) {
        JPanel p = new JPanel(new BorderLayout(4, 0));
        p.setOpaque(false);
        p.add(field, BorderLayout.CENTER);
        p.add(button, BorderLayout.EAST);
        return p;
    }

    private static JPanel labeled(String label, JComponent c) {
        JPanel p = new JPanel(new BorderLayout(0, 6));
        p.setOpaque(false);
        p.add(muted(label), BorderLayout.NORTH);
        p.add(c, BorderLayout.CENTER);
        return p;
    }

    private static JPanel sizeRow(String title, JLabel size, JButton action) {
        JPanel p = new JPanel(new BorderLayout(8, 0));
        p.setOpaque(false);
        JPanel text = new JPanel(new GridLayout(2, 1, 0, 1));
        text.setOpaque(false);
        text.add(new JLabel(title));
        text.add(size);
        p.add(text, BorderLayout.CENTER);
        p.add(action, BorderLayout.EAST);
        return p;
    }

    private static JSpinner number(int value, int max) {
        JSpinner s = new JSpinner(new SpinnerNumberModel(Math.max(0, Math.min(max, value)), 0, max, 10));
        s.setEditor(new JSpinner.NumberEditor(s, "#"));
        s.setPreferredSize(new Dimension(160, 38));
        return s;
    }

    private static void onText(javax.swing.text.JTextComponent c, Consumer<String> action) {
        c.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { action.accept(c.getText()); }
            @Override public void removeUpdate(DocumentEvent e) { action.accept(c.getText()); }
            @Override public void changedUpdate(DocumentEvent e) { action.accept(c.getText()); }
        });
    }

    private static Color blend(Color a, Color b, float t) {
        return new Color(Math.round(a.getRed() + (b.getRed() - a.getRed()) * t),
                Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * t));
    }

    /** Interruptor con su texto al lado; el botón se desliza al cambiar. */
    static final class Toggle extends JComponent {
        private final String text;
        private final Consumer<Boolean> onChange;
        private boolean on;
        private float pos;
        private final Timer anim;

        Toggle(String text, boolean on, Consumer<Boolean> onChange) {
            this.text = text;
            this.on = on;
            this.pos = on ? 1 : 0;
            this.onChange = onChange;
            setFont(new JLabel().getFont());
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            anim = new Timer(15, e -> {
                float target = this.on ? 1 : 0;
                pos += (target - pos) * 0.35f;
                if (Math.abs(target - pos) < 0.02f) {
                    pos = target;
                    ((Timer) e.getSource()).stop();
                }
                repaint();
            });
            addMouseListener(new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) {
                    if (!SwingUtilities.isLeftMouseButton(e)) return;
                    Toggle.this.on = !Toggle.this.on;
                    anim.start();
                    onChange.accept(Toggle.this.on);
                }
            });
        }

        @Override public Dimension getPreferredSize() {
            var fm = getFontMetrics(getFont());
            return new Dimension(36 + 12 + fm.stringWidth(text) + 2, Math.max(22, fm.getHeight()) + 2);
        }

        @Override public Dimension getMaximumSize() { return getPreferredSize(); }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int h = getHeight(), th = 20, tw = 36, ty = (h - th) / 2;
            g.setColor(blend(new Color(0x2A2A31), Color.WHITE, pos));
            g.fillRoundRect(0, ty, tw, th, th, th);
            int knob = th - 6;
            int kx = 3 + Math.round((tw - knob - 6) * pos);
            g.setColor(blend(new Color(0x9A9AA3), new Color(0x0A0A0C), pos));
            g.fillOval(kx, ty + 3, knob, knob);
            g.setFont(getFont());
            g.setColor(Theme.TEXT);
            var fm = g.getFontMetrics();
            g.drawString(text, tw + 12, (h - fm.getHeight()) / 2 + fm.getAscent());
            g.dispose();
        }
    }
}
