package mclauncher.ui;

import mclauncher.AppPaths;
import mclauncher.db.InstanceRepository;
import mclauncher.install.InstanceInstaller;
import mclauncher.install.OfficialLauncher;
import mclauncher.model.Instance;
import mclauncher.model.PackFile;
import mclauncher.model.Settings;
import mclauncher.model.SettingsStore;
import mclauncher.util.Json;
import mclauncher.util.ProgressListener;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Ventana principal:
 *  - barra lateral con todas las instancias,
 *  - inicio con todas las instancias (icono + nombre),
 *  - página de cada instancia: portada con icono, nombre, Instalar/Reparar y carpeta de instalación abajo a la izquierda.
 */
public class MainWindow extends JFrame {
    static final Color SIDEBAR_BG = new Color(255, 255, 255, 7);
    static final Color MAIN_BG = new Color(0x000000);
    static final Color CARD_BG = new Color(16, 16, 21, 200);
    static final Color CARD_HOVER = new Color(30, 30, 37, 225);
    static final Color ACCENT = new Color(255, 255, 255, 46);
    static final Color MUTED = new Color(0x9A9AA3);
    static final Color OK = new Color(0x66BB6A), WARN = new Color(0xFFA726), INFO = new Color(0x64B5F6);

    private final InstanceRepository repo;
    private final Settings settings;
    private final InstanceIcons icons;
    private List<Instance> instances = new ArrayList<>();

    private final CardLayout cards = new CardLayout();
    private final JPanel center = new JPanel(cards);
    private final JPanel sidebarList = new JPanel();
    private final JPanel grid = new CardList();
    private SideButton homeButton;

    // Página de instancia
    private Instance current;
    private final Hero hero = new Hero();
    private final JLabel pageSubtitle = new JLabel();
    private final JLabel pageStatus = new JLabel(" ");
    private final JButton mainBtn = Theme.primary("INSTALAR");
    private final JLabel detectLabel = new JLabel(" ");
    /** Instalada y al día; cuando hay cambios en GitHub se convierte en «Actualizar». */
    private final JButton installedBtn = Theme.outline("✓ INSTALADO");
    private final JButton updateBtn = Theme.primary("ACTUALIZAR");
    private final JProgressBar progress = new JProgressBar();
    private final JLabel progressLabel = new JLabel(" ");
    private final JPanel progressRow = new Column();
    private final JPanel folderInfo = new Column();
    private final JLabel folderPath = new JLabel();
    private final JButton browseBtn = Theme.small("Cambiar carpeta");
    private final JButton editBtn = Theme.outline("Editar archivos");
    private final JButton moreBtn = Theme.outline("");
    /** Ocultar la instancia a los jugadores o publicarla (solo con la sesión de administrador). */
    private final JButton hideBtn = Theme.outline("Ocultar");
    /** Eliminar la instancia (solo con la sesión de administrador). */
    private final JButton deleteBtn = Theme.outline("Eliminar");

    private InstanceFilesPage filesPage;
    /** Administradores: solo con sesión iniciada se pueden crear, editar y borrar instancias. */
    private final mclauncher.auth.AdminAccounts admins = new mclauncher.auth.AdminAccounts();
    private String adminUser;
    private SideButton newButton, accountButton;
    private SettingsPage settingsPage;
    private SideButton settingsButton;
    private boolean onSettings;
    private volatile boolean busy;
    /** Sesión de juego abierta (contenido en streaming): carpeta, instancia y si Minecraft ya está abierto. */
    private Path sessionDir;
    private String sessionInstanceId;
    private volatile boolean sessionRunning;
    private javax.swing.Timer sessionTimer;
    private volatile boolean sessionChecking;
    /** Modo bóveda (contenido cifrado en GitHub): null si el launcher usa la base de datos local de siempre. */
    private final mclauncher.vault.VaultContext vault = mclauncher.vault.VaultContext.current;
    private mclauncher.db.VaultRepository published;
    /** Instancias guardadas en este PC por versiones anteriores (solo para subirlas a GitHub). */
    private final mclauncher.db.LocalJsonRepository oldLocal = new mclauncher.db.LocalJsonRepository();
    private long lastRefresh = System.currentTimeMillis();
    private volatile boolean refreshing;

    public MainWindow(InstanceRepository repo, Settings settings) {
        super(AppPaths.APP_NAME);
        this.repo = repo;
        this.settings = settings;
        this.icons = new InstanceIcons(repo);
        setIconImages(Logo.windowIcons());
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        setMinimumSize(new Dimension(900, 600));
        setSize(1120, 720);
        setLocationRelativeTo(null);
        addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) { onClose(); }
            @Override public void windowOpened(WindowEvent e) { startUpdateChecks(); }
        });

        JPanel root = new Starfield(new BorderLayout());
        root.add(buildSidebar(), BorderLayout.WEST);
        center.setOpaque(false);
        center.add(buildHome(), "home");
        center.add(buildInstancePage(), "instance");
        filesPage = new InstanceFilesPage(repo, () -> {
            icons.clear();
            reload();
        }, () -> {
            Instance i = filesPage.instance() == null ? null : byId(filesPage.instance().id);
            if (i != null) showInstance(i);
            else showHome();
        });
        center.add(filesPage, "files");
        settingsPage = new SettingsPage(settings, this::saveSettingsQuietly, this::refreshAllProfiles);
        center.add(settingsPage, "settings");
        tidyLog();
        mclauncher.vault.Vault.diagnostics = this::log;
        Starfield.setAnimationEnabled(settings.animatedBackground);
        mclauncher.util.Downloads.setParallel(settings.downloadThreads);
        root.add(center, BorderLayout.CENTER);
        setContentPane(root);

        reload();
        showHome();
        resumeSessions();
        if (vault != null) setupVault();
    }

    // ================================================================== actualizaciones del launcher

    private int updateOffered;

    /** La ventana se abrió (esta versión funciona); busca versiones nuevas ahora y cada 5 minutos. */
    private void startUpdateChecks() {
        javax.swing.Timer healthy = new javax.swing.Timer(3000, e -> mclauncher.update.Updater.markHealthy());
        healthy.setRepeats(false);
        healthy.start();
        mclauncher.vault.VaultConfig cfg = mclauncher.vault.VaultConfig.get();
        if (!cfg.configured()) return;
        Thread t = new Thread(() -> {
            long first = Long.getLong("launcher.updateFirstCheckMs", 8000);
            long every = Long.getLong("launcher.updateEveryMs", 5 * 60_000L);
            try {
                Thread.sleep(first);
            } catch (InterruptedException e) {
                return;
            }
            while (true) {
                try {
                    mclauncher.update.Release r = mclauncher.update.Updater.check(cfg);
                    if (r != null) SwingUtilities.invokeLater(() -> offerUpdate(r));
                } catch (Exception e) {
                    log("No se pudo buscar actualizaciones del launcher: " + e.getMessage());
                    mclauncher.update.Updater.log("No se pudo buscar: " + e.getMessage());
                }
                try {
                    Thread.sleep(every);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }, "actualizaciones-launcher");
        t.setDaemon(true);
        t.start();
    }

    private void offerUpdate(mclauncher.update.Release r) {
        if (r.build() == updateOffered) return;
        // No se interrumpe una instalación ni una subida: se vuelve a avisar en un minuto.
        if (busy || filesPage.isWorking()) {
            javax.swing.Timer later = new javax.swing.Timer(60_000, e -> offerUpdate(r));
            later.setRepeats(false);
            later.start();
            return;
        }
        updateOffered = r.build();
        log("Versión nueva del launcher descargada: " + r.version() + " (compilación " + r.build() + ")");
        UpdatePrompt.offer(this, r);
    }

    // ================================================================== barra lateral

    private JComponent buildSidebar() {
        JPanel side = new JPanel(new BorderLayout()) {
            @Override protected void paintComponent(Graphics g) {
                g.setColor(SIDEBAR_BG);
                g.fillRect(0, 0, getWidth(), getHeight());
                g.setColor(new Color(255, 255, 255, 18));
                g.fillRect(getWidth() - 1, 0, 1, getHeight());
            }
        };
        side.setOpaque(false);
        side.setPreferredSize(new Dimension(76, 100));

        JPanel top = new JPanel();
        top.setOpaque(false);
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        top.setBorder(BorderFactory.createEmptyBorder(10, 0, 0, 0));
        homeButton = new SideButton(new VIcon(VIcon.Kind.HOME, 24), null, "Todas las instancias", this::showHome);
        top.add(homeButton);
        top.add(separator());
        side.add(top, BorderLayout.NORTH);

        sidebarList.setOpaque(false);
        sidebarList.setLayout(new BoxLayout(sidebarList, BoxLayout.Y_AXIS));
        JScrollPane sp = new JScrollPane(sidebarList);
        sp.setBorder(null);
        sp.setOpaque(false);
        Theme.clear(sp);
        sp.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        sp.getVerticalScrollBar().setPreferredSize(new Dimension(0, 0));
        sp.getVerticalScrollBar().setUnitIncrement(20);
        side.add(sp, BorderLayout.CENTER);

        JPanel bottom = new JPanel();
        bottom.setOpaque(false);
        bottom.setLayout(new BoxLayout(bottom, BoxLayout.Y_AXIS));
        bottom.setBorder(BorderFactory.createEmptyBorder(0, 0, 12, 0));
        newButton = new SideButton(new VIcon(VIcon.Kind.PLUS, 22, OK), null, "Nueva instancia", () -> openEditor(null));
        newButton.setVisible(canEdit());
        bottom.add(newButton);
        settingsButton = new SideButton(new VIcon(VIcon.Kind.GEAR, 22), null, "Ajustes del launcher", this::showSettings);
        bottom.add(settingsButton);
        // Debajo de Ajustes: la sesión de administrador.
        bottom.add(separator());
        accountButton = new SideButton(new VIcon(VIcon.Kind.USER, 22), null, "", this::onAccount);
        accountButton.setPreferredSize(new Dimension(76, 74));
        accountButton.setMaximumSize(new Dimension(76, 74));
        bottom.add(accountButton);
        updateAccountButton();
        side.add(bottom, BorderLayout.SOUTH);
        return side;
    }

    private static JComponent separator() {
        JComponent sep = new JComponent() {
            @Override protected void paintComponent(Graphics g) {
                g.setColor(new Color(255, 255, 255, 40));
                g.fillRoundRect(getWidth() / 2 - 16, getHeight() / 2 - 1, 32, 2, 2, 2);
            }
        };
        Dimension d = new Dimension(76, 14);
        sep.setPreferredSize(d);
        sep.setMaximumSize(d);
        return sep;
    }

    private void rebuildSidebar() {
        sidebarList.removeAll();
        for (Instance inst : instances) {
            SideButton b = new SideButton(null, icons.get(inst, 44), inst.name, () -> showInstance(inst));
            b.instanceId = inst.id;
            b.setComponentPopupMenu(instanceMenu(inst, true));
            sidebarList.add(b);
        }
        sidebarList.revalidate();
        sidebarList.repaint();
        updateSidebarSelection();
    }

    private void updateSidebarSelection() {
        homeButton.selected = current == null && !onSettings;
        if (settingsButton != null) {
            settingsButton.selected = onSettings;
            settingsButton.repaint();
        }
        homeButton.repaint();
        for (Component c : sidebarList.getComponents()) {
            if (c instanceof SideButton sb) {
                sb.selected = current != null && current.id.equals(sb.instanceId);
                sb.repaint();
            }
        }
    }

    /** Botón cuadrado redondeado de la barra lateral, con indicador a la izquierda. */
    private static final class SideButton extends JComponent {
        private Icon vector;
        private final Icon image;
        boolean selected, hover;
        /** Texto pequeño debajo del botón (solo el de la sesión). */
        String caption;
        Color captionColor;
        String instanceId;

        SideButton(Icon vector, Icon image, String tooltip, Runnable action) {
            this.vector = vector;
            this.image = image;
            setToolTipText(tooltip);
            Dimension d = new Dimension(76, 58);
            setPreferredSize(d);
            setMaximumSize(d);
            setMinimumSize(d);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setForeground(new Color(0xE8E8EC));
            addMouseListener(new MouseAdapter() {
                @Override public void mouseEntered(MouseEvent e) { hover = true; repaint(); }
                @Override public void mouseExited(MouseEvent e) { hover = false; repaint(); }
            });
            Ui.onClick(this, action);
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int s = 46, x = (getWidth() - s) / 2, y = (getHeight() - s) / 2;
            if (caption != null) y = 6;
            if (selected || hover) {
                g.setColor(Color.WHITE);
                int h = selected ? 36 : 18;
                g.fillRoundRect(-4, y + (s - h) / 2, 8, h, 8, 8);
            }
            if (image != null) {
                image.paintIcon(this, g, x + (s - image.getIconWidth()) / 2, y + (s - image.getIconHeight()) / 2);
                if (selected) {
                    g.setColor(new Color(255, 255, 255, 140));
                    g.setStroke(new BasicStroke(2f));
                    g.drawRoundRect(x, y, s - 1, s - 1, 14, 14);
                }
            } else {
                g.setColor(selected ? ACCENT : hover ? CARD_HOVER : CARD_BG);
                g.fillRoundRect(x, y, s, s, selected || hover ? 16 : 24, selected || hover ? 16 : 24);
                vector.paintIcon(this, g, x + (s - vector.getIconWidth()) / 2, y + (s - vector.getIconHeight()) / 2);
            }
            if (caption != null) {
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g.setFont(getFont().deriveFont(Font.BOLD, 10.5f));
                FontMetrics fm = g.getFontMetrics();
                String text = caption;
                while (text.length() > 1 && fm.stringWidth(text) > getWidth() - 8) text = text.substring(0, text.length() - 1);
                if (!text.equals(caption)) text = text.substring(0, Math.max(1, text.length() - 1)) + "…";
                g.setColor(captionColor != null ? captionColor : new Color(0x9A9AA3));
                g.drawString(text, (getWidth() - fm.stringWidth(text)) / 2, y + s + 15);
            }
            g.dispose();
        }
    }

    // ================================================================== inicio

    private JComponent buildHome() {
        JPanel home = new JPanel(new BorderLayout());
        home.setOpaque(false);
        JScrollPane sp = new JScrollPane(grid);
        sp.setBorder(null);
        Theme.clear(sp);
        sp.getVerticalScrollBar().setUnitIncrement(24);
        home.add(sp, BorderLayout.CENTER);
        return home;
    }

    private void rebuildGrid() {
        grid.removeAll();
        for (Instance inst : instances) grid.add(new InstanceCard(inst));
        if (canEdit()) grid.add(new NewCard());
        if (instances.isEmpty() && !canEdit()) {
            if (vault != null && vault.unlocked == null && vault.vault != null && vault.vault.initialized()) {
                // Contenido de una versión anterior: falta que un administrador active el acceso sin cuenta (una vez).
                JPanel box = new JPanel();
                box.setOpaque(false);
                box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
                JLabel t = Ui.style(new JLabel("<html><div style='width:420px'><b>Las instancias aún no se pueden ver sin cuenta.</b><br><br>"
                        + "Se guardaron con una versión anterior del launcher. Un administrador tiene que entrar una sola vez "
                        + "con su usuario y contraseña para activarlo; desde ese momento cualquiera las ve sin iniciar sesión.</div></html>"),
                        "foreground: #C8C8CF");
                JButton go = Theme.primary("Entrar como administrador");
                go.addActionListener(e -> vaultLogin());
                t.setAlignmentX(0f);
                go.setAlignmentX(0f);
                box.add(t);
                box.add(Box.createVerticalStrut(14));
                box.add(go);
                grid.add(box);
            } else {
                grid.add(Ui.style(new JLabel("No hay instancias disponibles."), "foreground: #9A9AA3"));
            }
        }
        grid.revalidate();
        grid.repaint();
    }

    /** Lista del inicio: una tarjeta por fila, tan ancha como la ventana. */
    private static final class CardList extends JPanel implements javax.swing.Scrollable {
        private static final int GAP = 14;

        CardList() {
            super(null);
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder(12, 16, 12, 12));
        }

        @Override public void doLayout() {
            java.awt.Insets in = getInsets();
            int y = in.top, room = getWidth() - in.left - in.right;
            for (Component c : getComponents()) {
                Dimension d = c.getPreferredSize();
                c.setBounds(in.left, y, c instanceof Card ? room : Math.min(room, d.width), d.height);
                y += d.height + GAP;
            }
        }

        @Override public Dimension getPreferredSize() {
            java.awt.Insets in = getInsets();
            int w = 0, h = 0;
            for (Component c : getComponents()) {
                Dimension d = c.getPreferredSize();
                w = Math.max(w, d.width);
                h += d.height + (h == 0 ? 0 : GAP);
            }
            return new Dimension(w + in.left + in.right, h + in.top + in.bottom);
        }

        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(java.awt.Rectangle r, int orientation, int direction) { return 24; }
        @Override public int getScrollableBlockIncrement(java.awt.Rectangle r, int orientation, int direction) { return r.height - 40; }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }

    private abstract static class Card extends JComponent {
        static final int ARC = 76;
        boolean hover;

        Card(int height) {
            setPreferredSize(new Dimension(320, height));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override public void mouseEntered(MouseEvent e) { hover = true; repaint(); }
                @Override public void mouseExited(MouseEvent e) { hover = false; repaint(); }
            });
            Ui.onClick(this, this::clicked);
        }

        abstract void clicked();

        void paintBg(Graphics2D g) {
            g.setColor(hover ? CARD_HOVER : CARD_BG);
            g.fillRoundRect(0, 0, getWidth(), getHeight(), ARC, ARC);
            g.setColor(new Color(255, 255, 255, hover ? 70 : 22));
            g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, ARC, ARC);
        }

        static void centered(Graphics2D g, String text, int y, int width) {
            var fm = g.getFontMetrics();
            String t = text;
            if (fm.stringWidth(t) > width - 64) {
                while (t.length() > 1 && fm.stringWidth(t + "…") > width - 64) t = t.substring(0, t.length() - 1);
                t += "…";
            }
            g.drawString(t, (width - fm.stringWidth(t)) / 2, y);
        }
    }

    /** El logo arriba, centrado, y debajo el nombre. */
    private final class InstanceCard extends Card {
        private static final int LOGO_W = 400, LOGO_H = 108;
        private final Instance inst;

        InstanceCard(Instance inst) {
            super(228);
            this.inst = inst;
            setToolTipText(inst.name + " · " + inst.mcVersion + " · " + inst.loader.display());
            setComponentPopupMenu(instanceMenu(inst, true));
        }

        @Override void clicked() { showInstance(inst); }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            paintBg(g);
            Icon ic = icons.logo(inst, LOGO_W, LOGO_H);
            ic.paintIcon(this, g, (getWidth() - ic.getIconWidth()) / 2, 22 + (LOGO_H - ic.getIconHeight()) / 2);
            g.setColor(new Color(0xF5F5F7));
            g.setFont(UIManager.getFont("Label.font").deriveFont(java.awt.Font.BOLD, 24f));
            centered(g, inst.name, 188, getWidth());
            if (inst.hidden) {
                // Solo la ven los administradores.
                g.setFont(UIManager.getFont("Label.font").deriveFont(java.awt.Font.BOLD, 10.5f));
                var fm = g.getFontMetrics();
                int w = fm.stringWidth("OCULTA") + 16;
                g.setColor(new Color(0x15151A));
                int x = getWidth() - w - 28;
                g.fillRoundRect(x, 24, w, 20, 20, 20);
                g.setColor(WARN);
                g.drawRoundRect(x, 24, w - 1, 19, 20, 20);
                g.drawString("OCULTA", x + 8, 24 + (20 - fm.getHeight()) / 2 + fm.getAscent());
            }
            g.dispose();
        }
    }

    private final class NewCard extends Card {
        NewCard() {
            super(96);
            setToolTipText("Crear una instancia nueva");
        }

        @Override void clicked() { openEditor(null); }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(hover ? CARD_HOVER : new Color(0, 0, 0, 90));
            g.fillRoundRect(0, 0, getWidth(), getHeight(), ARC, ARC);
            g.setColor(new Color(255, 255, 255, hover ? 110 : 60));
            g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, new float[]{7f, 6f}, 0f));
            g.drawRoundRect(1, 1, getWidth() - 3, getHeight() - 3, ARC, ARC);
            g.setColor(MUTED);
            g.setFont(UIManager.getFont("Label.font").deriveFont(java.awt.Font.BOLD, 15f));
            var fm = g.getFontMetrics();
            int x = (getWidth() - 34 - fm.stringWidth("Nueva instancia")) / 2;
            new VIcon(VIcon.Kind.PLUS, 24, MUTED).paintIcon(this, g, x, (getHeight() - 24) / 2);
            g.drawString("Nueva instancia", x + 34, (getHeight() - fm.getHeight()) / 2 + fm.getAscent());
            g.dispose();
        }
    }

    /** Menú del clic derecho de una instancia (barra lateral y cuadrícula). */
    private JPopupMenu instanceMenu(Instance inst, boolean withDelete) {
        String id = inst.id;
        JPopupMenu menu = new JPopupMenu();
        JMenuItem folder = new JMenuItem("Abrir carpeta de la instancia");
        folder.addActionListener(e -> openInstanceFolder(byId(id)));
        menu.add(folder);
        if (canEdit()) {
            JMenuItem edit = new JMenuItem("Editar archivos");
            edit.addActionListener(e -> openEditor(byId(id)));
            menu.add(edit);
            if (published != null) {
                JMenuItem hide = new JMenuItem(inst.hidden ? "Publicar para los jugadores..." : "Ocultar a los jugadores...");
                hide.addActionListener(e -> { if (byId(id) != null) toggleHidden(byId(id)); });
                menu.add(hide);
            }
        }
        if (vault == null || canEdit()) {
            // Con contenido cifrado, exportarlo (descifrado) solo lo puede hacer un administrador.
            JMenuItem export = new JMenuItem("Exportar como .mrpack");
            export.addActionListener(e -> exportMrpack(byId(id)));
            menu.add(export);
        }
        JMenuItem repair = new JMenuItem("Reparar instancia");
        repair.addActionListener(e -> {
            Instance fresh = byId(id);
            if (fresh == null) return;
            showInstance(fresh);
            onInstall(true);
        });
        menu.add(repair);
        if (withDelete && canEdit()) {
            menu.addSeparator();
            JMenuItem del = new JMenuItem("Eliminar instancia...");
            del.addActionListener(e -> { if (byId(id) != null) deleteInstance(byId(id)); });
            menu.add(del);
        }
        return menu;
    }

    private void openInstanceFolder(Instance inst) {
        if (inst == null) return;
        String dir = settings.local(inst.id).gameDir;
        if (dir == null || dir.isBlank()) {
            JOptionPane.showMessageDialog(this, "Esta instancia aún no tiene carpeta de instalación.\n"
                    + "Elígela en la página de la instancia.", inst.name, JOptionPane.INFORMATION_MESSAGE);
            showInstance(inst);
            return;
        }
        Ui.openFolder(this, Path.of(dir));
    }

    private void exportMrpack(Instance inst) {
        if (inst == null) return;
        String safe = inst.name.replaceAll("[\\\\/:*?\"<>|]", "_");
        Path target = FilePicker.save(this, "Exportar " + inst.name + " como modpack de Modrinth",
                safe + "-" + inst.packVersion + ".mrpack", new FilePicker.Filter("Modpack de Modrinth (.mrpack)", "mrpack"));
        if (target == null) return;

        javax.swing.JDialog d = new javax.swing.JDialog(this, "Exportando " + inst.name, false);
        JProgressBar bar = new JProgressBar(0, 1000);
        JLabel label = new JLabel("Preparando...");
        JPanel p = new JPanel(new BorderLayout(0, 10));
        p.setBorder(BorderFactory.createEmptyBorder(16, 18, 16, 18));
        p.add(label, BorderLayout.NORTH);
        p.add(bar, BorderLayout.CENTER);
        d.setContentPane(p);
        d.setSize(460, 120);
        d.setLocationRelativeTo(this);
        d.setDefaultCloseOperation(javax.swing.JDialog.DO_NOTHING_ON_CLOSE);
        d.setVisible(true);
        Thread t = new Thread(() -> {
            try {
                mclauncher.install.MrpackExporter.export(inst, repo, target, new ProgressListener() {
                    @Override public void status(String text) { SwingUtilities.invokeLater(() -> label.setText(text)); }
                    @Override public void progress(long done, long total) {
                        SwingUtilities.invokeLater(() -> bar.setValue(total <= 0 ? 0 : (int) (done * 1000 / total)));
                    }
                    @Override public void log(String line) { MainWindow.this.log(line); }
                });
                SwingUtilities.invokeLater(() -> {
                    d.dispose();
                    JOptionPane.showMessageDialog(this, "Exportado:\n" + target, "Exportar como .mrpack",
                            JOptionPane.INFORMATION_MESSAGE);
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    d.dispose();
                    Ui.error(this, "No se pudo exportar", ex);
                });
            }
        }, "export-mrpack");
        t.setDaemon(true);
        t.start();
    }

    // ================================================================== página de instancia

    static final Color PAGE_BG = new Color(0x000000);

    private JComponent buildInstancePage() {
        // Arriba a la derecha: lo de administrar y, en «···», el resto de opciones de la instancia
        JPanel top = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        top.setOpaque(false);
        top.setBorder(BorderFactory.createEmptyBorder(8, 16, 0, 12));
        for (JButton b : new JButton[]{deleteBtn, hideBtn, editBtn, moreBtn}) {
            ((Theme.GlowButton) b).padding(7, 14);
            top.add(b);
        }
        editBtn.addActionListener(e -> { if (current != null) openEditor(current); });
        editBtn.setVisible(canEdit());
        hideBtn.setVisible(false);
        hideBtn.addActionListener(e -> { if (current != null) toggleHidden(current); });
        deleteBtn.setIcon(new VIcon(VIcon.Kind.TRASH, 14, Theme.RED));
        deleteBtn.setToolTipText("Eliminar esta instancia para todos");
        deleteBtn.setVisible(canEdit());
        deleteBtn.addActionListener(e -> { if (current != null) deleteInstance(current); });
        moreBtn.setIcon(new VIcon(VIcon.Kind.MORE, 18));
        moreBtn.setToolTipText("Ajustes, reparar y abrir la carpeta");
        moreBtn.addActionListener(e -> {
            if (current == null) return;
            JPopupMenu menu = instanceMenu(current, false);
            JMenuItem conf = new JMenuItem("Ajustes de la instancia...");
            conf.addActionListener(x -> openInstanceSettings());
            menu.insert(conf, 0);
            menu.show(moreBtn, moreBtn.getWidth() - menu.getPreferredSize().width - 9, moreBtn.getHeight() - 6);
        });

        // Abajo, centrado: el botón grande, la carpeta y los avisos
        JPanel col = new Column();
        col.setBorder(BorderFactory.createEmptyBorder(0, 24, 14, 24));

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0));
        buttons.setOpaque(false);
        for (JButton b : new JButton[]{mainBtn, installedBtn, updateBtn}) {
            Ui.style(b, "font: +7 bold");
            b.setPreferredSize(new Dimension(236 + 18, 64 + 18)); // 18: el margen del brillo
            b.setFocusable(false);
            buttons.add(b);
        }
        mainBtn.addActionListener(e -> onMainButton());
        installedBtn.setVisible(false);
        installedBtn.setEnabled(false);
        installedBtn.setToolTipText("La instancia está al día con lo publicado");
        updateBtn.setVisible(false);
        updateBtn.setToolTipText("Hay cambios nuevos en la instancia");
        updateBtn.addActionListener(e -> onInstall(false));

        Ui.style(browseBtn, "font: bold");
        browseBtn.setFocusable(false);
        browseBtn.addActionListener(e -> browseDir());

        Ui.style(pageStatus, "foreground: #4ADE9B");
        Ui.style(folderPath, "font: -1; foreground: #CFCFD6");
        folderPath.setIcon(new VIcon(VIcon.Kind.FOLDER, 14, MUTED));
        folderPath.setIconTextGap(7);
        Ui.style(detectLabel, "font: -1");
        Ui.style(pageSubtitle, "font: -1; foreground: #9A9AA3");
        for (JComponent c : new JComponent[]{browseBtn, pageStatus, detectLabel, folderPath, pageSubtitle}) {
            folderInfo.add(c);
            if (c == browseBtn) folderInfo.add(Box.createVerticalStrut(4));
        }

        // Mientras se instala, el progreso ocupa el sitio de la carpeta.
        progress.setPreferredSize(new Dimension(360, 6));
        Ui.style(progressLabel, "foreground: #9A9AA3");
        progressRow.add(Box.createVerticalStrut(10));
        progressRow.add(progress);
        progressRow.add(Box.createVerticalStrut(8));
        progressRow.add(progressLabel);
        progressRow.setVisible(false);

        for (JComponent c : new JComponent[]{buttons, folderInfo, progressRow}) col.add(c);
        hero.build(top, col);
        return hero;
    }

    /** Columna centrada. BoxLayout redondea la alineación y deja los textos unos píxeles a un lado. */
    private static final class Column extends JPanel {
        Column() {
            super(null);
            setOpaque(false);
        }

        @Override public void doLayout() {
            java.awt.Insets in = getInsets();
            int y = in.top, room = getWidth() - in.left - in.right;
            for (Component c : getComponents()) {
                if (!c.isVisible()) continue;
                Dimension d = c.getPreferredSize();
                int w = Math.min(room, d.width);
                c.setBounds(in.left + (room - w) / 2, y, w, d.height);
                y += d.height;
            }
        }

        @Override public Dimension getPreferredSize() {
            java.awt.Insets in = getInsets();
            int w = 0, h = 0;
            for (Component c : getComponents()) {
                if (!c.isVisible()) continue;
                Dimension d = c.getPreferredSize();
                w = Math.max(w, d.width);
                h += d.height;
            }
            return new Dimension(w + in.left + in.right, h + in.top + in.bottom);
        }
    }

    /** Durante una tarea se ve el progreso; el resto del tiempo, la carpeta y los avisos. */
    private void showProgress(boolean on) {
        progressRow.setVisible(on);
        folderInfo.setVisible(!on);
        hero.revalidate();
        hero.repaint();
    }

    /**
     * Página de la instancia: arriba, el fondo a todo el ancho, que aparece y desaparece con un degradado, con el logo
     * en el centro; abajo, los botones.
     */
    private final class Hero extends JPanel {
        private Instance inst;
        private BufferedImage banner;
        /** Sin imagen de fondo: los colores del icono en unos pocos puntos, para el mosaico. */
        private BufferedImage tones;
        private long seed;
        private String key;

        private BufferedImage layer;
        private String layerKey;
        private JComponent top, bottom;
        /** Alto de la parte de arriba (el fondo con el logo). */
        private int split;
        private final java.awt.Rectangle logoArea = new java.awt.Rectangle();

        Hero() {
            super(null);
            setOpaque(false);
            javax.swing.ToolTipManager.sharedInstance().registerComponent(this);
        }

        void build(JComponent top, JComponent bottom) {
            this.top = top;
            this.bottom = bottom;
            add(top);
            add(bottom);
        }

        @Override public void doLayout() {
            int w = getWidth(), h = getHeight(), need = bottom.getPreferredSize().height;
            top.setBounds(0, 0, w, top.getPreferredSize().height);
            int s = Math.max(120, Math.min(Math.round(h * 0.667f), h - need));
            if (s != split) {
                split = s;
                repaint();
            }
            bottom.setBounds(0, split, w, Math.max(need, h - split));
        }

        void setInstance(Instance i) {
            inst = i;
            String k = i.id + ":" + i.updatedAt;
            if (k.equals(key)) return;
            key = k;
            seed = i.id.hashCode();
            banner = null;
            tones = null;
            Path bannerFile = repo.bannerFile(i);
            if (bannerFile != null) {
                try {
                    banner = javax.imageio.ImageIO.read(bannerFile.toFile());
                } catch (IOException ignored) {
                    // se usa el fondo generado
                }
            }
            if (banner == null) tones = mclauncher.util.IconImages.tones(i.id, i.name, repo.iconFile(i), 7, 4);
            repaint();
        }

        /** Lo que no cabe en la página: nombre, versión y descripción, al dejar el ratón sobre el logo. */
        @Override public String getToolTipText(MouseEvent e) {
            if (inst == null || !logoArea.contains(e.getPoint())) return null;
            String desc = inst.description == null || inst.description.isBlank() ? "" : "<br>" + escape(inst.description).replace("\n", "<br>");
            return "<html><div style='width:300px'><b>" + escape(inst.name) + "</b>" + desc + "</div></html>";
        }

        @Override protected void paintComponent(Graphics g0) {
            int w = getWidth();
            if (w <= 0 || split <= 0 || inst == null) return;
            String lk = key + ":" + w + "x" + split;
            if (!lk.equals(layerKey)) {
                layer = renderLayer(w, split);
                layerKey = lk;
            }
            if (layer != null) g0.drawImage(layer, 0, 0, null);

            // El logo. Si no es un título horizontal, debajo va el nombre: el icono solo no dice qué instancia es.
            int maxW = Math.max(300, Math.min(380, (int) (w * 0.42))) / 20 * 20, maxH = Math.max(80, Math.min(150, (int) (split * 0.34))) / 10 * 10;
            Icon ic = icons.logo(inst, maxW, maxH);
            boolean named = ic.getIconWidth() < ic.getIconHeight() * 3 / 2;
            int x = (w - ic.getIconWidth()) / 2, y = Math.round(split * 0.53f) - (ic.getIconHeight() + (named ? 40 : 0)) / 2;
            ic.paintIcon(this, g0, x, y);
            logoArea.setBounds(x, y, ic.getIconWidth(), ic.getIconHeight());
            if (!named) return;
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setFont(UIManager.getFont("Label.font").deriveFont(java.awt.Font.BOLD, 26f));
            int ty = y + ic.getIconHeight() + 36;
            g.setColor(new Color(0, 0, 0, 150));
            for (int d = 1; d <= 2; d++) Card.centered(g, inst.name, ty + d, w);
            g.setColor(new Color(0xF5F5F7));
            Card.centered(g, inst.name, ty, w);
            g.dispose();
        }

        /** Pinta el fondo una sola vez en una capa que se desvanece arriba y abajo; detrás se ven las estrellas. */
        private BufferedImage renderLayer(int w, int h) {
            java.awt.GraphicsConfiguration gc = getGraphicsConfiguration();
            BufferedImage img = gc != null ? gc.createCompatibleImage(w, h, java.awt.Transparency.TRANSLUCENT)
                    : new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB_PRE);
            Graphics2D g = img.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            if (banner != null) {
                // Cubre todo el ancho, recortando lo que sobre.
                double s = Math.max((double) w / banner.getWidth(), (double) h / banner.getHeight());
                int bw = (int) Math.ceil(banner.getWidth() * s), bh = (int) Math.ceil(banner.getHeight() * s);
                g.drawImage(banner, (w - bw) / 2, (h - bh) / 2, bw, bh, null);
            } else {
                // Mosaico de cuadros con los colores del icono, más apagado que él para que el logo destaque.
                int cell = Math.max(16, h / 13), cols = w / cell + 1, rows = h / cell + 1;
                BufferedImage map = new BufferedImage(cols, rows, BufferedImage.TYPE_INT_ARGB);
                Graphics2D mg = map.createGraphics();
                mg.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                mg.drawImage(tones, 0, 0, cols, rows, null);
                mg.dispose();
                java.util.Random rnd = new java.util.Random(seed);
                g.setColor(new Color(0x0B0B0F));
                g.fillRect(0, 0, w, h);
                for (int y = 0; y < rows; y++) {
                    for (int x = 0; x < cols; x++) {
                        Color c = new Color(map.getRGB(x, y));
                        float k = 0.36f + rnd.nextFloat() * 0.2f;
                        g.setColor(new Color((int) (c.getRed() * k), (int) (c.getGreen() * k), (int) (c.getBlue() * k)));
                        g.fillRect(x * cell + 1, y * cell + 1, cell - 2, cell - 2);
                    }
                }
            }
            g.setComposite(java.awt.AlphaComposite.DstIn);
            g.setPaint(new java.awt.LinearGradientPaint(0, 0, 0, h, new float[]{0f, 0.36f, 0.68f, 1f},
                    new Color[]{mask(0), mask(255), mask(255), mask(0)}));
            g.fillRect(0, 0, w, h);
            g.dispose();
            return img;
        }

        private static Color mask(int a) { return new Color(0, 0, 0, a); }
    }

    private static void flat(JButton b) {
        b.putClientProperty("JButton.buttonType", "toolBarButton");
        b.setFocusable(false);
    }

    // ================================================================== sesión de administrador

    /** Crear, editar y borrar instancias solo con la sesión de administrador iniciada. */
    private boolean canEdit() {
        if (vault != null) return adminUser != null && vault.adminActive() && repo.isEditable();
        return repo.isEditable() && adminUser != null;
    }

    private void onAccount() {
        if (vault != null) {
            onVaultAccount();
            return;
        }
        if (adminUser == null) {
            LoginDialog.Mode mode = admins.hasAccounts() ? LoginDialog.Mode.LOGIN : LoginDialog.Mode.CREATE_FIRST;
            String user = LoginDialog.show(this, admins, mode, null);
            if (user != null) setAdmin(user);
            return;
        }
        JPopupMenu menu = new JPopupMenu();
        JLabel who = new JLabel("Sesión iniciada: " + adminUser);
        who.setBorder(BorderFactory.createEmptyBorder(6, 12, 6, 12));
        who.setForeground(new Color(0x9A9AA3));
        menu.add(who);
        menu.addSeparator();
        JMenuItem change = new JMenuItem("Cambiar contraseña...");
        change.addActionListener(e -> {
            if (LoginDialog.show(this, admins, LoginDialog.Mode.CHANGE_PASSWORD, adminUser) != null) {
                JOptionPane.showMessageDialog(this, "Contraseña cambiada.", "Cuenta", JOptionPane.INFORMATION_MESSAGE);
            }
        });
        menu.add(change);
        JMenuItem add = new JMenuItem("Añadir administrador...");
        add.addActionListener(e -> {
            String created = LoginDialog.show(this, admins, LoginDialog.Mode.ADD_ADMIN, adminUser);
            if (created != null) {
                JOptionPane.showMessageDialog(this, "Cuenta \"" + created + "\" creada.", "Cuenta", JOptionPane.INFORMATION_MESSAGE);
            }
        });
        menu.add(add);
        menu.addSeparator();
        JMenuItem out = new JMenuItem("Cerrar sesión");
        out.addActionListener(e -> setAdmin(null));
        menu.add(out);
        menu.show(accountButton, accountButton.getWidth() - 6, 4);
    }

    /** Inicia (usuario) o cierra (null) la sesión y muestra u oculta todo lo de administrar. */
    private void setAdmin(String user) {
        adminUser = user;
        if (user == null && filesPage.isShowing()) {
            // Se sale del editor: sin sesión no se pueden modificar instancias.
            Instance i = filesPage.instance() == null ? null : byId(filesPage.instance().id);
            if (i != null) showInstance(i);
            else showHome();
        }
        updateAccountButton();
        newButton.setVisible(canEdit());
        editBtn.setVisible(canEdit());
        deleteBtn.setVisible(canEdit());
        hideBtn.setVisible(canEdit() && published != null);
        rebuildSidebar();
        rebuildGrid();
        newButton.getParent().revalidate();
        newButton.getParent().repaint();
    }

    private void updateAccountButton() {
        if (adminUser == null) {
            accountButton.vector = new VIcon(VIcon.Kind.USER, 22);
            accountButton.caption = "Entrar";
            accountButton.captionColor = null;
            accountButton.setToolTipText(vault != null ? "Administradores: entrar con usuario y contraseña para editar" : "Iniciar sesión para administrar las instancias");
        } else {
            accountButton.vector = new AvatarIcon(adminUser);
            accountButton.caption = adminUser;
            accountButton.captionColor = new Color(0xE8E8EC);
            accountButton.setToolTipText("Administrador: " + adminUser);
        }
        accountButton.repaint();
    }

    /** Inicial del administrador en un círculo blanco, con un punto verde de sesión activa. */
    private static final class AvatarIcon implements Icon {
        private final String initial;

        AvatarIcon(String user) { initial = mclauncher.auth.AdminAccounts.initial(user); }

        @Override public int getIconWidth() { return 30; }
        @Override public int getIconHeight() { return 30; }

        @Override public void paintIcon(Component c, Graphics g0, int x, int y) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(new Color(0xF2F2F5));
            g.fillOval(x, y, 30, 30);
            g.setColor(Color.BLACK);
            g.setFont(c.getFont().deriveFont(Font.BOLD, 15f));
            FontMetrics fm = g.getFontMetrics();
            g.drawString(initial, x + (30 - fm.stringWidth(initial)) / 2, y + (30 - fm.getHeight()) / 2 + fm.getAscent());
            g.setColor(new Color(0x1E1E22));
            g.fillOval(x + 20, y + 20, 12, 12);
            g.setColor(new Color(0x3DDC84));
            g.fillOval(x + 22, y + 22, 8, 8);
            g.dispose();
        }
    }

    private void showSettings() {
        current = null;
        onSettings = true;
        cards.show(center, "settings");
        updateSidebarSelection();
    }

    /** Al salir de Ajustes se guarda lo pendiente. */
    private void leaveSettings() {
        if (onSettings) {
            onSettings = false;
            settingsPage.flush();
        }
    }

    /** Rehace los perfiles del launcher oficial de las instancias instaladas (RAM, argumentos, ventana). */
    private void refreshAllProfiles() {
        List<Instance> all = new ArrayList<>(instances);
        Thread t = new Thread(() -> {
            for (Instance inst : all) {
                if (!settings.instances.containsKey(inst.id) || settings.local(inst.id).installedVersionId == null) continue;
                try {
                    InstanceInstaller.updateProfile(inst, settings, repo);
                } catch (IOException e) {
                    log("No se pudo actualizar el perfil de " + inst.name + ": " + e.getMessage());
                }
            }
        }, "perfiles");
        t.setDaemon(true);
        t.start();
    }

    private void showHome() {
        leaveSettings();
        current = null;
        cards.show(center, "home");
        updateSidebarSelection();
    }

    private void showInstance(Instance inst) {
        leaveSettings();
        current = inst;
        if (!busy) {
            progressLabel.setText(" ");
            showProgress(false);
        }
        refreshPage();
        cards.show(center, "instance");
        updateSidebarSelection();
    }

    private void refreshPage() {
        Instance inst = current;
        if (inst == null) return;
        hero.setInstance(inst);
        String size = contentSummary(inst);
        pageSubtitle.setText("Minecraft " + inst.mcVersion + (inst.loader == mclauncher.model.LoaderType.VANILLA ? "" : " con " + inst.loaderLabel())
                + (size.isEmpty() ? "" : "  ·  " + size));
        hideBtn.setVisible(canEdit() && published != null);
        deleteBtn.setVisible(canEdit());
        hideBtn.setText(inst.hidden ? "Publicar" : "Ocultar");
        hideBtn.setToolTipText(inst.hidden ? "Ahora solo la ven los administradores: publicarla para todos los jugadores"
                : "Que solo la vean los administradores hasta que la publiques");

        Settings.LocalInstance local = settings.local(inst.id);
        String dir = local.gameDir == null ? "" : local.gameDir;
        folderPath.setText(shorten(dir, 90));
        folderPath.setToolTipText(dir);
        folderPath.setVisible(!dir.isBlank());
        browseBtn.setText(dir.isBlank() ? "Elegir carpeta" : "Cambiar carpeta");

        // Qué launcher es la carpeta y si coincide con la instancia
        mclauncher.install.TargetDetector.Target target = dir.isBlank() ? null : detect(dir);
        List<String> problems = target == null ? List.of() : mclauncher.install.TargetDetector.problems(target, inst);
        if (target == null) {
            detectLabel.setText("<html><div style='text-align:center'>Elige la carpeta de tu instancia (la que tiene mods, config, resourcepacks...).<br>"
                    + "Solo se copian los archivos: el juego lo abres desde tu launcher.</div></html>");
            detectLabel.setForeground(MUTED);
            detectLabel.setVisible(true);
        } else {
            // Solo se mira cómo está organizada la carpeta: Minecraft y el loader no se instalan ni se comprueban.
            List<String> found = mclauncher.install.GameFolder.found(Path.of(dir));
            List<String> notes = new ArrayList<>();
            if (found.isEmpty()) notes.add("No se ven carpetas de Minecraft aquí (mods, config...): se crearán al instalar.");
            if (!problems.isEmpty()) notes.add("Atención: " + String.join(" ", problems));
            // Si todo está bien no se dice nada: la carpeta detectada sale al dejar el ratón sobre la ruta.
            detectLabel.setText("<html><div style='width:460px; text-align:center'>" + escape(String.join("\n", notes)).replace("\n", "<br>") + "</div></html>");
            detectLabel.setForeground(WARN);
            detectLabel.setVisible(!notes.isEmpty());
            if (!target.launcher().startsWith("Carpeta propia")) {
                folderPath.setToolTipText("<html>" + escape(dir) + "<br>" + escape(target.describe()) + "</html>");
            }
        }

        boolean installed = InstanceInstaller.isInstalled(inst, settings);
        boolean needs = InstanceInstaller.needsInstall(inst, settings);
        if (!busy) {
            if (dir.isBlank()) setStatus("", MUTED);
            else if (!installed) setStatus("", MUTED);
            else if (local.installedPackVersion < inst.packVersion) setStatus("Hay una actualización: pulsa Actualizar", INFO);
            else if (needs) setStatus("Faltan o cambiaron archivos", WARN);
            else setStatus("Instalada. Abre Minecraft desde tu launcher.", new Color(0x4ADE9B));
        }
        boolean done = installed && !needs;
        boolean update = installed && local.installedPackVersion < inst.packVersion;
        if (!installed) mainBtn.setText("INSTALAR");
        else mainBtn.setText("REPARAR");
        // Instalada: solo «✓ Instalado» o «Actualizar» (no hay JUGAR: el juego se abre desde el launcher del jugador).
        mainBtn.setVisible(!installed || (needs && !update));
        mainBtn.setIcon(null);
        boolean inSession = sessionDir != null && inst.id.equals(sessionInstanceId);
        boolean otherSession = sessionDir != null && !inSession;
        if (inSession) {
            mainBtn.setText("DETENER");
            if (!busy) setStatus(sessionRunning ? "Jugando. Al cerrar Minecraft se quitarán los mods y packs."
                    : "Sesión lista: abre Minecraft desde tu launcher.", new Color(0x4ADE9B));
        } else if (otherSession && !busy) {
            setStatus("Hay una sesión abierta en otra instancia", WARN);
        }
        mainBtn.setDisabledIcon(mainBtn.getIcon());
        mainBtn.setEnabled(!busy && !otherSession);
        boolean inSessionNow = sessionDir != null && inst.id.equals(sessionInstanceId);
        installedBtn.setVisible(installed && !needs && !inSessionNow);
        updateBtn.setVisible(update && !inSessionNow);
        updateBtn.setEnabled(!busy && sessionDir == null);
        browseBtn.setEnabled(!busy && !inSession);
        editBtn.setEnabled(!busy);
        hideBtn.setEnabled(!busy);
        deleteBtn.setEnabled(!busy);
        hero.revalidate();
        hero.repaint();
    }

    private static String shorten(String path, int max) {
        if (path.length() <= max) return path;
        return path.substring(0, 12) + "…" + path.substring(path.length() - (max - 13));
    }

    private static String contentSummary(Instance inst) {
        // Solo el tamaño: lo que contiene (cuántos mods, configs...) no se muestra a los jugadores.
        if (inst.files.isEmpty()) return "";
        long total = 0;
        for (PackFile f : inst.files) total += f.size;
        return Ui.humanSize(total);
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private void setStatus(String text, Color color) {
        pageStatus.setText(text);
        pageStatus.setForeground(color);
        pageStatus.setVisible(!text.isBlank());
    }

    private void applyDir(String text) {
        Instance inst = current;
        if (inst == null) return;
        String dir = text == null ? "" : text.trim();
        Settings.LocalInstance local = settings.local(inst.id);
        String old = local.gameDir == null ? "" : local.gameDir;
        if (dir.equals(old)) return;
        if (dir.isEmpty()) return;
        // Si eligió la carpeta de fuera de una instancia de Prism/MultiMC, se usa la .minecraft de dentro.
        dir = mclauncher.install.GameFolder.resolve(Path.of(dir)).toString();
        if (dir.equals(old)) return;
        local.gameDir = dir;
        local.installedPackVersion = 0;
        local.officialProfile = null;
        saveSettingsQuietly();
        refreshPage();
    }

    private void browseDir() {
        if (current == null) return;
        String cur = settings.local(current.id).gameDir == null ? "" : settings.local(current.id).gameDir;
        Path dir = FilePicker.folder(this, "Carpeta de instalación de " + current.name, cur.isEmpty() ? mclauncher.install.GameFolder.usual() : Path.of(cur));
        if (dir != null) applyDir(dir.toAbsolutePath().toString());
    }

    // ================================================================== acciones

    private mclauncher.install.TargetDetector.Target detect(String dir) {
        try {
            return mclauncher.install.TargetDetector.detect(Path.of(dir), settings.minecraftRoot());
        } catch (RuntimeException e) {
            return null;
        }
    }

    // ================================================================== sesiones (contenido en streaming)

    private void onMainButton() {
        Instance inst = current;
        if (inst == null) return;
        if (sessionDir != null && inst.id.equals(sessionInstanceId)) {
            stopSession(false);
            return;
        }
        onInstall(false);
    }

    private void startSession(Instance inst) {
        String dir = settings.local(inst.id).gameDir;
        if (dir == null || dir.isBlank()) return;
        Path gameDir = Path.of(dir);
        if (!loaderReady(inst, detect(dir))) return;
        runTask(inst, "Preparando la sesión de " + inst.name, l -> {
            mclauncher.install.StreamSession.start(inst, gameDir, repo, l);
            SwingUtilities.invokeLater(() -> watchSession(gameDir, inst.id, false));
            return true;
        });
    }

    /** Vigila cada 2 s si Minecraft está abierto con esa carpeta; cuando se cierra, termina la sesión. */
    private void watchSession(Path gameDir, String instanceId, boolean alreadyRunning) {
        sessionDir = gameDir;
        sessionInstanceId = instanceId;
        sessionRunning = alreadyRunning;
        if (sessionTimer != null) sessionTimer.stop();
        sessionTimer = new javax.swing.Timer(2000, e -> {
            if (sessionChecking || sessionDir == null) return;
            sessionChecking = true;
            Path watched = sessionDir;
            Thread t = new Thread(() -> {
                boolean running = mclauncher.install.GameProcesses.running(watched);
                SwingUtilities.invokeLater(() -> {
                    sessionChecking = false;
                    if (!watched.equals(sessionDir)) return;
                    if (running && !sessionRunning) {
                        sessionRunning = true;
                        log("Minecraft abierto con la sesión de " + watched);
                        refreshPage();
                    } else if (!running && sessionRunning) {
                        log("Minecraft cerrado: se termina la sesión de " + watched);
                        stopSession(true);
                    }
                });
            }, "sesion-juego");
            t.setDaemon(true);
            t.start();
        });
        sessionTimer.start();
        refreshPage();
    }

    /** Quita el contenido de la sesión. Con Minecraft abierto no se puede (lo está usando). */
    private void stopSession(boolean gameClosed) {
        if (sessionDir == null) return;
        Path dir = sessionDir;
        if (!gameClosed && sessionRunning) {
            JOptionPane.showMessageDialog(this, "Minecraft sigue abierto con esta instancia.\n"
                    + "Ciérralo y los mods y packs se quitarán solos.", "Sesión en curso", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (sessionTimer != null) sessionTimer.stop();
        Instance inst = byId(sessionInstanceId);
        sessionDir = null;
        sessionInstanceId = null;
        sessionRunning = false;
        Thread t = new Thread(() -> {
            try {
                // Un momento para que Windows suelte los archivos del juego recién cerrado.
                if (gameClosed) Thread.sleep(1500);
                mclauncher.install.StreamSession.end(dir, logOnly());
            } catch (Exception e) {
                log("No se pudo terminar la sesión: " + e.getMessage());
            }
            SwingUtilities.invokeLater(() -> {
                if (current != null) refreshPage();
                if (inst != null && current == inst) setStatus("Sesión terminada: se quitaron los mods y packs.", MUTED);
            });
        }, "fin-sesion");
        t.setDaemon(true);
        t.start();
    }

    /** Listener que solo escribe en el registro. */
    private ProgressListener logOnly() {
        return new ProgressListener() {
            @Override public void status(String text) {}
            @Override public void progress(long done, long total) {}
            @Override public void log(String line) { MainWindow.this.log(line); }
        };
    }

    /** Al abrir el launcher: sigue la sesión si el juego aún está abierto, o limpia las que quedaron. */
    private void resumeSessions() {
        Thread t = new Thread(() -> {
            for (Path dir : mclauncher.install.StreamSession.registered()) {
                var record = mclauncher.install.StreamSession.read(dir);
                if (record != null && mclauncher.install.GameProcesses.running(dir)) {
                    SwingUtilities.invokeLater(() -> { if (sessionDir == null) watchSession(dir, record.instanceId, true); });
                } else {
                    try {
                        mclauncher.install.StreamSession.end(dir, logOnly());
                    } catch (Exception e) {
                        log("No se pudo limpiar la sesión de " + dir + ": " + e.getMessage());
                    }
                }
            }
        }, "sesiones-pendientes");
        t.setDaemon(true);
        t.start();
    }

    private void onInstall(boolean repair) {
        Instance inst = current;
        if (inst == null) return;
        if (settings.local(inst.id).gameDir == null) {
            browseDir();
            if (settings.local(inst.id).gameDir == null) return;
        }
        var target = detect(settings.local(inst.id).gameDir);
        List<String> problems = target == null ? List.of() : mclauncher.install.TargetDetector.problems(target, inst);
        if (!problems.isEmpty()) {
            int r = JOptionPane.showConfirmDialog(this,
                    String.join("\n", problems) + "\n\nEl juego probablemente no arrancará con estos mods.\n"
                            + "¿Instalar de todos modos?",
                    "La carpeta no coincide con la instancia", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (r != JOptionPane.YES_OPTION) return;
        }
        runTask(inst, (repair ? "Reparando " : "Instalando ") + inst.name, l -> {
            InstanceInstaller.Result res = InstanceInstaller.install(inst, settings, repo, l);
            String text = "Instalada. Abre Minecraft desde " + (res.target().thirdParty() ? res.target().launcher() : "tu launcher") + ".";
            SwingUtilities.invokeLater(() -> {
                setStatus(text, new Color(0x4ADE9B));
                if (!res.notes().isEmpty()) {
                    JOptionPane.showMessageDialog(this, String.join("\n\n", res.notes()), "Instalado, con un aviso",
                            JOptionPane.INFORMATION_MESSAGE);
                }
            });
            return true;
        });
    }

    /** El loader (Fabric, Forge, NeoForge) lo instala el jugador: si falta, se avisa y no se instala nada. */
    private boolean loaderReady(Instance inst, mclauncher.install.TargetDetector.Target target) {
        if (!mclauncher.install.LoaderCheck.required(inst)) return true;
        var check = mclauncher.install.LoaderCheck.check(inst, target, settings.minecraftRoot());
        if (check.ok()) return true;
        String msg = mclauncher.install.LoaderCheck.missingMessage(inst, check);
        JTextArea text = new JTextArea(msg);
        text.setEditable(false);
        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        text.setOpaque(false);
        text.setColumns(38);
        Object[] options = {"Abrir página de " + inst.loader.display(), "Cerrar"};
        int r = JOptionPane.showOptionDialog(this, text, "Falta " + inst.loader.display(), JOptionPane.DEFAULT_OPTION,
                JOptionPane.WARNING_MESSAGE, null, options, options[1]);
        if (r == 0) {
            try {
                mclauncher.util.SystemOpen.link(mclauncher.install.LoaderCheck.downloadPage(inst.loader));
            } catch (Exception e) {
                Ui.error(this, "No se pudo abrir el navegador", "Abre " + mclauncher.install.LoaderCheck.downloadPage(inst.loader) + " en tu navegador.");
            }
        }
        setStatus("Falta " + inst.loader.display() + ": instálalo y pulsa Instalar otra vez", new Color(0xF2B84B));
        return false;
    }

    private void openInstanceSettings() {
        Instance inst = current;
        if (inst == null) return;
        if (!new InstanceSettingsDialog(this, inst, settings).showDialog()) return;
        saveSettingsQuietly();
        try {
            InstanceInstaller.updateProfile(inst, settings, repo);
        } catch (IOException e) {
            Ui.error(this, "No se pudo actualizar el perfil del launcher oficial", e);
        }
    }

    /** Abre el editor de archivos de la instancia; con null crea una nueva primero. */
    private void openEditor(Instance inst) {
        if (!canEdit()) return;
        if (inst == null) {
            Instance created = new Instance();
            created.name = "";
            created.mcVersion = "1.21.1";
            if (!new InstanceGeneralDialog(this, repo, created, true).showDialog()) return;
            try {
                store("Guardando…", () -> repo.save(created));
            } catch (Exception e) {
                Ui.error(this, "No se pudo crear la instancia", e);
                return;
            }
            icons.clear();
            reload();
            inst = byId(created.id);
            if (inst == null) return;
        }
        // El editor trabaja con su propia copia de la instancia y la guarda en cada cambio.
        Instance copy = Json.GSON.fromJson(Json.GSON.toJson(inst), Instance.class);
        leaveSettings();
        current = byId(inst.id);
        filesPage.open(copy);
        cards.show(center, "files");
        updateSidebarSelection();
    }

    /** Oculta la instancia (solo la ven los administradores) o la publica para todos. */
    private void toggleHidden(Instance inst) {
        if (!canEdit() || published == null) return;
        boolean hide = !inst.hidden;
        String text = hide
                ? "¿Ocultar «" + inst.name + "» a los jugadores?\n\nDejarán de verla hasta que la publiques. Tú y los demás administradores\n"
                        + "la seguiréis viendo y podréis editarla. A quien ya la tenga instalada no se le borra nada."
                : "¿Publicar «" + inst.name + "»?\n\nLes aparecerá a todos los jugadores.";
        int r = JOptionPane.showConfirmDialog(this, text, hide ? "Ocultar instancia" : "Publicar instancia",
                JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (r != JOptionPane.YES_OPTION) return;
        try {
            store(hide ? "Ocultando…" : "Publicando…", () -> published.setHidden(inst.id, hide));
        } catch (Exception e) {
            Ui.error(this, hide ? "No se pudo ocultar" : "No se pudo publicar", e);
        }
        reload();
        if (current != null && !filesPage.isShowing()) refreshPage();
        if (filesPage.isShowing() && filesPage.instance() != null) {
            Instance now = byId(filesPage.instance().id);
            if (now != null) filesPage.externalUpdate(now);
        }
    }

    private void deleteInstance(Instance inst) {
        if (!canEdit() || busy) return;
        String text = vault != null
                ? "¿Eliminar «" + inst.name + "» para todos?\n\n"
                        + "Dejará de aparecer a todos los jugadores y administradores.\n"
                        + "Se borran sus archivos subidos que no use otra instancia.\n"
                        + "No se puede deshacer desde el launcher.\n\n"
                        + "A quien ya la tenga instalada no se le borra su carpeta."
                : "¿Eliminar la instancia \"" + inst.name + "\"?\n\n"
                        + "Se quita de la base de datos del launcher junto con sus archivos subidos\n"
                        + "y su perfil en el launcher oficial. La carpeta de instalación no se toca.";
        Object[] options = {"Eliminar", "Cancelar"};
        int r = JOptionPane.showOptionDialog(this, text, "Eliminar instancia", JOptionPane.DEFAULT_OPTION,
                JOptionPane.WARNING_MESSAGE, null, options, options[1]);
        if (r != 0) return;
        try {
            if (settings.instances.containsKey(inst.id)) OfficialLauncher.removeProfile(settings.minecraftRoot(), inst);
            store("Borrando…", () -> repo.delete(inst.id));
            settings.instances.remove(inst.id);
            SettingsStore.save(settings);
        } catch (Exception e) {
            Ui.error(this, "No se pudo eliminar", e);
        }
        reload();
        showHome();
    }

    private interface Task {
        boolean run(ProgressListener l) throws Exception;
    }

    private void runTask(Instance inst, String title, Task task) {
        if (busy) return;
        busy = true;
        refreshPage();
        showProgress(true);
        progress.setIndeterminate(true);
        progressLabel.setText(title + "...");
        setStatus("", MUTED);
        log("=== " + title + " ===");
        ProgressListener listener = new ProgressListener() {
            @Override public void status(String text) {
                SwingUtilities.invokeLater(() -> progressLabel.setText(text));
            }
            @Override public void progress(long done, long total) {
                SwingUtilities.invokeLater(() -> {
                    if (total <= 0) {
                        progress.setIndeterminate(true);
                    } else {
                        progress.setIndeterminate(false);
                        progress.setMaximum(1000);
                        progress.setValue((int) (done * 1000 / total));
                    }
                });
            }
            @Override public void log(String line) { MainWindow.this.log(line); }
        };
        Thread t = new Thread(() -> {
            boolean ok = false;
            try {
                ok = task.run(listener);
            } catch (Exception e) {
                log("ERROR: " + e.getMessage());
                SwingUtilities.invokeLater(() -> {
                    setStatus("No se pudo completar. Revisa el mensaje.", WARN);
                    Ui.error(this, title, e);
                });
            } finally {
                // Archivos descifrados del contenido: fuera en cuanto se han copiado.
                mclauncher.db.VaultRepository.cleanTemp(false);
                boolean success = ok;
                SwingUtilities.invokeLater(() -> {
                    busy = false;
                    showProgress(false);
                    progressLabel.setText(" ");
                    String keep = pageStatus.getText();
                    Color keepColor = pageStatus.getForeground();
                    if (current == inst) refreshPage();
                    if (success) setStatus(keep, keepColor);
                });
            }
        }, "launcher-task");
        t.setDaemon(true);
        t.start();
    }

    // ================================================================== contenido en GitHub (cifrado)

    private void setupVault() {
        published = (mclauncher.db.VaultRepository) repo;
        // Cualquier clic o tecla del administrador aplaza la caducidad de su sesión.
        java.awt.Toolkit.getDefaultToolkit().addAWTEventListener(e -> {
            mclauncher.vault.AdminSession s = vault.admin;
            if (s != null) s.touch();
        }, java.awt.AWTEvent.MOUSE_EVENT_MASK | java.awt.AWTEvent.KEY_EVENT_MASK);
        // Sesión de administrador: se cierra sola a los 5 minutos sin actividad.
        new javax.swing.Timer(3000, e -> {
            if (adminUser != null && !vault.adminActive()) endAdmin(true);
        }).start();
        // Cambios en GitHub: se miran cada 15 segundos (sin descargar nada si no hay commits nuevos) y al volver a la ventana.
        new javax.swing.Timer(15_000, e -> refreshPublished()).start();
        addWindowFocusListener(new java.awt.event.WindowAdapter() {
            @Override public void windowGainedFocus(java.awt.event.WindowEvent e) {
                if (System.currentTimeMillis() - lastRefresh > 5_000) refreshPublished();
            }
        });
    }

    private boolean keyNotice;

    /** Vuelve a leer las instancias de GitHub en segundo plano; si cambiaron, se ve al momento («Actualizar»). */
    private void refreshPublished() {
        if (refreshing || vault.unlocked == null || busy) return;
        refreshing = true;
        lastRefresh = System.currentTimeMillis();
        Thread t = new Thread(() -> {
            try {
                if (published.refresh()) SwingUtilities.invokeLater(() -> {
                    icons.clear();
                    reload();
                    if (current != null && !filesPage.isShowing()) refreshPage();
                    // Otro administrador cambió la instancia que se está editando: se ve al momento.
                    if (filesPage.isShowing() && filesPage.instance() != null) {
                        Instance i = byId(filesPage.instance().id);
                        if (i != null) filesPage.externalUpdate(i);
                    }
                });
            } catch (mclauncher.vault.Vault.KeyChangedException e) {
                SwingUtilities.invokeLater(() -> {
                    if (keyNotice) return;
                    keyNotice = true;
                    JOptionPane.showMessageDialog(this, "El administrador cambió las claves del contenido.\n"
                            + "Cierra y vuelve a abrir el launcher para entrar de nuevo.", "Contenido", JOptionPane.INFORMATION_MESSAGE);
                });
            } catch (IOException e) {
                log("No se pudo comprobar si hay cambios: " + e.getMessage());
            } finally {
                refreshing = false;
            }
        }, "vault-refresh");
        t.setDaemon(true);
        t.start();
    }

    private void onVaultAccount() {
        if (adminUser == null) {
            vaultLogin();
            return;
        }
        mclauncher.vault.AdminSession s = vault.admin;
        if (s == null || !s.active()) {
            endAdmin(true);
            return;
        }
        JPopupMenu menu = new JPopupMenu();
        JLabel who = new JLabel("<html><b>" + escape(s.username) + "</b> · " + s.role.label + "<br>" + VaultAdminUi.timeLeft(s) + "</html>");
        who.setBorder(BorderFactory.createEmptyBorder(6, 12, 6, 12));
        who.setForeground(new Color(0x9A9AA3));
        menu.add(who);
        menu.addSeparator();
        JMenuItem accounts = new JMenuItem("Cuentas…");
        accounts.addActionListener(e -> VaultAdminUi.accounts(this, vault));
        menu.add(accounts);
        if (s.role == mclauncher.vault.Vault.Role.OWNER) {
            JMenuItem token = new JMenuItem("Token de acceso…");
            token.addActionListener(e -> VaultAdminUi.changeToken(this, vault, null));
            menu.add(token);
        }
        if (hasOldLocal()) {
            JMenuItem up = new JMenuItem("Subir las instancias guardadas en este PC…");
            up.addActionListener(e -> uploadOldLocal());
            menu.add(up);
        }
        menu.addSeparator();
        JMenuItem out = new JMenuItem("Cerrar sesión");
        out.addActionListener(e -> endAdmin(false));
        menu.add(out);
        menu.show(accountButton, accountButton.getWidth() - 6, 4);
    }

    private void vaultLogin() {
        if (vault.vault == null || !vault.vault.initialized()) {
            JOptionPane.showMessageDialog(this, "El contenido todavía no está configurado.\n"
                    + "Cierra y abre el launcher: el propietario lo configura desde la pantalla de inicio.", "Administrar",
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        mclauncher.vault.AdminSession s = VaultAdminUi.adminLogin(this, vault);
        if (s == null) return;
        vault.admin = s;
        if (s.tokenProblem() != null) {
            // Solo llega aquí el propietario: sin token válido no se puede guardar nada.
            if (!VaultAdminUi.changeToken(this, vault, s.tokenProblem())) {
                s.end();
                vault.admin = null;
                return;
            }
        }
        // Los jugadores entran sin cuenta: si este contenido aún no lo permite (o cambió la llave del launcher),
        // el administrador lo activa ahora, una vez.
        if (!vault.vault.publicAccess()) {
            try {
                VaultAdminUi.busy(this, "Activando el acceso sin cuenta…", () -> {
                    vault.vault.enablePublicAccess(s.require());
                    return null;
                });
            } catch (Exception e) {
                Ui.error(this, "No se pudo activar el acceso sin cuenta", e);
            }
        }
        if (vault.unlocked == null) {
            mclauncher.vault.Vault.Unlocked open = vault.vault.unlockPublic();
            if (open == null) {
                mclauncher.vault.Vault.Unlocked a = s.require();
                open = new mclauncher.vault.Vault.Unlocked(a.key(), a.keyVersion(), null, mclauncher.vault.Vault.Role.PLAYER, null, a.adminVersion());
            }
            vault.unlocked = open;
        }
        setAdmin(s.username);
        reload();
        refreshPublished();
    }

    /** Cierra la sesión de administrador (a mano o porque caducó). */
    private void endAdmin(boolean expired) {
        if (adminUser == null) return;
        mclauncher.vault.AdminSession s = vault.admin;
        if (s != null) s.end();
        vault.admin = null;
        published.forgetHidden();
        setAdmin(null);
        mclauncher.db.VaultRepository.cleanTemp(false);
        reload();
        if (expired) {
            JOptionPane.showMessageDialog(this, "La sesión de administrador se cerró tras 5 minutos sin actividad.\n"
                    + "Lo que ya habías guardado no se pierde.", "Sesión de administrador", JOptionPane.INFORMATION_MESSAGE);
        }
    }

    private boolean hasOldLocal() {
        try {
            return !oldLocal.list().isEmpty();
        } catch (IOException e) {
            return false;
        }
    }

    /** Versiones anteriores guardaban las instancias en este PC: se suben cifradas a GitHub (una vez). */
    private void uploadOldLocal() {
        List<Instance> old;
        try {
            old = oldLocal.list();
        } catch (IOException e) {
            Ui.error(this, "Subir instancias", e);
            return;
        }
        StringBuilder names = new StringBuilder();
        for (Instance i : old) names.append("\n  • ").append(i.name);
        int r = JOptionPane.showConfirmDialog(this, "Se subirán cifradas estas instancias guardadas en este PC:" + names
                        + "\n\nSi ya existen (mismo id), se reemplazan. ¿Subir?", "Subir instancias",
                JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (r != JOptionPane.YES_OPTION) return;
        try {
            VaultAdminUi.busy(this, "Cifrando y subiendo…", () -> {
                vault.manifest = vault.vault.uploadLocal(vault.admin.require(), oldLocal, ProgressListener.NONE);
                published.refresh();
                return null;
            });
        } catch (Exception e) {
            VaultAdminUi.error(this, "Subir instancias", e);
            return;
        }
        reload();
        int del = JOptionPane.showConfirmDialog(this, "Subidas. ¿Borrar ya las copias de este PC?\n"
                + "(Las instancias se leen en línea; estas copias no se usan.)", "Subir instancias", JOptionPane.YES_NO_OPTION);
        if (del == JOptionPane.YES_OPTION) {
            try {
                for (Instance i : old) oldLocal.delete(i.id);
            } catch (IOException e) {
                Ui.error(this, "Borrar copias locales", e);
            }
        }
    }

    /** Guarda en la base de datos: con GitHub, fuera de la interfaz y con un aviso mientras sube. */
    private void store(String text, IoAction a) throws Exception {
        if (vault == null) {
            a.run();
            return;
        }
        VaultAdminUi.busy(this, text, () -> {
            a.run();
            return null;
        });
    }

    private interface IoAction {
        void run() throws Exception;
    }

    // ================================================================== datos

    private void reload() {
        try {
            instances = repo.list();
        } catch (IOException e) {
            instances = new ArrayList<>();
            Ui.error(this, "No se pudo leer la base de datos", e);
        }
        if (current != null) {
            current = byId(current.id);
            // Ya no está (se borró o se ocultó): su página no se queda abierta.
            if (current == null && !filesPage.isShowing()) {
                showHome();
            }
        }
        rebuildGrid();
        rebuildSidebar();
    }

    private Instance byId(String id) {
        for (Instance i : instances) if (i.id.equals(id)) return i;
        return null;
    }

    /** Lo que ya no se escribe en el registro (sesiones de administrador, recuentos, qué se ocultó...). */
    private static final List<String> OLD_LOG_NOISE = List.of("Sesión de administrador", "Carpetas encontradas:",
            "La carpeta no tenía carpetas de Minecraft", "Mods ocultos para los launchers", "Archivos ocultos para los launchers",
            "  Archivos: ", "Resource packs activados:", "Shader activado:", "Pantalla completa activada",
            "archivos de la instancia: descargando", " encontrado en ", " instalado como ");

    /** Quita del registro las líneas de versiones anteriores que ya no hacen falta (también los recuentos de archivos). */
    private static void tidyLog() {
        Path f = AppPaths.logs().resolve("launcher.log");
        try {
            if (!Files.isRegularFile(f)) return;
            List<String> lines = Files.readAllLines(f, StandardCharsets.UTF_8);
            List<String> kept = new ArrayList<>();
            for (String line : lines) {
                if (OLD_LOG_NOISE.stream().noneMatch(line::contains)) kept.add(noServer(line.replaceFirst("  Se guardaron \\d+ archivos en ", "  Copia de seguridad de lo retirado: ")));
            }
            if (!kept.equals(lines)) Files.write(f, kept, StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException ignored) {
            // el registro es opcional
        }
    }

    /** El registro nunca dice dónde está el contenido (direcciones ni nombre del servidor). */
    private static String noServer(String line) {
        return line.toLowerCase(java.util.Locale.ROOT).contains("git") ? mclauncher.util.Http.scrub(line) : line;
    }

    private synchronized void log(String line) {
        line = noServer(line);
        try {
            Files.createDirectories(AppPaths.logs());
            Files.writeString(AppPaths.logs().resolve("launcher.log"),
                    LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")) + "  " + line + System.lineSeparator(),
                    StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ignored) {
            // el registro es opcional
        }
    }

    private void saveSettingsQuietly() {
        try {
            SettingsStore.save(settings);
        } catch (IOException e) {
            log("No se pudieron guardar los ajustes: " + e.getMessage());
        }
    }

    private void onClose() {
        if (sessionDir != null) {
            if (sessionRunning) {
                int r = JOptionPane.showConfirmDialog(this, "Minecraft sigue abierto con la sesión.\n"
                                + "Si cierras el launcher, los mods y packs se quitarán la próxima vez que lo abras.\n¿Salir de todos modos?",
                        "Salir", JOptionPane.YES_NO_OPTION);
                if (r != JOptionPane.YES_OPTION) return;
            } else {
                // Sesión preparada pero sin jugar: se quita ya.
                try {
                    mclauncher.install.StreamSession.end(sessionDir, logOnly());
                } catch (Exception e) {
                    log("No se pudo terminar la sesión al salir: " + e.getMessage());
                }
            }
        }
        if (busy) {
            int r = JOptionPane.showConfirmDialog(this, "Hay una instalación en curso. ¿Salir de todos modos?",
                    "Salir", JOptionPane.YES_NO_OPTION);
            if (r != JOptionPane.YES_OPTION) return;
        }
        saveSettingsQuietly();
        dispose();
        System.exit(0);
    }
}
