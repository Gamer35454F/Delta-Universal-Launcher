package mclauncher.ui;

import mclauncher.AppPaths;
import mclauncher.mc.MinecraftRoot;
import mclauncher.model.Settings;
import mclauncher.util.Downloads;
import mclauncher.util.JvmArgs;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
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
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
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
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * Pantalla de ajustes del launcher (para todas las instancias de esta PC), con pestañas.
 * Cada cambio se guarda solo; los que afectan al juego también actualizan los perfiles del launcher oficial.
 */
final class SettingsPage extends JPanel {
    private final Settings settings;
    private final Runnable save;
    private final Runnable profilesChanged;
    private final Timer saveTimer;
    private boolean profilesDirty;

    private final CardLayout tabCards = new CardLayout();
    private final JPanel tabBody = new JPanel(tabCards);
    private final List<TabPill> pills = new ArrayList<>();

    // Almacenamiento: tamaños que se calculan al abrir la pestaña
    private final JLabel storageSize = new JLabel("…"), runtimeSize = new JLabel("…"), cacheSize = new JLabel("…");

    SettingsPage(Settings settings, Runnable save, Runnable profilesChanged) {
        super(new BorderLayout());
        this.settings = settings;
        this.save = save;
        this.profilesChanged = profilesChanged;
        setOpaque(false);
        saveTimer = new Timer(600, e -> flush());
        saveTimer.setRepeats(false);

        JPanel header = new JPanel();
        header.setOpaque(false);
        header.setLayout(new BoxLayout(header, BoxLayout.Y_AXIS));
        header.setBorder(BorderFactory.createEmptyBorder(30, 44, 0, 44));
        header.add(left(Ui.style(new JLabel("Ajustes"), "font: +16 bold")));
        header.add(Box.createVerticalStrut(6));
        header.add(left(muted("Aplica a todas las instancias de esta PC")));
        header.add(Box.createVerticalStrut(18));
        JPanel tabs = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        tabs.setOpaque(false);
        String[] names = {"General", "Minecraft", "Rendimiento", "Descargas", "Almacenamiento", "Soporte"};
        for (String n : names) {
            TabPill p = new TabPill(n, () -> selectTab(n));
            pills.add(p);
            tabs.add(p);
        }
        JPanel tabsRow = new JPanel(new BorderLayout());
        tabsRow.setOpaque(false);
        tabsRow.add(tabs, BorderLayout.WEST);
        tabsRow.setBorder(BorderFactory.createEmptyBorder(0, -6, 0, 0));
        header.add(left(tabsRow));
        header.add(Box.createVerticalStrut(10));
        header.add(left(new Line()));
        add(header, BorderLayout.NORTH);

        tabBody.setOpaque(false);
        tabBody.add(scroll(general()), "General");
        tabBody.add(scroll(minecraft()), "Minecraft");
        tabBody.add(scroll(performance()), "Rendimiento");
        tabBody.add(scroll(downloads()), "Descargas");
        tabBody.add(scroll(storage()), "Almacenamiento");
        tabBody.add(scroll(support()), "Soporte");
        add(tabBody, BorderLayout.CENTER);
        selectTab("General");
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

    private void selectTab(String name) {
        for (TabPill p : pills) {
            p.selected = p.text.equals(name);
            p.repaint();
        }
        tabCards.show(tabBody, name);
        if (name.equals("Almacenamiento")) refreshSizes();
    }

    // ================================================================== pestañas

    private JComponent general() {
        Toggle anim = new Toggle("Estrellas en movimiento", settings.animatedBackground, on -> {
            settings.animatedBackground = on;
            Starfield.setAnimationEnabled(on);
            changed(false);
        });
        return column(
                card("Fondo animado", "Las estrellas flotan despacio detrás del launcher. Si lo desactivas se quedan quietas y no gastan CPU.",
                        null, anim));
    }

    private JComponent minecraft() {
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
        size.setMaximumSize(new Dimension(460, Integer.MAX_VALUE));
        Toggle full = new Toggle("Abrir en pantalla completa", settings.fullscreen, on -> {
            settings.fullscreen = on;
            changed(false);
        });

        return column(
                card("Launcher oficial de Minecraft",
                        "Su carpeta .minecraft (donde está versions/). Ahí se busca el loader que instaló el jugador y se crean los perfiles de las instancias.",
                        null, fieldRow(mcDir, browseMc)),
                card("Ventana del juego",
                        "Deja 0 para usar el tamaño normal de Minecraft. Cada instancia puede tener el suyo en sus propios ajustes.",
                        null, size, Box.createVerticalStrut(14), full,
                        Box.createVerticalStrut(4), hint("La pantalla completa se aplica al instalar o reparar una instancia.")),
                card("Loaders",
                        "Fabric, Forge y NeoForge no los instala este launcher: cada jugador instala el que pide la instancia, desde su página oficial o desde su launcher. Al instalar se comprueba que lo tenga.",
                        null));
    }

    private JComponent performance() {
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
        JPanel ramBox = new JPanel(new BorderLayout(0, 6));
        ramBox.setOpaque(false);
        ramBox.add(ramValue, BorderLayout.NORTH);
        ramBox.add(ram, BorderLayout.CENTER);
        ramBox.add(hint("Tu PC tiene " + gb(totalMb) + ". Deja libre al menos 2 GB para " + (mclauncher.util.OsInfo.isWindows() ? "Windows." : "el sistema.")), BorderLayout.SOUTH);

        String example = "-XX:+UseG1GC -XX:MaxGCPauseMillis=100";
        JTextArea jvm = new JTextArea(settings.defaultJvmArgs, 3, 40) {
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
        jvm.setLineWrap(true);
        jvm.setFont(new java.awt.Font(java.awt.Font.MONOSPACED, java.awt.Font.PLAIN, jvm.getFont().getSize()));
        JLabel warn = Ui.style(new JLabel(" "), "font: -1");
        warn.setForeground(Theme.RED);
        Runnable check = () -> {
            List<String> bad = JvmArgs.removed(jvm.getText());
            warn.setText(bad.isEmpty() ? " " : "Se quitarán: " + String.join(" ", bad));
        };
        check.run();
        onText(jvm, t -> { settings.defaultJvmArgs = t.trim(); check.run(); changed(true); });
        JScrollPane jvmScroll = new JScrollPane(jvm);
        jvmScroll.setBorder(BorderFactory.createLineBorder(new Color(0x2A2A31)));

        return column(
                card("Memoria RAM", "Para todas las instancias que no tengan la suya propia.", null, ramBox),
                card("Argumentos de JVM",
                        "Avanzado. Por seguridad se quitan las flags que ejecutan programas o cargan agentes, y -Xmx/-Xms (la RAM se elige arriba).",
                        null, jvmScroll, Box.createVerticalStrut(6), warn));
    }

    private JComponent downloads() {
        JLabel value = Ui.style(new JLabel(), "font: +2 bold");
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
        JPanel box = new JPanel(new BorderLayout(0, 6));
        box.setOpaque(false);
        box.add(value, BorderLayout.NORTH);
        box.add(threads, BorderLayout.CENTER);
        box.add(hint("Bájalo si tu conexión es lenta o se corta; súbelo si es rápida."), BorderLayout.SOUTH);

        JButton clear = Theme.outline("Vaciar caché");
        clear.addActionListener(e -> clearFolder(AppPaths.cache(), "la caché de descargas",
                "Los archivos se vuelven a descargar cuando hagan falta."));
        return column(
                card("Descargas simultáneas", "Cuántos archivos (mods, packs, librerías) se bajan a la vez al instalar.", null, box),
                card("Caché de descargas",
                        "Instaladores, iconos y archivos ya bajados, para no repetir descargas. Se puede vaciar sin perder nada.",
                        clear, row(Ui.style(new JLabel("Ocupa"), "foreground: #9A9AA3"), cacheSize)));
    }

    private JComponent storage() {
        JButton open = Theme.outline("Abrir carpeta");
        open.addActionListener(e -> Ui.openFolder(this, AppPaths.root()));
        JLabel path = new JLabel(AppPaths.root().toString());
        path.setForeground(Theme.TEXT);

        JButton delRuntime = Theme.small("Borrar");
        delRuntime.addActionListener(e -> clearFolder(AppPaths.runtimes(), "el Java que descargaban versiones anteriores",
                "Ya no se usa."));
        JButton delCache = Theme.small("Vaciar");
        delCache.addActionListener(e -> clearFolder(AppPaths.cache(), "la caché de descargas",
                "Los archivos se vuelven a descargar cuando hagan falta."));
        JButton openStorage = Theme.small("Abrir");
        openStorage.addActionListener(e -> Ui.openFolder(this, AppPaths.root().resolve("storage")));

        JPanel list = new JPanel();
        list.setOpaque(false);
        list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
        list.add(sizeRow("Archivos subidos a las instancias", "Mods, configs y packs propios de cada instancia.", storageSize, openStorage));
        list.add(Box.createVerticalStrut(10));
        list.add(sizeRow("Java de versiones anteriores", "Ya no se usa: se puede borrar.", runtimeSize, delRuntime));
        list.add(Box.createVerticalStrut(10));
        list.add(sizeRow("Caché de descargas", "Se puede vaciar sin perder nada.", cacheSize, delCache));

        return column(
                card("Carpeta del launcher", "Base de datos de instancias, iconos, ajustes y registros de esta PC.", open, path),
                card("Espacio usado", "Lo que ocupa cada parte en el disco.", null, list));
    }

    private static String updateText() {
        mclauncher.update.Release r = mclauncher.update.Updater.downloaded();
        String now = "Versión " + mclauncher.update.Version.describe() + ".";
        return r != null && r.build() > mclauncher.update.Version.BUILD
                ? "<html>" + now + " Descargada la " + r.version() + " (compilación " + r.build() + "): se usa al reiniciar.</html>" : now;
    }

    private JComponent support() {
        String info = AppPaths.APP_NAME + " " + mclauncher.update.Version.describe()
                + "\nJava " + System.getProperty("java.version") + " (" + System.getProperty("java.vendor") + ")"
                + "\n" + System.getProperty("os.name") + " " + System.getProperty("os.version") + " " + System.getProperty("os.arch")
                + "\nMemoria: " + gb(totalMemoryMb());
        JTextArea text = new JTextArea(info);
        text.setEditable(false);
        text.setOpaque(false);
        text.setForeground(Theme.TEXT);
        text.setBorder(null);
        JButton copy = Theme.outline("Copiar información");
        copy.addActionListener(e -> {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(info), null);
            copy.setText("Copiado");
            Timer t = new Timer(1500, ev -> copy.setText("Copiar información"));
            t.setRepeats(false);
            t.start();
        });

        JButton openLog = Theme.primary("Abrir registro");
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
        JButton openLogs = Theme.outline("Abrir carpeta de registros");
        openLogs.addActionListener(e -> {
            try {
                Files.createDirectories(AppPaths.logs());
            } catch (IOException ignored) {
                // se intenta abrir igualmente
            }
            Ui.openFolder(this, AppPaths.logs());
        });
        JPanel logButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        logButtons.setOpaque(false);
        logButtons.add(openLog);
        logButtons.add(openLogs);

        // Actualizaciones del launcher: se buscan solas; aquí se puede buscar ya.
        JLabel updateState = muted(updateText());
        updateState.addHierarchyListener(e -> {
            if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) != 0 && updateState.isShowing()) {
                updateState.setText(updateText());
            }
        });
        JButton checkUpdate = Theme.outline("Buscar ahora");
        checkUpdate.addActionListener(e -> {
            checkUpdate.setEnabled(false);
            updateState.setText("Buscando…");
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
                    checkUpdate.setEnabled(true);
                    updateState.setText(r != null ? updateText() : "<html>" + m + "</html>");
                    if (r != null) UpdatePrompt.offer(this, r);
                });
            }, "buscar-actualizacion");
            t.setDaemon(true);
            t.start();
        });

        JButton terms = Theme.outline("Ver condiciones");
        terms.addActionListener(e -> TermsWindow.showReadOnly(this, settings.termsAcceptedAt));

        return column(
                card("Versión", "Si algo falla, copia esto y pégalo junto con el registro al pedir ayuda.", copy, text),
                card("Actualizaciones", "El launcher se actualiza solo: busca versiones nuevas al abrirse y cada 5 minutos, y las instala al reiniciarlo.", checkUpdate, updateState),
                card("Registro", "Lo que hace el launcher: descargas, instalaciones y errores.", null, indent(logButtons)),
                card("Condiciones de uso", settings.termsAcceptedAt == null || settings.termsAcceptedAt.isBlank()
                        ? "Las que aceptaste al abrir el launcher." : "Aceptadas el " + settings.termsAcceptedAt + ".", terms));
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

    /** Tarjeta con título, descripción, un botón opcional a la derecha y su contenido debajo. */
    private static JComponent card(String title, String desc, JComponent action, Component... body) {
        Theme.Card card = new Theme.Card(new BorderLayout(), 16);
        card.setBorder(BorderFactory.createEmptyBorder(18, 20, 20, 20));
        JPanel head = new JPanel(new BorderLayout(16, 0));
        head.setOpaque(false);
        JPanel text = new JPanel();
        text.setOpaque(false);
        text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
        text.add(left(Ui.style(new JLabel(title), "font: +5 bold")));
        text.add(Box.createVerticalStrut(5));
        text.add(left(muted("<html>" + desc + "</html>")));
        head.add(text, BorderLayout.CENTER);
        if (action != null) {
            JPanel a = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
            a.setOpaque(false);
            a.add(action);
            head.add(a, BorderLayout.EAST);
        }
        card.add(head, BorderLayout.NORTH);
        if (body.length > 0) {
            JPanel content = new JPanel();
            content.setOpaque(false);
            content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
            content.setBorder(BorderFactory.createEmptyBorder(16, 0, 0, 0));
            for (Component c : body) content.add(c instanceof JComponent j ? left(j) : c);
            card.add(content, BorderLayout.CENTER);
        }
        return card;
    }

    /** Columna de tarjetas que ocupa el ancho disponible (con un máximo cómodo de leer). */
    private static JComponent column(JComponent... cards) {
        Column col = new Column();
        col.setBorder(BorderFactory.createEmptyBorder(20, 44, 30, 44));
        for (int i = 0; i < cards.length; i++) {
            if (i > 0) col.add(Box.createVerticalStrut(14));
            col.add(left(cards[i]));
        }
        return col;
    }

    private static JScrollPane scroll(JComponent c) {
        JScrollPane sp = new JScrollPane(c);
        sp.setBorder(null);
        Theme.clear(sp);
        sp.getVerticalScrollBar().setUnitIncrement(24);
        sp.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        return sp;
    }

    private static final class Column extends JPanel implements Scrollable {
        Column() {
            setOpaque(false);
            setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        }

        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 24; }
        @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return r.height - 40; }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }

    private static <T extends JComponent> T left(T c) {
        c.setAlignmentX(Component.LEFT_ALIGNMENT);
        return c;
    }

    private static JLabel muted(String text) {
        JLabel l = new JLabel(text);
        l.setForeground(Theme.MUTED);
        return l;
    }

    private static JLabel hint(String text) {
        JLabel l = Ui.style(new JLabel(text), "font: -1");
        l.setForeground(Theme.DIM);
        return l;
    }

    private static JPanel row(Component... cs) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        p.setOpaque(false);
        p.setBorder(BorderFactory.createEmptyBorder(0, -8, 0, 0));
        for (Component c : cs) p.add(c);
        return p;
    }

    private static JComponent indent(JComponent c) {
        c.setBorder(BorderFactory.createEmptyBorder(0, -9, 0, 0));
        return c;
    }

    private static JPanel fieldRow(JTextField field, JButton button) {
        JPanel p = new JPanel(new BorderLayout(8, 0));
        p.setOpaque(false);
        p.add(field, BorderLayout.CENTER);
        p.add(button, BorderLayout.EAST);
        p.setMaximumSize(new Dimension(Integer.MAX_VALUE, p.getPreferredSize().height));
        return p;
    }

    private static JPanel labeled(String label, JComponent c) {
        JPanel p = new JPanel(new BorderLayout(0, 6));
        p.setOpaque(false);
        p.add(muted(label), BorderLayout.NORTH);
        p.add(c, BorderLayout.CENTER);
        return p;
    }

    private static JPanel sizeRow(String title, String desc, JLabel size, JButton action) {
        JPanel p = new JPanel(new BorderLayout(14, 0));
        p.setOpaque(false);
        JPanel text = new JPanel(new GridLayout(2, 1, 0, 2));
        text.setOpaque(false);
        text.add(Ui.style(new JLabel(title), "font: bold"));
        text.add(hint(desc));
        p.add(text, BorderLayout.CENTER);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        right.setOpaque(false);
        size.setForeground(Theme.TEXT);
        size.setHorizontalAlignment(SwingConstants.RIGHT);
        right.add(size);
        right.add(action);
        p.add(right, BorderLayout.EAST);
        p.setMaximumSize(new Dimension(Integer.MAX_VALUE, p.getPreferredSize().height));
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

    /** Línea fina bajo las pestañas. */
    private static final class Line extends JComponent {
        Line() {
            setPreferredSize(new Dimension(10, 1));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 1));
        }

        @Override protected void paintComponent(Graphics g) {
            g.setColor(new Color(255, 255, 255, 30));
            g.fillRect(0, 0, getWidth(), 1);
        }
    }

    /** Pestaña con forma de píldora: la elegida lleva fondo y borde. */
    private static final class TabPill extends JComponent {
        final String text;
        boolean selected, hover;

        TabPill(String text, Runnable action) {
            this.text = text;
            setFont(new JLabel().getFont().deriveFont(java.awt.Font.BOLD));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override public void mouseEntered(MouseEvent e) { hover = true; repaint(); }
                @Override public void mouseExited(MouseEvent e) { hover = false; repaint(); }
                @Override public void mousePressed(MouseEvent e) { if (SwingUtilities.isLeftMouseButton(e)) action.run(); }
            });
        }

        @Override public Dimension getPreferredSize() {
            var fm = getFontMetrics(getFont());
            return new Dimension(fm.stringWidth(text) + 32, fm.getHeight() + 18);
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight();
            if (selected) {
                g.setColor(new Color(255, 255, 255, 22));
                g.fillRoundRect(0, 0, w - 1, h - 1, 12, 12);
                g.setColor(new Color(255, 255, 255, 70));
                g.setStroke(new BasicStroke(1f));
                g.drawRoundRect(0, 0, w - 1, h - 1, 12, 12);
            } else if (hover) {
                g.setColor(new Color(255, 255, 255, 10));
                g.fillRoundRect(0, 0, w - 1, h - 1, 12, 12);
            }
            g.setFont(getFont());
            g.setColor(selected || hover ? Theme.TEXT : Theme.MUTED);
            var fm = g.getFontMetrics();
            g.drawString(text, (w - fm.stringWidth(text)) / 2, (h - fm.getHeight()) / 2 + fm.getAscent());
            g.dispose();
        }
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
