package mclauncher.ui;

import com.formdev.flatlaf.FlatClientProperties;
import mclauncher.AppPaths;
import mclauncher.db.InstanceRepository;
import mclauncher.install.FileMetadata;
import mclauncher.loader.Modrinth;
import mclauncher.model.Instance;
import mclauncher.model.LoaderType;
import mclauncher.model.PackFile;
import mclauncher.model.PackFile.Category;
import mclauncher.util.Hashing;
import mclauncher.util.Http;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JTree;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Stream;

/**
 * Editor de la instancia (modo administrador): nombre e icono arriba y los archivos por pestañas
 * (Mods, Resource packs, Shaders, Configs, Extra). Cada cambio se guarda al momento.
 */
final class InstanceFilesPage extends JPanel {
    private static final Set<String> TEXT_EXT = Set.of("txt", "json", "json5", "toml", "properties", "cfg", "conf", "ini",
            "yml", "yaml", "snbt", "js", "mcmeta", "lang", "csv", "xml", "md", "zs", "mcfunction", "nbt.txt");

    private final InstanceRepository repo;
    private final Runnable onChanged;
    private final Runnable onBack;
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "files-page");
        t.setDaemon(true);
        return t;
    });

    private Instance inst;
    private Category tab = Category.MODS;
    private final Set<PackFile> selected = new LinkedHashSet<>();

    // cabecera
    private final JButton iconBtn = new JButton();
    private final JTextField nameField = new JTextField();
    private final JLabel versionLine = new JLabel();
    private final JButton updatesBtn = Theme.outline("Buscar actualizaciones");
    private final JButton modrinthBtn = Theme.outline("Buscar en Modrinth");
    private final JButton copyBtn = Theme.outline("Copiar de otra instancia");
    private final JButton uploadBtn = Theme.primary("Subir archivo(s)");
    private final JPanel tabsBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    private final JLabel statusLabel = new JLabel(" ");
    private final javax.swing.JProgressBar uploadBar = new javax.swing.JProgressBar();
    /** Operaciones en marcha (subidas y guardados): mientras haya alguna no se recarga desde GitHub. */
    private final java.util.concurrent.atomic.AtomicInteger working = new java.util.concurrent.atomic.AtomicInteger();

    /** true mientras se suben o guardan archivos. */
    boolean isWorking() { return working.get() > 0; }
    /** Al arrastrar archivos encima: carpeta donde se subirán (null = no se está arrastrando). */
    private String dropWhere;

    // lista (mods, resource packs, shaders)
    private final CardLayout bodyCards = new CardLayout();
    private final JPanel body = new JPanel(bodyCards);
    private final JTextField search = new JTextField();
    private final JComboBox<String> order = new JComboBox<>(new String[]{"Orden: nombre", "Orden: más recientes", "Orden: tamaño"});
    private final JLabel summary = new JLabel();
    private final JPanel selectionBar = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
    private final JLabel selectionLabel = new JLabel();
    private final JPanel list = new JPanel();

    // árbol (configs, extra)
    private final JLabel treeNote = new JLabel();
    private final JTextField treeSearch = new JTextField();
    private final JTree tree = new JTree(new DefaultTreeModel(new DefaultMutableTreeNode()));
    private final JPanel viewer = new JPanel(new BorderLayout());
    private final JTextArea editor = new JTextArea();
    private PackFile editing;
    private boolean editorDirty;

    InstanceFilesPage(InstanceRepository repo, Runnable onChanged, Runnable onBack) {
        super(new BorderLayout());
        this.repo = repo;
        this.onChanged = onChanged;
        this.onBack = onBack;
        setOpaque(false);
        add(buildHeader(), BorderLayout.NORTH);
        body.setOpaque(false);
        body.add(buildListView(), "list");
        body.add(buildTreeView(), "tree");
        add(body, BorderLayout.CENTER);
        installDrop();
        FileIcons.setOpener(f -> inst == null ? null : repo.localFile(inst, f));
    }

    void open(Instance instance) {
        this.inst = instance;
        this.tab = Category.MODS;
        selected.clear();
        editing = null;
        search.setText("");
        treeSearch.setText("");
        refreshAll();
        // Información de los archivos que aún no la tienen (lee los jars y pregunta a Modrinth).
        run("Buscando información de los archivos...", false, () -> FileMetadata.enrich(inst, repo, inst.files));
    }

    Instance instance() { return inst; }

    // ================================================================== cabecera

    private JComponent buildHeader() {
        JPanel header = new JPanel();
        header.setOpaque(false);
        header.setLayout(new BoxLayout(header, BoxLayout.Y_AXIS));
        header.setBorder(BorderFactory.createEmptyBorder(18, 32, 0, 32));

        JButton back = new JButton("Volver a la instancia", new VIcon(VIcon.Kind.BACK, 14, Theme.MUTED));
        Ui.style(back, "foreground: #9A9AA3; font: -1 bold; margin: 2,0,2,0");
        back.putClientProperty("JButton.buttonType", "toolBarButton");
        back.setFocusable(false);
        back.addActionListener(e -> onBack.run());

        // Icono + nombre editables
        iconBtn.putClientProperty("JButton.buttonType", "toolBarButton");
        iconBtn.setFocusable(false);
        iconBtn.setToolTipText("Cambiar icono o fondo");
        iconBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        iconBtn.addActionListener(e -> iconMenu().show(iconBtn, 0, iconBtn.getHeight()));

        Ui.style(nameField, "font: +15 bold; background: #000000; foreground: #F5F5F7; borderColor: #000000;"
                + "focusedBorderColor: #E6E6EA; arc: 10; margin: 2,6,2,6; focusWidth: 0");
        nameField.setToolTipText("Haz clic para cambiar el nombre");
        nameField.addActionListener(e -> { saveName(); requestFocusInWindow(); });
        nameField.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override public void focusLost(java.awt.event.FocusEvent e) { saveName(); }
        });
        JLabel sub = Theme.label("Mods, resource packs, shaders y configs de esta instancia", Theme.MUTED, null);
        versionLine.setForeground(Theme.DIM);
        JButton general = new JButton("Ajustes de la instancia");
        Ui.style(general, "foreground: #E2E2E8; font: bold; margin: 0,6,0,6");
        general.putClientProperty("JButton.buttonType", "toolBarButton");
        general.setFocusable(false);
        general.addActionListener(e -> openGeneral());
        JPanel versionRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        versionRow.setOpaque(false);
        versionRow.add(versionLine);
        versionRow.add(Box.createHorizontalStrut(6));
        versionRow.add(general);

        JPanel titles = new JPanel();
        titles.setOpaque(false);
        titles.setLayout(new BoxLayout(titles, BoxLayout.Y_AXIS));
        for (JComponent c : new JComponent[]{nameField, sub, versionRow}) c.setAlignmentX(LEFT_ALIGNMENT);
        sub.setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 0));
        versionRow.setBorder(BorderFactory.createEmptyBorder(4, 8, 0, 0));
        titles.add(nameField);
        titles.add(sub);
        titles.add(versionRow);

        JPanel left = new JPanel(new BorderLayout(10, 0));
        left.setOpaque(false);
        left.add(iconBtn, BorderLayout.WEST);
        left.add(titles, BorderLayout.CENTER);

        updatesBtn.addActionListener(e -> findUpdates());
        modrinthBtn.addActionListener(e -> openModrinth());
        copyBtn.addActionListener(e -> copyFromOther());
        uploadBtn.addActionListener(e -> uploadToList());
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        actions.setOpaque(false);
        actions.add(updatesBtn);
        actions.add(modrinthBtn);
        actions.add(copyBtn);
        actions.add(uploadBtn);

        // Título a la izquierda y botones a la derecha; si no caben, los botones bajan a otra fila.
        JPanel top = new JPanel(new java.awt.LayoutManager() {
            private boolean stacked(Container p) {
                return left.getPreferredSize().width + 24 + actions.getPreferredSize().width > p.getWidth();
            }
            @Override public void layoutContainer(Container p) {
                Dimension l = left.getPreferredSize(), a = actions.getPreferredSize();
                if (p.getWidth() > 0 && stacked(p)) {
                    left.setBounds(0, 0, p.getWidth(), l.height);
                    actions.setBounds(0, l.height + 14, p.getWidth(), a.height);
                    ((FlowLayout) actions.getLayout()).setAlignment(FlowLayout.LEFT);
                    ((FlowLayout) actions.getLayout()).setHgap(0);
                } else {
                    int aw = a.width;
                    left.setBounds(0, 0, p.getWidth() - aw - 24, l.height);
                    actions.setBorder(null);
                    ((FlowLayout) actions.getLayout()).setAlignment(FlowLayout.RIGHT);
                    actions.setBounds(p.getWidth() - aw, 6, aw, a.height);
                }
            }
            @Override public Dimension preferredLayoutSize(Container p) {
                Dimension l = left.getPreferredSize(), a = actions.getPreferredSize();
                if (p.getWidth() > 0 && stacked(p)) return new Dimension(l.width, l.height + 14 + a.height);
                return new Dimension(l.width + 24 + a.width, Math.max(l.height, a.height));
            }
            @Override public Dimension minimumLayoutSize(Container p) { return new Dimension(0, 0); }
            @Override public void addLayoutComponent(String n, Component c) {}
            @Override public void removeLayoutComponent(Component c) {}
        });
        top.setOpaque(false);
        top.add(left);
        top.add(actions);

        // Pestañas
        tabsBar.setOpaque(false);
        JPanel tabsRow = new JPanel(new BorderLayout()) {
            @Override protected void paintComponent(Graphics g) {
                g.setColor(Theme.BORDER);
                g.fillRect(0, getHeight() - 1, getWidth(), 1);
            }
        };
        tabsRow.setOpaque(false);
        tabsRow.add(tabsBar, BorderLayout.WEST);
        statusLabel.setForeground(Theme.MUTED);
        Ui.style(statusLabel, "font: -1");
        uploadBar.setStringPainted(true);
        uploadBar.setVisible(false);
        uploadBar.setPreferredSize(new Dimension(210, 20));
        // Relleno blanco con texto negro encima; fondo oscuro con texto claro.
        uploadBar.setUI(new com.formdev.flatlaf.ui.FlatProgressBarUI() {
            @Override protected Color getSelectionForeground() { return Color.BLACK; }          // texto sobre el relleno
            @Override protected Color getSelectionBackground() { return new Color(0xE6E6EA); } // texto sobre el fondo
        });
        Ui.style(uploadBar, "font: -1 bold; foreground: #E6E6EA; background: #26262B; arc: 999");
        JPanel statusBox = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 2));
        statusBox.setOpaque(false);
        statusBox.add(statusLabel);
        statusBox.add(uploadBar);
        tabsRow.add(statusBox, BorderLayout.EAST);

        for (JComponent c : new JComponent[]{back, top, tabsRow}) c.setAlignmentX(LEFT_ALIGNMENT);
        header.add(back);
        header.add(Box.createVerticalStrut(10));
        header.add(top);
        header.add(Box.createVerticalStrut(22));
        header.add(tabsRow);
        return header;
    }

    private JPopupMenu iconMenu() {
        JPopupMenu m = new JPopupMenu();
        JMenuItem choose = new JMenuItem("Elegir icono...");
        choose.addActionListener(e -> {
            Path p = chooseImage("Icono de la instancia");
            if (p == null) return;
            run("Guardando icono...", false, () -> {
                inst.pendingIcon = p;
                inst.removeIcon = false;
                return true;
            });
        });
        JMenuItem gen = new JMenuItem("Usar icono generado");
        gen.addActionListener(e -> run("Guardando icono...", false, () -> {
            inst.pendingIcon = null;
            inst.removeIcon = true;
            return true;
        }));
        JMenuItem banner = new JMenuItem("Elegir fondo de la portada...");
        banner.addActionListener(e -> {
            Path p = chooseImage("Fondo de la portada (horizontal, p. ej. 1920×1080)");
            if (p == null) return;
            run("Guardando fondo...", false, () -> {
                inst.pendingBanner = p;
                inst.removeBanner = false;
                return true;
            });
        });
        JMenuItem noBanner = new JMenuItem("Usar fondo generado");
        noBanner.addActionListener(e -> run("Guardando fondo...", false, () -> {
            inst.pendingBanner = null;
            inst.removeBanner = true;
            return true;
        }));
        m.add(choose);
        m.add(gen);
        m.addSeparator();
        m.add(banner);
        m.add(noBanner);
        return m;
    }

    private Path chooseImage(String title) {
        Path p = FilePicker.file(this, title, null, new FilePicker.Filter("Imágenes (PNG, JPG, GIF)", "png", "jpg", "jpeg", "gif"));
        if (p == null) return null;
        try {
            if (javax.imageio.ImageIO.read(p.toFile()) == null) throw new IOException("No es una imagen válida.");
        } catch (IOException e) {
            Ui.error(this, "Imagen", e);
            return null;
        }
        return p;
    }

    private void saveName() {
        if (inst == null) return;
        String n = nameField.getText().trim();
        if (n.isEmpty()) {
            nameField.setText(inst.name);
            return;
        }
        if (n.equals(inst.name)) return;
        run("Guardando nombre...", false, () -> {
            inst.name = n;
            return true;
        });
    }

    private void openGeneral() {
        if (inst == null) return;
        InstanceGeneralDialog d = new InstanceGeneralDialog(SwingUtilities.getWindowAncestor(this), repo, inst, false);
        if (!d.showDialog()) return;
        run("Guardando ajustes...", true, () -> true);
    }

    private void rebuildTabs() {
        tabsBar.removeAll();
        Map<Category, Integer> counts = new EnumMap<>(Category.class);
        for (PackFile f : snapshot()) counts.merge(f.category(), 1, Integer::sum);
        for (Category c : Category.values()) {
            tabsBar.add(new Tab(c, c.isList() ? counts.getOrDefault(c, 0) : -1));
            tabsBar.add(Box.createHorizontalStrut(10));
        }
        tabsBar.revalidate();
        tabsBar.repaint();
    }

    private final class Tab extends JComponent {
        private final Category c;
        private final JLabel text;
        private final Theme.Badge badge;
        private boolean hover;

        Tab(Category c, int count) {
            this.c = c;
            setLayout(new FlowLayout(FlowLayout.LEFT, 6, 0));
            setBorder(BorderFactory.createEmptyBorder(10, 6, 12, 6));
            text = new JLabel(c.title);
            Ui.style(text, "font: +1 bold");
            add(text);
            badge = count >= 0 ? new Theme.Badge(String.valueOf(count), Theme.MUTED, Theme.BADGE, null, false) : null;
            if (badge != null) add(badge);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override public void mouseEntered(MouseEvent e) { hover = true; repaint(); }
                @Override public void mouseExited(MouseEvent e) { hover = false; repaint(); }
            });
            Ui.onClick(this, () -> selectTab(c));
        }

        @Override public Dimension getPreferredSize() { return getLayout().preferredLayoutSize(this); }

        @Override protected void paintComponent(Graphics g) {
            boolean on = tab == c;
            text.setForeground(on ? Theme.TEXT : hover ? new Color(0xCFCFD6) : Theme.MUTED);
            if (on) {
                g.setColor(Theme.ACCENT);
                g.fillRect(6, getHeight() - 3, getWidth() - 12, 3);
            }
        }
    }

    private void selectTab(Category c) {
        if (!confirmDiscardEditor()) return;
        tab = c;
        selected.clear();
        editing = null;
        search.setText("");
        treeSearch.setText("");
        refreshAll();
    }

    // ================================================================== vista de lista

    private JComponent buildListView() {
        JPanel p = new JPanel(new BorderLayout());
        p.setOpaque(false);
        p.setBorder(BorderFactory.createEmptyBorder(20, 32, 0, 32));

        search.putClientProperty(FlatClientProperties.TEXT_FIELD_LEADING_ICON, new VIcon(VIcon.Kind.SEARCH, 15, Theme.DIM));
        search.putClientProperty(FlatClientProperties.TEXT_FIELD_SHOW_CLEAR_BUTTON, true);
        Ui.style(search, "background: #0E0E12; borderColor: #24242B; focusedBorderColor: #E6E6EA; arc: 10; margin: 7,8,7,8");
        search.setPreferredSize(new Dimension(340, 38));
        search.getDocument().addDocumentListener(onChange(this::rebuildList));
        Ui.style(order, "background: #000000; borderColor: #34343C; arc: 999; buttonBackground: #000000; padding: 6,12,6,12");
        order.setPreferredSize(new Dimension(190, 38));
        order.setFocusable(false);
        order.addActionListener(e -> rebuildList());

        JPanel tools = new JPanel(new BorderLayout());
        tools.setOpaque(false);
        JPanel leftTools = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        leftTools.setOpaque(false);
        leftTools.add(search);
        leftTools.add(Box.createHorizontalStrut(12));
        leftTools.add(order);
        tools.add(leftTools, BorderLayout.WEST);

        summary.setForeground(Theme.MUTED);
        Ui.style(summary, "font: -1");
        selectionLabel.setForeground(Theme.TEXT);
        Ui.style(selectionLabel, "font: bold");
        JButton clearSel = Theme.small("Quitar selección");
        clearSel.addActionListener(e -> { selected.clear(); rebuildList(); });
        JButton delSel = new JButton("Eliminar", new VIcon(VIcon.Kind.TRASH, 14, Theme.RED));
        Ui.style(delSel, "background: #1F0E10; hoverBackground: #2A1216; foreground: #F0727A; borderColor: #4A2228;"
                + "borderWidth: 1; focusWidth: 0; arc: 10; font: bold");
        delSel.setFocusable(false);
        delSel.addActionListener(e -> removeFiles(new ArrayList<>(selected)));
        selectionBar.setOpaque(false);
        selectionBar.add(selectionLabel);
        selectionBar.add(clearSel);
        selectionBar.add(delSel);
        JPanel right = new JPanel(new CardLayout());
        right.setOpaque(false);
        JPanel sumWrap = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 10));
        sumWrap.setOpaque(false);
        sumWrap.add(summary);
        right.add(sumWrap, "summary");
        right.add(selectionBar, "selection");
        right.setName("toolsRight");
        tools.add(right, BorderLayout.EAST);
        p.add(tools, BorderLayout.NORTH);

        list.setOpaque(false);
        list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
        list.setBorder(BorderFactory.createEmptyBorder(20, 0, 24, 0));
        JPanel holder = new JPanel(new BorderLayout());
        holder.setOpaque(false);
        holder.add(list, BorderLayout.NORTH);
        JScrollPane sp = new JScrollPane(holder);
        sp.setBorder(null);
        sp.setOpaque(false);
        Theme.clear(sp);
        sp.getVerticalScrollBar().setUnitIncrement(28);
        p.add(sp, BorderLayout.CENTER);
        return p;
    }

    private void rebuildList() {
        if (inst == null || !tab.isList()) return;
        String q = search.getText().trim().toLowerCase(Locale.ROOT);
        List<PackFile> all = new ArrayList<>();
        for (PackFile f : snapshot()) if (f.category() == tab) all.add(f);
        selected.retainAll(new HashSet<>(all));
        List<PackFile> shown = new ArrayList<>();
        for (PackFile f : all) {
            if (q.isEmpty() || contains(f.displayName(), q) || contains(f.fileName(), q) || contains(f.modId, q)
                    || contains(f.author, q) || contains(f.description, q)) shown.add(f);
        }
        Comparator<PackFile> cmp = switch (order.getSelectedIndex()) {
            case 1 -> Comparator.comparingLong((PackFile f) -> f.addedAt).reversed();
            case 2 -> Comparator.comparingLong((PackFile f) -> f.size).reversed();
            default -> Comparator.comparing((PackFile f) -> f.displayName().toLowerCase(Locale.ROOT));
        };
        shown.sort(cmp);

        list.removeAll();
        for (PackFile f : shown) {
            list.add(new FileRow(f));
            list.add(Box.createVerticalStrut(10));
        }
        if (shown.isEmpty()) {
            JLabel empty = Theme.label(all.isEmpty()
                    ? "Aún no hay " + tab.plural + ". Usa «Subir archivo(s)» o «Buscar en Modrinth»."
                    : "Ningún resultado para «" + search.getText().trim() + "».", Theme.MUTED, null);
            empty.setBorder(BorderFactory.createEmptyBorder(30, 4, 0, 0));
            list.add(empty);
        }
        long total = all.stream().mapToLong(f -> f.size).sum();
        summary.setText(all.size() + " " + (all.size() == 1 ? tab.singular : tab.plural) + " · " + Ui.humanSize(total));
        selectionLabel.setText(selected.size() + (selected.size() == 1 ? " seleccionado" : " seleccionados"));
        JPanel right = findNamed(body, "toolsRight");
        if (right != null) ((CardLayout) right.getLayout()).show(right, selected.isEmpty() ? "summary" : "selection");
        search.putClientProperty("JTextField.placeholderText", "Buscar " + tab.plural + "...");
        list.revalidate();
        list.repaint();
    }

    private static JPanel findNamed(Component root, String name) {
        if (root instanceof JPanel p && name.equals(p.getName())) return p;
        if (root instanceof java.awt.Container c) {
            for (Component ch : c.getComponents()) {
                JPanel r = findNamed(ch, name);
                if (r != null) return r;
            }
        }
        return null;
    }

    private static boolean contains(String s, String q) {
        return s != null && s.toLowerCase(Locale.ROOT).contains(q);
    }

    /** Tarjeta de un mod / resource pack / shader. */
    private final class FileRow extends Theme.Card {
        FileRow(PackFile f) {
            super(new BorderLayout(14, 0), 16);
            setBorder(BorderFactory.createEmptyBorder(14, 16, 14, 12));

            JCheckBox check = new JCheckBox();
            check.setOpaque(false);
            check.setFocusable(false);
            check.setSelected(selected.contains(f));
            check.addActionListener(e -> {
                if (check.isSelected()) selected.add(f);
                else selected.remove(f);
                rebuildList();
            });
            JLabel icon = new JLabel(FileIcons.get(f, 52, this));
            JPanel west = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
            west.setOpaque(false);
            west.add(check);
            west.add(Box.createHorizontalStrut(12));
            west.add(icon);
            JPanel westWrap = new JPanel(new java.awt.GridBagLayout());
            westWrap.setOpaque(false);
            westWrap.add(west);
            add(westWrap, BorderLayout.WEST);

            JPanel text = new JPanel();
            text.setOpaque(false);
            text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
            JPanel line1 = flow(6);
            JLabel title = new JLabel(FileMetadata.stripFormatting(f.displayName()));
            title.setForeground(Theme.TEXT);
            Ui.style(title, "font: +2 bold");
            line1.add(title);
            if (f.version != null && !f.version.isBlank() && !f.version.equals(f.displayName())) line1.add(Theme.Badge.plain(f.version));
            if (f.loaders != null) for (String l : f.loaders) line1.add(Theme.Badge.plain(l));
            if (f.autoEnable) line1.add(Theme.Badge.green("Se activa solo"));
            if (f.onlyIfMissing) line1.add(new Theme.Badge("Solo si no existe", Theme.MUTED, Theme.BADGE, null, false));
            if (f.source == PackFile.Source.URL && f.url != null && !f.url.contains("modrinth.com")) {
                line1.add(new Theme.Badge(host(f.url), Theme.MUTED, Theme.BADGE, null, false));
            }

            JPanel line2 = flow(6);
            if (f.modId != null && !f.modId.isBlank()) line2.add(Theme.Badge.mono(f.modId));
            line2.add(Theme.label((f.modId != null && !f.modId.isBlank() ? "· " : "") + f.fileName() + "  ·  " + Ui.humanSize(f.size),
                    Theme.MUTED, null));

            text.add(line1);
            text.add(Box.createVerticalStrut(5));
            text.add(line2);
            String info = f.author != null && !f.author.isBlank()
                    ? (f.modrinthProject != null ? "Modrinth owner: " : "By ") + f.author : null;
            String desc = f.description == null ? null : f.description.replace('\n', ' ');
            if (info != null || desc != null) {
                text.add(Box.createVerticalStrut(4));
                JLabel l3 = Theme.label(info != null ? info : ellipsize(desc, 110), Theme.MUTED, null);
                if (info != null && desc != null) l3.setToolTipText("<html><div style='width:360px'>" + escape(desc) + "</div></html>");
                text.add(wrapLeft(l3));
            }
            if (f.projectUrl != null) {
                text.add(Box.createVerticalStrut(4));
                text.add(wrapLeft(Theme.link("Modrinth", f.projectUrl)));
            }
            for (Component c : text.getComponents()) ((JComponent) c).setAlignmentX(LEFT_ALIGNMENT);
            JPanel textWrap = new JPanel(new java.awt.GridBagLayout());
            textWrap.setOpaque(false);
            java.awt.GridBagConstraints gc = new java.awt.GridBagConstraints();
            gc.weightx = 1;
            gc.fill = java.awt.GridBagConstraints.HORIZONTAL;
            gc.anchor = java.awt.GridBagConstraints.WEST;
            textWrap.add(text, gc);
            add(textWrap, BorderLayout.CENTER);

            JPanel east = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
            east.setOpaque(false);
            String when = Theme.ago(f.addedAt);
            String who = f.addedBy == null ? "" : f.addedBy;
            if (!when.isEmpty() || !who.isEmpty()) {
                JLabel meta = Theme.label(when + (when.isEmpty() || who.isEmpty() ? "" : " · ") + who, new Color(0xCFCFD6), "font: -1");
                east.add(meta);
                east.add(Box.createHorizontalStrut(14));
            }
            JButton replace = Theme.iconButton(VIcon.Kind.REFRESH, "Reemplazar por otro archivo...");
            replace.addActionListener(e -> replaceFile(f));
            JButton edit = Theme.iconButton(VIcon.Kind.PENCIL, "Editar...");
            edit.addActionListener(e -> editFile(f));
            JButton del = Theme.iconButton(VIcon.Kind.TRASH, "Eliminar");
            del.addActionListener(e -> removeFiles(List.of(f)));
            east.add(replace);
            east.add(edit);
            east.add(del);
            JPanel eastWrap = new JPanel(new java.awt.GridBagLayout());
            eastWrap.setOpaque(false);
            eastWrap.add(east);
            add(eastWrap, BorderLayout.EAST);

            MouseAdapter hoverer = new MouseAdapter() {
                @Override public void mouseEntered(MouseEvent e) { hover = true; repaint(); }
                @Override public void mouseExited(MouseEvent e) {
                    java.awt.Point p = SwingUtilities.convertPoint(e.getComponent(), e.getPoint(), FileRow.this);
                    if (!FileRow.this.contains(p)) { hover = false; repaint(); }
                }
            };
            addMouseListener(hoverer);
        }

        @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
    }

    private static JPanel flow(int gap) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0)) {
            @Override public Component add(Component c) {
                if (getComponentCount() > 0) super.add(Box.createHorizontalStrut(gap));
                return super.add(c);
            }
        };
        p.setOpaque(false);
        return p;
    }

    private static JPanel wrapLeft(JComponent c) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        p.setOpaque(false);
        p.add(c);
        return p;
    }

    private static String ellipsize(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1).strip() + "…";
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static String host(String url) {
        try {
            return java.net.URI.create(url).getHost();
        } catch (RuntimeException e) {
            return "URL";
        }
    }

    // ================================================================== vista de árbol (configs, extra)

    private JComponent buildTreeView() {
        JPanel p = new JPanel(new BorderLayout(0, 14));
        p.setOpaque(false);
        p.setBorder(BorderFactory.createEmptyBorder(20, 32, 24, 32));

        JPanel top = new JPanel(new BorderLayout());
        top.setOpaque(false);
        treeNote.setForeground(Theme.MUTED);
        Ui.style(treeNote, "font: -1");
        top.add(treeNote, BorderLayout.WEST);
        JButton upload = Theme.primary("Subir archivo");
        Ui.style(upload, "margin: 6,14,6,14");
        upload.addActionListener(e -> {
            // El explorador de Windows elige archivos o carpetas, no las dos cosas a la vez.
            String folder = selectedFolder();
            JPopupMenu m = new JPopupMenu();
            JMenuItem files = new JMenuItem("Archivos...");
            files.addActionListener(ev -> uploadToTree(folder, false));
            JMenuItem dirs = new JMenuItem("Carpetas (con todo su contenido)...");
            dirs.addActionListener(ev -> uploadToTree(folder, true));
            m.add(files);
            m.add(dirs);
            m.show(upload, 0, upload.getHeight());
        });
        JPanel up = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        up.setOpaque(false);
        up.add(upload);
        top.add(up, BorderLayout.EAST);
        p.add(top, BorderLayout.NORTH);

        // Izquierda: búsqueda + árbol
        Ui.style(treeSearch, "background: #0E0E12; borderColor: #24242B; focusedBorderColor: #E6E6EA; arc: 10; margin: 7,8,7,8");
        treeSearch.putClientProperty("JTextField.placeholderText", "Buscar archivos...");
        treeSearch.putClientProperty(FlatClientProperties.TEXT_FIELD_SHOW_CLEAR_BUTTON, true);
        treeSearch.getDocument().addDocumentListener(onChange(this::rebuildTree));
        tree.setRootVisible(false);
        tree.setShowsRootHandles(true);
        tree.setOpaque(false);
        Ui.style(tree, "rowHeight: 38; selectionBackground: #1E1E24; selectionInactiveBackground: #17171C;"
                + "selectionForeground: #F5F5F7; selectionInactiveForeground: #F5F5F7; showCellFocusIndicator: false");
        tree.setCellRenderer(new FileTreeRenderer());
        tree.addTreeSelectionListener(e -> onTreeSelect());
        tree.addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) { popup(e); }
            @Override public void mouseReleased(MouseEvent e) { popup(e); }
            private void popup(MouseEvent e) {
                if (!e.isPopupTrigger()) return;
                TreePath path = tree.getPathForLocation(e.getX(), e.getY());
                if (path == null) return;
                tree.setSelectionPath(path);
                treeMenu((DefaultMutableTreeNode) path.getLastPathComponent()).show(tree, e.getX(), e.getY());
            }
        });
        JScrollPane treeScroll = new JScrollPane(tree);
        treeScroll.setBorder(null);
        treeScroll.setOpaque(false);
        Theme.clear(treeScroll);
        Theme.Card treeCard = new Theme.Card(new BorderLayout(), 14);
        treeCard.setBorder(BorderFactory.createEmptyBorder(6, 4, 6, 4));
        treeCard.add(treeScroll, BorderLayout.CENTER);
        JPanel left = new JPanel(new BorderLayout(0, 10));
        left.setOpaque(false);
        left.setPreferredSize(new Dimension(300, 100));
        left.add(treeSearch, BorderLayout.NORTH);
        left.add(treeCard, BorderLayout.CENTER);

        // Derecha: visor / editor
        Theme.Card viewerCard = new Theme.Card(new BorderLayout(), 14);
        viewerCard.setBorder(BorderFactory.createEmptyBorder(16, 18, 16, 18));
        viewer.setOpaque(false);
        viewerCard.add(viewer, BorderLayout.CENTER);
        editor.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        editor.setTabSize(4);
        editor.setBackground(new java.awt.Color(0x08080A));
        editor.setForeground(new java.awt.Color(0xE4E4E9));
        editor.setSelectionColor(new java.awt.Color(0x2E2E36));
        editor.setCaretColor(Theme.TEXT);
        editor.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
        editor.getDocument().addDocumentListener(onChange(() -> {
            if (editing != null && !editorDirty) {
                editorDirty = true;
                updateViewerButtons();
            }
        }));

        JPanel center = new JPanel(new BorderLayout(16, 0));
        center.setOpaque(false);
        center.add(left, BorderLayout.WEST);
        center.add(viewerCard, BorderLayout.CENTER);
        p.add(center, BorderLayout.CENTER);
        return p;
    }

    private List<PackFile> treeFiles() {
        List<PackFile> out = new ArrayList<>();
        for (PackFile f : snapshot()) if (f.category() == tab) out.add(f);
        return out;
    }

    /** Ruta mostrada en el árbol (sin "config/" en la pestaña Configs). */
    private String treePath(PackFile f) {
        return tab == Category.CONFIGS ? f.path.substring("config/".length()) : f.path;
    }

    private String basePrefix() { return tab == Category.CONFIGS ? "config/" : ""; }

    private void rebuildTree() {
        if (inst == null || tab.isList()) return;
        String q = treeSearch.getText().trim().toLowerCase(Locale.ROOT);
        Set<String> expanded = new HashSet<>();
        for (int i = 0; i < tree.getRowCount(); i++) {
            TreePath p = tree.getPathForRow(i);
            if (tree.isExpanded(p)) expanded.add(nodePath(p));
        }
        String selectedPath = editing != null ? editing.path : null;

        DefaultMutableTreeNode root = new DefaultMutableTreeNode(new Node("", "", null));
        Map<String, DefaultMutableTreeNode> dirs = new TreeMap<>();
        List<PackFile> files = treeFiles();
        files.sort(Comparator.comparing(f -> f.path.toLowerCase(Locale.ROOT)));
        for (PackFile f : files) {
            String rel = treePath(f);
            if (!q.isEmpty() && !rel.toLowerCase(Locale.ROOT).contains(q)) continue;
            String[] parts = rel.split("/");
            DefaultMutableTreeNode parent = root;
            StringBuilder acc = new StringBuilder();
            for (int i = 0; i < parts.length - 1; i++) {
                acc.append(parts[i]).append('/');
                String key = acc.toString();
                DefaultMutableTreeNode dir = dirs.get(key);
                if (dir == null) {
                    dir = new DefaultMutableTreeNode(new Node(parts[i], basePrefix() + key, null));
                    dirs.put(key, dir);
                    parent.add(dir);
                }
                parent = dir;
            }
            parent.add(new DefaultMutableTreeNode(new Node(parts[parts.length - 1], f.path, f), false));
        }
        sortNode(root);
        tree.setModel(new DefaultTreeModel(root));
        for (int i = 0; i < tree.getRowCount(); i++) {
            TreePath p = tree.getPathForRow(i);
            if (!q.isEmpty() || expanded.contains(nodePath(p))) tree.expandRow(i);
        }
        if (selectedPath != null) {
            for (int i = 0; i < tree.getRowCount(); i++) {
                Node n = (Node) ((DefaultMutableTreeNode) tree.getPathForRow(i).getLastPathComponent()).getUserObject();
                if (n.file != null && n.path.equals(selectedPath)) {
                    tree.setSelectionRow(i);
                    break;
                }
            }
        }
        if (files.isEmpty()) {
            showViewerMessage("Aún no hay archivos aquí. Usa «Subir archivo» para agregarlos"
                    + (tab == Category.CONFIGS ? " a config/." : " a la carpeta raíz de la instancia."));
        } else if (editing == null) {
            showViewerMessage("Elige un archivo a la izquierda para verlo o editarlo.");
        }
        treeNote.setText(tab == Category.EXTRA
                ? "Estos archivos van directo a la carpeta raíz de la instancia, no dentro de config/. Úsalo para cosas como options.txt o servers.dat."
                : "Archivos dentro de config/ de la instancia.");
    }

    private static void sortNode(DefaultMutableTreeNode n) {
        List<DefaultMutableTreeNode> kids = new ArrayList<>();
        for (int i = 0; i < n.getChildCount(); i++) kids.add((DefaultMutableTreeNode) n.getChildAt(i));
        kids.sort(Comparator.comparing((DefaultMutableTreeNode k) -> ((Node) k.getUserObject()).file != null)
                .thenComparing(k -> ((Node) k.getUserObject()).name.toLowerCase(Locale.ROOT)));
        n.removeAllChildren();
        for (DefaultMutableTreeNode k : kids) {
            n.add(k);
            sortNode(k);
        }
    }

    private static String nodePath(TreePath p) {
        return ((Node) ((DefaultMutableTreeNode) p.getLastPathComponent()).getUserObject()).path;
    }

    private record Node(String name, String path, PackFile file) {
        @Override public String toString() { return name; }
    }

    private static final class FileTreeRenderer extends DefaultTreeCellRenderer {
        private boolean last;

        FileTreeRenderer() {
            setBackgroundNonSelectionColor(null);
            setBorderSelectionColor(null);
        }

        @Override
        public Component getTreeCellRendererComponent(JTree tree, Object value, boolean sel, boolean expanded,
                                                      boolean leaf, int row, boolean hasFocus) {
            super.getTreeCellRendererComponent(tree, value, sel, expanded, leaf, row, false);
            Node n = (Node) ((DefaultMutableTreeNode) value).getUserObject();
            boolean dir = n.file() == null;
            setIcon(new VIcon(dir ? VIcon.Kind.FOLDER : VIcon.Kind.FILE, 15, dir ? new Color(0xB8B8C0) : Theme.DIM));
            setIconTextGap(9);
            setText(n.name());
            setForeground(dir || sel ? Theme.TEXT : new Color(0xCFCFD6));
            setFont(tree.getFont().deriveFont(dir ? Font.BOLD : Font.PLAIN));
            setBorder(BorderFactory.createEmptyBorder(0, 4, 0, 4));
            last = row == tree.getRowCount() - 1;
            return this;
        }
    }

    private String selectedFolder() {
        TreePath p = tree.getSelectionPath();
        if (p == null) return basePrefix();
        Node n = (Node) ((DefaultMutableTreeNode) p.getLastPathComponent()).getUserObject();
        if (n.file() == null) return n.path();
        int slash = n.path().lastIndexOf('/');
        return slash < 0 ? "" : n.path().substring(0, slash + 1);
    }

    private JPopupMenu treeMenu(DefaultMutableTreeNode node) {
        Node n = (Node) node.getUserObject();
        JPopupMenu m = new JPopupMenu();
        if (n.file() == null) {
            JMenuItem up = new JMenuItem("Subir archivos aquí...");
            up.addActionListener(e -> uploadToTree(n.path(), false));
            m.add(up);
            JMenuItem upDirs = new JMenuItem("Subir carpetas aquí...");
            upDirs.addActionListener(e -> uploadToTree(n.path(), true));
            m.add(upDirs);
            JMenuItem del = new JMenuItem("Eliminar carpeta");
            del.addActionListener(e -> {
                List<PackFile> inside = new ArrayList<>();
                for (PackFile f : snapshot()) if (f.path.startsWith(n.path())) inside.add(f);
                removeFiles(inside);
            });
            m.add(del);
        } else {
            JMenuItem replace = new JMenuItem("Reemplazar...");
            replace.addActionListener(e -> replaceFile(n.file()));
            JMenuItem edit = new JMenuItem("Renombrar / opciones...");
            edit.addActionListener(e -> editFile(n.file()));
            JMenuItem del = new JMenuItem("Eliminar");
            del.addActionListener(e -> removeFiles(List.of(n.file())));
            m.add(replace);
            m.add(edit);
            m.add(del);
        }
        return m;
    }

    private void onTreeSelect() {
        TreePath p = tree.getSelectionPath();
        if (p == null) return;
        Node n = (Node) ((DefaultMutableTreeNode) p.getLastPathComponent()).getUserObject();
        if (n.file() == null || n.file() == editing) return;
        if (!confirmDiscardEditor()) {
            SwingUtilities.invokeLater(this::rebuildTree);
            return;
        }
        openInViewer(n.file());
    }

    private boolean confirmDiscardEditor() {
        if (!editorDirty || editing == null) return true;
        int r = JOptionPane.showConfirmDialog(this, "Hay cambios sin guardar en " + editing.fileName() + ". ¿Descartarlos?",
                "Cambios sin guardar", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (r != JOptionPane.YES_OPTION) return false;
        editorDirty = false;
        return true;
    }

    private void showViewerMessage(String text) {
        editing = null;
        editorDirty = false;
        viewer.removeAll();
        JLabel l = Theme.label(text, Theme.MUTED, null);
        l.setVerticalAlignment(SwingConstants.TOP);
        viewer.add(l, BorderLayout.NORTH);
        viewer.revalidate();
        viewer.repaint();
    }

    private JButton saveEditorBtn;

    private void openInViewer(PackFile f) {
        editing = f;
        editorDirty = false;
        viewer.removeAll();
        JPanel head = new JPanel(new BorderLayout(10, 0));
        head.setOpaque(false);
        JPanel names = new JPanel();
        names.setOpaque(false);
        names.setLayout(new BoxLayout(names, BoxLayout.Y_AXIS));
        JLabel name = Theme.label(f.fileName(), Theme.TEXT, "font: +2 bold");
        JLabel path = Theme.label(f.path + "  ·  " + Ui.humanSize(f.size) + (f.addedAt > 0 ? "  ·  " + Theme.ago(f.addedAt) : "")
                + (f.addedBy != null ? " · " + f.addedBy : ""), Theme.MUTED, "font: -1");
        names.add(name);
        names.add(Box.createVerticalStrut(2));
        names.add(path);
        head.add(names, BorderLayout.CENTER);
        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        btns.setOpaque(false);
        saveEditorBtn = Theme.primary("Guardar");
        Ui.style(saveEditorBtn, "margin: 6,14,6,14");
        saveEditorBtn.setEnabled(false);
        saveEditorBtn.addActionListener(e -> saveEditor());
        JButton replace = Theme.iconButton(VIcon.Kind.REFRESH, "Reemplazar por otro archivo...");
        replace.addActionListener(e -> replaceFile(f));
        JButton edit = Theme.iconButton(VIcon.Kind.PENCIL, "Renombrar / opciones...");
        edit.addActionListener(e -> editFile(f));
        JButton del = Theme.iconButton(VIcon.Kind.TRASH, "Eliminar");
        del.addActionListener(e -> removeFiles(List.of(f)));
        btns.add(saveEditorBtn);
        btns.add(replace);
        btns.add(edit);
        btns.add(del);
        head.add(btns, BorderLayout.EAST);
        head.setBorder(BorderFactory.createEmptyBorder(0, 0, 12, 0));
        viewer.add(head, BorderLayout.NORTH);

        JLabel loading = Theme.label("Cargando...", Theme.MUTED, null);
        loading.setVerticalAlignment(SwingConstants.TOP);
        viewer.add(loading, BorderLayout.CENTER);
        viewer.revalidate();
        viewer.repaint();

        PackFile target = f;
        Thread t = new Thread(() -> {
            String content = null;
            String problem = null;
            try {
                Path local = localCopy(target);
                if (!isTextName(target.fileName()) || Files.size(local) > 2_000_000) {
                    problem = "Archivo binario o muy grande (" + Ui.humanSize(Files.size(local)) + "). No se puede editar aquí, "
                            + "pero puedes reemplazarlo.";
                } else {
                    content = decode(Files.readAllBytes(local));
                    if (content == null) problem = "El archivo no es texto UTF-8. No se puede editar aquí.";
                }
            } catch (IOException e) {
                problem = "No se pudo leer el archivo: " + e.getMessage();
            }
            String text = content, msg = problem;
            SwingUtilities.invokeLater(() -> {
                if (editing != target) return;
                viewer.remove(loading);
                if (text != null) {
                    editor.setText(text);
                    editor.setCaretPosition(0);
                    editorDirty = false;
                    JScrollPane sp = new JScrollPane(editor);
                    sp.setBorder(BorderFactory.createLineBorder(Theme.BORDER));
                    viewer.add(sp, BorderLayout.CENTER);
                } else {
                    JLabel l = Theme.label("<html><div style='width:420px'>" + escape(msg) + "</div></html>", Theme.MUTED, null);
                    l.setVerticalAlignment(SwingConstants.TOP);
                    viewer.add(l, BorderLayout.CENTER);
                }
                updateViewerButtons();
                viewer.revalidate();
                viewer.repaint();
            });
        }, "read-file");
        t.setDaemon(true);
        t.start();
    }

    private void updateViewerButtons() {
        if (saveEditorBtn != null) saveEditorBtn.setEnabled(editorDirty);
    }

    private static boolean isTextName(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.equals("options.txt") || n.endsWith(".nbt.txt")) return true;
        int dot = n.lastIndexOf('.');
        return dot >= 0 && TEXT_EXT.contains(n.substring(dot + 1));
    }

    private static String decode(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            return null;
        }
    }

    /** El archivo en disco: el almacenamiento de la instancia o una copia descargada. */
    private Path localCopy(PackFile f) throws IOException {
        if (f.pendingSource != null) return f.pendingSource;
        if (f.source == PackFile.Source.LOCAL) return repo.localFile(inst, f);
        Path p = AppPaths.cache().resolve("files").resolve(f.sha1 != null ? f.sha1.toLowerCase() : Hashing.sha1(f.url));
        if (!Hashing.matches(p, f.sha1) || !Files.isRegularFile(p)) Http.download(f.url, p, f.sha1, f.size);
        return p;
    }

    private void saveEditor() {
        PackFile f = editing;
        if (f == null) return;
        String text = editor.getText();
        run("Guardando " + f.fileName() + "...", true, () -> {
            Files.createDirectories(AppPaths.cache());
            Path tmp = Files.createTempFile(AppPaths.cache(), "edit", ".tmp");
            Files.writeString(tmp, text, StandardCharsets.UTF_8);
            f.source = PackFile.Source.LOCAL;
            f.url = null;
            f.pendingSource = tmp;
            f.sha1 = Hashing.sha1(tmp);
            f.size = Files.size(tmp);
            f.addedAt = System.currentTimeMillis();
            f.addedBy = user();
            return true;
        });
        editorDirty = false;
        updateViewerButtons();
    }

    // ================================================================== acciones con archivos

    private void uploadToList() {
        addLocal(List.of(), tab.folder + "/");
    }

    private void uploadToTree(String folder, boolean folders) {
        addLocal(List.of(), folder);
    }

    /** Archivos por tanda: cada tanda es un guardado (un commit en GitHub) y la página se actualiza tras cada una. */
    private static final int BATCH_FILES = 5;
    private static final long BATCH_BYTES = 20L * 1024 * 1024;

    /**
     * Abre «Subir archivos» para la carpeta indicada ("mods/", "config/x/"...), con {@code chosen} (archivos o
     * carpetas soltados) ya en la cola. Allí se revisan nombres, versiones y duplicados; al pulsar Subir se guardan.
     */
    private void addLocal(List<File> chosen, String folder) {
        if (inst == null || !repo.isEditable()) return;
        Category c = Category.of(folder + "x");
        boolean listTab = c.isList() && folder.equalsIgnoreCase(c.folder + "/");
        FilePicker.Filter filter = !listTab ? null : c == Category.MODS
                ? new FilePicker.Filter("Mods (.jar)", "jar")
                : new FilePicker.Filter("Packs (.zip)", "zip");
        long max = repo instanceof mclauncher.db.VaultRepository ? mclauncher.vault.Vault.MAX_FILE : Long.MAX_VALUE;
        UploadDialog.Result r = UploadDialog.show(SwingUtilities.getWindowAncestor(this), snapshot(), folder, listTab, max,
                this::localEntry, filter, chosen);
        if (r != null && !r.add().isEmpty()) upload(r);
    }

    /**
     * Sube lo elegido en «Subir archivos». Por tandas: la barra cuenta archivo a archivo (0/N) y la lista se actualiza
     * tras cada tanda. Los que «actualizan» otro lo reemplazan en la misma tanda. Solo la última tanda sube la versión
     * del pack, para que a los jugadores no les salga «Actualizar» a medias.
     */
    private void upload(UploadDialog.Result r) {
        Instance target = inst;
        if (target == null) return;
        working.incrementAndGet();
        io.submit(() -> {
            int[] done = {0};
            int total = 0;
            boolean bumped = false, savedAny = false;
            try {
                List<PackFile> added = r.add();
                total = added.size();

                List<List<PackFile>> batches = new ArrayList<>();
                List<PackFile> cur = new ArrayList<>();
                long bytes = 0;
                for (PackFile f : added) {
                    if (!cur.isEmpty() && (cur.size() >= BATCH_FILES || bytes + f.size > BATCH_BYTES)) {
                        batches.add(cur);
                        cur = new ArrayList<>();
                        bytes = 0;
                    }
                    cur.add(f);
                    bytes += f.size;
                }
                batches.add(cur);

                int all = total;
                showProgress("Subiendo", 0, all);
                for (int b = 0; b < batches.size(); b++) {
                    List<PackFile> batch = batches.get(b);
                    boolean last = b == batches.size() - 1;
                    List<PackFile> before;
                    synchronized (target) {
                        before = new ArrayList<>(target.files);
                    }
                    synchronized (target) {
                        // «Actualizar»: el nuevo ocupa el sitio del que ya estaba (otra versión o idéntico).
                        for (PackFile nf : batch) {
                            PackFile old = r.replaces().get(nf);
                            if (old != null) target.files.removeIf(o -> o == old || o.path.equalsIgnoreCase(old.path));
                        }
                    }
                    putAll(target, batch);
                    if (last) {
                        target.packVersion++;
                        bumped = true;
                    }
                    java.util.concurrent.atomic.AtomicInteger n = new java.util.concurrent.atomic.AtomicInteger(done[0]);
                    try {
                        repo.save(target, f -> showProgress("Subiendo", Math.min(n.incrementAndGet(), all), all));
                    } catch (Exception e) {
                        synchronized (target) {
                            target.files.clear();
                            target.files.addAll(before);
                        }
                        if (last) {
                            target.packVersion--;
                            bumped = false;
                        }
                        throw e;
                    }
                    savedAny = true;
                    done[0] += batch.size();
                    showProgress("Subiendo", done[0], all);
                    SwingUtilities.invokeLater(() -> {
                        if (target == inst) refreshAll();
                        onChanged.run();
                    });
                }
                SwingUtilities.invokeLater(() -> {
                    setStatus(all == 1 ? "Archivo subido ✓" : all + " archivos subidos ✓");
                    hideProgressLater();
                });
            } catch (Exception e) {
                // Lo ya subido se queda; que a los jugadores les llegue como actualización.
                if (savedAny && !bumped) {
                    try {
                        target.packVersion++;
                        repo.save(target);
                    } catch (Exception ignored) {
                        target.packVersion--;
                    }
                }
                int ok = done[0], all = total;
                SwingUtilities.invokeLater(() -> {
                    uploadBar.setVisible(false);
                    setStatus(" ");
                    if (target == inst) refreshAll();
                    if (ok > 0) onChanged.run();
                    Ui.error(this, all > 1 ? "Se subieron " + ok + " de " + all + " archivos" : "No se pudo subir el archivo", e);
                });
            } finally {
                working.decrementAndGet();
            }
        });
    }

    private void showProgress(String what, int done, int total) {
        SwingUtilities.invokeLater(() -> {
            uploadBar.setIndeterminate(false);
            uploadBar.setMaximum(Math.max(1, total));
            uploadBar.setValue(done);
            uploadBar.setString(what + " " + done + "/" + total);
            uploadBar.setVisible(true);
            setStatus(" ");
            uploadBar.getParent().revalidate();
        });
    }

    private void hideProgressLater() {
        javax.swing.Timer t = new javax.swing.Timer(2500, e -> {
            if (working.get() == 0) uploadBar.setVisible(false);
        });
        t.setRepeats(false);
        t.start();
    }

    /** Agrega o reemplaza (misma ruta) archivos de esa instancia. Se llama en el hilo de E/S. */
    private static void putAll(Instance target, List<PackFile> files) {
        synchronized (target) {
            for (PackFile f : files) {
                target.files.removeIf(o -> o.path.equalsIgnoreCase(f.path));
                target.files.add(f);
            }
        }
    }

    private PackFile localEntry(Path src, String dest) throws IOException {
        String norm = PackFile.normalizePath(dest);
        if (norm == null) throw new IOException("Ruta no válida: " + dest);
        PackFile f = new PackFile();
        f.source = PackFile.Source.LOCAL;
        f.path = norm;
        f.pendingSource = src;
        f.sha1 = Hashing.sha1(src);
        f.size = Files.size(src);
        f.addedAt = System.currentTimeMillis();
        f.addedBy = user();
        return f;
    }

    /** Agrega o reemplaza (misma ruta) archivos de la instancia. Se llama en el hilo de E/S. */
    private void putAll(List<PackFile> files) {
        synchronized (inst) {
            for (PackFile f : files) {
                inst.files.removeIf(o -> o.path.equalsIgnoreCase(f.path));
                inst.files.add(f);
            }
        }
    }

    void addFromModrinth(List<PackFile> files) {
        run("Agregando desde Modrinth...", true, () -> {
            for (PackFile f : files) {
                if (f.addedAt == 0) f.addedAt = System.currentTimeMillis();
                f.addedBy = user();
                // Si ya estaba el mismo proyecto con otro nombre de archivo, se reemplaza.
                if (f.modrinthProject != null) {
                    synchronized (inst) {
                        inst.files.removeIf(o -> f.modrinthProject.equals(o.modrinthProject) && o.category() == f.category());
                    }
                }
            }
            putAll(files);
            return true;
        });
    }

    private void removeFiles(List<PackFile> files) {
        if (files.isEmpty()) return;
        String what = files.size() == 1 ? "«" + FileMetadata.stripFormatting(files.get(0).displayName()) + "»"
                : files.size() + " archivos";
        int r = JOptionPane.showConfirmDialog(this, "¿Quitar " + what + " de la instancia?\n\n"
                        + "A los jugadores se les retirará en la próxima actualización (se guarda una copia en su .launcher/backup).",
                "Eliminar", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (r != JOptionPane.YES_OPTION) return;
        Set<PackFile> gone = new HashSet<>(files);
        if (editing != null && gone.contains(editing)) {
            editorDirty = false;
            editing = null;
        }
        selected.removeAll(gone);
        run("Eliminando...", true, () -> {
            synchronized (inst) {
                inst.files.removeIf(gone::contains);
            }
            return true;
        });
    }

    private void replaceFile(PackFile f) {
        String ext = f.fileName().contains(".") ? f.fileName().substring(f.fileName().lastIndexOf('.') + 1) : "";
        Path src = FilePicker.file(this, "Reemplazar " + f.fileName(), null,
                ext.isEmpty() ? null : new FilePicker.Filter("Archivos ." + ext, ext));
        if (src == null) return;
        boolean keepName = !f.category().isList();
        String folder = f.path.contains("/") ? f.path.substring(0, f.path.lastIndexOf('/') + 1) : "";
        run("Reemplazando " + f.fileName() + "...", true, () -> {
            PackFile n = localEntry(src, folder + (keepName ? f.fileName() : src.getFileName().toString()));
            n.onlyIfMissing = f.onlyIfMissing;
            n.autoEnable = f.autoEnable;
            if (n.category().isList()) {
                FileMetadata.read(n, src);
                try {
                    Modrinth.identify(List.of(n));
                } catch (IOException ignored) {
                    // sin conexión
                }
                n.metaChecked = true;
            }
            synchronized (inst) {
                inst.files.remove(f);
            }
            putAll(List.of(n));
            if (editing == f) SwingUtilities.invokeLater(() -> openInViewer(n));
            return true;
        });
    }

    private void editFile(PackFile f) {
        JTextField name = new JTextField(f.path, 34);
        JCheckBox onlyMissing = new JCheckBox("No sobrescribir si el jugador ya tiene este archivo", f.onlyIfMissing);
        JCheckBox auto = new JCheckBox(f.category() == Category.SHADERS
                ? "Activar este shader al instalar (Iris)" : "Activar este resource pack al instalar", f.autoEnable);
        List<Object> fields = new ArrayList<>(List.of("Ruta dentro de la instancia", name, " ", onlyMissing));
        if (f.category() == Category.RESOURCEPACKS || f.category() == Category.SHADERS) fields.add(auto);
        if (f.source == PackFile.Source.URL) fields.add(Theme.label("Se descarga de: " + f.url, Theme.MUTED, "font: -1"));
        int r = JOptionPane.showConfirmDialog(this, fields.toArray(), "Editar " + f.fileName(),
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (r != JOptionPane.OK_OPTION) return;
        String norm = PackFile.normalizePath(name.getText());
        if (norm == null) {
            Ui.error(this, "Ruta", "La ruta no es válida.");
            return;
        }
        run("Guardando...", true, () -> {
            synchronized (inst) {
                if (!norm.equalsIgnoreCase(f.path)) inst.files.removeIf(o -> o != f && o.path.equalsIgnoreCase(norm));
                if (f.source == PackFile.Source.LOCAL && f.pendingSource == null && !norm.equals(f.path)) {
                    // El almacenamiento guarda el archivo con su ruta: se copia con el nombre nuevo al guardar.
                    f.pendingSource = repo.localFile(inst, f);
                    Path tmp = Files.createTempFile(Files.createDirectories(AppPaths.cache()), "move", ".tmp");
                    Files.copy(f.pendingSource, tmp, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    f.pendingSource = tmp;
                }
                f.path = norm;
                f.onlyIfMissing = onlyMissing.isSelected();
                f.autoEnable = auto.isSelected();
            }
            return true;
        });
    }

    // ================================================================== Modrinth, actualizaciones, copiar

    private void openModrinth() {
        if (inst == null) return;
        new ModrinthSearchDialog(SwingUtilities.getWindowAncestor(this), inst,
                tab.isList() ? tab : Category.MODS, this::addFromModrinth).setVisible(true);
    }

    private void findUpdates() {
        if (inst == null) return;
        List<PackFile> files = snapshot();
        setStatus("Buscando actualizaciones en Modrinth...");
        updatesBtn.setEnabled(false);
        Thread t = new Thread(() -> {
            try {
                List<Modrinth.Update> ups = Modrinth.updates(files, inst.mcVersion, inst.loader);
                SwingUtilities.invokeLater(() -> {
                    setStatus(" ");
                    updatesBtn.setEnabled(true);
                    if (ups.isEmpty()) {
                        JOptionPane.showMessageDialog(this, "Todo está al día: no hay versiones más nuevas en Modrinth para Minecraft "
                                + inst.mcVersion + ".", "Buscar actualizaciones", JOptionPane.INFORMATION_MESSAGE);
                        return;
                    }
                    List<Modrinth.Update> chosen = UpdatesDialog.choose(SwingUtilities.getWindowAncestor(this), ups);
                    if (chosen.isEmpty()) return;
                    run("Actualizando " + chosen.size() + " archivos...", true, () -> {
                        synchronized (inst) {
                            for (Modrinth.Update u : chosen) {
                                int i = inst.files.indexOf(u.current());
                                if (i < 0) continue;
                                u.replacement().addedBy = user();
                                inst.files.set(i, u.replacement());
                            }
                        }
                        return true;
                    });
                });
            } catch (IOException e) {
                SwingUtilities.invokeLater(() -> {
                    setStatus(" ");
                    updatesBtn.setEnabled(true);
                    Ui.error(this, "Buscar actualizaciones", e);
                });
            }
        }, "updates");
        t.setDaemon(true);
        t.start();
    }

    private void copyFromOther() {
        if (inst == null) return;
        List<Instance> others = new ArrayList<>();
        try {
            for (Instance i : repo.list()) if (!i.id.equals(inst.id)) others.add(i);
        } catch (IOException e) {
            Ui.error(this, "Copiar de otra instancia", e);
            return;
        }
        if (others.isEmpty()) {
            JOptionPane.showMessageDialog(this, "No hay otras instancias.", "Copiar de otra instancia", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        CopyFilesDialog.Result res = CopyFilesDialog.choose(SwingUtilities.getWindowAncestor(this), others, tab);
        if (res == null || res.files().isEmpty()) return;
        cloneFiles(inst, res.from(), res.files());
    }

    /**
     * Clona archivos de otra instancia con la barra 0/N. En el repositorio cada contenido se guarda una sola vez, así
     * que basta con apuntar al mismo: no se descarga ni se vuelve a subir nada. Si algo falla, todo queda como estaba.
     */
    private void cloneFiles(Instance target, Instance from, List<PackFile> files) {
        int all = files.size();
        working.incrementAndGet();
        showProgress("Clonando", 0, all);
        io.submit(() -> {
            List<PackFile> before;
            synchronized (target) {
                before = new ArrayList<>(target.files);
            }
            int version = target.packVersion;
            try {
                List<PackFile> copies = new ArrayList<>();
                int ready = 0;
                for (PackFile f : files) {
                    PackFile c = f.copy();
                    if (c.source == PackFile.Source.LOCAL && !(repo.sharesFiles() && c.localFile != null)) {
                        c.pendingSource = repo.localFile(from, f);
                        c.localFile = null;
                    } else {
                        ready++;
                    }
                    c.addedAt = System.currentTimeMillis();
                    c.addedBy = user();
                    copies.add(c);
                }
                putAll(target, copies);
                target.packVersion++;
                java.util.concurrent.atomic.AtomicInteger n = new java.util.concurrent.atomic.AtomicInteger();
                if (ready == all) SwingUtilities.invokeLater(() -> uploadBar.setIndeterminate(true)); // un solo guardado
                repo.save(target, f -> showProgress("Clonando", Math.min(n.incrementAndGet(), all), all));
                showProgress("Clonando", all, all);
                SwingUtilities.invokeLater(() -> {
                    setStatus(all == 1 ? "Archivo clonado ✓" : all + " archivos clonados ✓");
                    if (target == inst) refreshAll();
                    onChanged.run();
                    hideProgressLater();
                });
            } catch (Exception e) {
                synchronized (target) {
                    target.files.clear();
                    target.files.addAll(before);
                }
                target.packVersion = version;
                SwingUtilities.invokeLater(() -> {
                    uploadBar.setIndeterminate(false);
                    uploadBar.setVisible(false);
                    setStatus(" ");
                    if (target == inst) refreshAll();
                    Ui.error(this, "No se pudo clonar", e);
                });
            } finally {
                working.decrementAndGet();
            }
        });
    }

    // ================================================================== guardar y refrescar

    private interface Mutation {
        /** @return true si hay que guardar */
        boolean apply() throws Exception;
    }

    /**
     * Ejecuta un cambio en el hilo de E/S y guarda la instancia.
     * @param bump true si cambian los archivos (a los jugadores les aparecerá «Actualizar»)
     */
    private void run(String label, boolean bump, Mutation m) {
        Instance target = inst;
        setStatus(label);
        working.incrementAndGet();
        io.submit(() -> {
            try {
                // Solo este hilo modifica la instancia; las lecturas de la interfaz usan snapshot().
                boolean save = m.apply();
                if (save) {
                    if (bump) target.packVersion++;
                    repo.save(target);
                }
                SwingUtilities.invokeLater(() -> {
                    setStatus(save ? "Guardado ✓" : " ");
                    if (target == inst) refreshAll();
                    if (save) onChanged.run();
                });
            } catch (Exception e) {
                SwingUtilities.invokeLater(() -> {
                    setStatus(" ");
                    if (target == inst) refreshAll();
                    Ui.error(this, "No se pudo guardar", e);
                });
            } finally {
                working.decrementAndGet();
            }
        });
    }

    // ================================================================== arrastrar archivos desde el explorador

    private void installDrop() {
        javax.swing.TransferHandler th = new javax.swing.TransferHandler() {
            @Override public boolean canImport(TransferSupport s) {
                if (inst == null || !repo.isEditable() || !s.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor)) {
                    setDrop(null);
                    return false;
                }
                if (s.isDrop() && (s.getSourceDropActions() & COPY) != 0) s.setDropAction(COPY);
                setDrop(dropFolder(s));
                return true;
            }

            @Override public boolean importData(TransferSupport s) {
                if (!canImport(s)) return false;
                String folder = dropFolder(s);
                setDrop(null);
                try {
                    @SuppressWarnings("unchecked")
                    List<File> files = (List<File>) s.getTransferable().getTransferData(java.awt.datatransfer.DataFlavor.javaFileListFlavor);
                    List<File> copy = new ArrayList<>(files);
                    SwingUtilities.invokeLater(() -> addLocal(copy, folder));
                    return true;
                } catch (Exception e) {
                    return false;
                }
            }
        };
        for (JComponent c : new JComponent[]{this, tree}) {
            c.setTransferHandler(th);
            try {
                c.getDropTarget().addDropTargetListener(new java.awt.dnd.DropTargetAdapter() {
                    @Override public void dragExit(java.awt.dnd.DropTargetEvent e) { setDrop(null); }
                    @Override public void drop(java.awt.dnd.DropTargetDropEvent e) { setDrop(null); }
                });
            } catch (java.util.TooManyListenersException | RuntimeException ignored) {
                // sin aviso visual al salir; soltar sigue funcionando
            }
        }
    }

    /** Carpeta de la instancia donde va lo soltado: la de la pestaña, o la carpeta del árbol sobre la que se suelta. */
    private String dropFolder(javax.swing.TransferHandler.TransferSupport s) {
        if (tab.isList()) return tab.folder + "/";
        if (s.isDrop() && s.getComponent() == tree) {
            TreePath p = tree.getPathForLocation(s.getDropLocation().getDropPoint().x, s.getDropLocation().getDropPoint().y);
            if (p != null) {
                Node n = (Node) ((DefaultMutableTreeNode) p.getLastPathComponent()).getUserObject();
                if (n.file() == null) return n.path();
                int slash = n.path().lastIndexOf('/');
                return slash < 0 ? "" : n.path().substring(0, slash + 1);
            }
        }
        return basePrefix();
    }

    private void setDrop(String where) {
        if (java.util.Objects.equals(where, dropWhere)) return;
        dropWhere = where;
        repaint();
    }

    @Override protected void paintChildren(Graphics g) {
        super.paintChildren(g);
        String where = dropWhere;
        if (where == null) return;
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING, java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        int m = 14;
        g2.setColor(new Color(0, 0, 0, 170));
        g2.fillRoundRect(m, m, getWidth() - 2 * m, getHeight() - 2 * m, 22, 22);
        g2.setColor(new Color(0xE6E6EA));
        g2.setStroke(new java.awt.BasicStroke(2f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND, 1f, new float[]{10f, 8f}, 0f));
        g2.drawRoundRect(m, m, getWidth() - 2 * m - 1, getHeight() - 2 * m - 1, 22, 22);
        String title = "Suelta para subir";
        String sub = "a " + (where.isEmpty() ? "la carpeta raíz de la instancia" : where);
        Font big = getFont().deriveFont(Font.BOLD, getFont().getSize2D() + 10f);
        Font small = getFont().deriveFont(getFont().getSize2D() + 1f);
        java.awt.FontMetrics fb = g2.getFontMetrics(big), fs = g2.getFontMetrics(small);
        int cy = getHeight() / 2;
        g2.setFont(big);
        g2.setColor(new Color(0xF5F5F7));
        g2.drawString(title, (getWidth() - fb.stringWidth(title)) / 2, cy);
        g2.setFont(small);
        g2.setColor(new Color(0x9A9AA3));
        g2.drawString(sub, (getWidth() - fs.stringWidth(sub)) / 2, cy + fs.getHeight() + 4);
        g2.dispose();
    }

    /**
     * La instancia cambió en GitHub (otro administrador u otro PC): se muestra la nueva versión. No se hace mientras
     * aquí hay algo guardándose o un archivo con cambios sin guardar en el editor.
     */
    void externalUpdate(Instance fresh) {
        if (inst == null || fresh == null || !fresh.id.equals(inst.id) || working.get() > 0 || editorDirty) return;
        if (fresh.updatedAt == inst.updatedAt && fresh.packVersion == inst.packVersion) return;
        Instance copy = mclauncher.util.Json.GSON.fromJson(mclauncher.util.Json.GSON.toJson(fresh), Instance.class);
        Set<String> sel = new HashSet<>();
        for (PackFile f : selected) sel.add(f.path);
        String editingPath = editing == null ? null : editing.path;
        inst = copy;
        selected.clear();
        editing = null;
        for (PackFile f : copy.files) {
            if (sel.contains(f.path)) selected.add(f);
            if (f.path.equals(editingPath)) editing = f;
        }
        refreshAll();
        if (editing != null) openInViewer(editing);
        setStatus("Actualizado");
    }

    private void setStatus(String s) { statusLabel.setText(s); }

    private List<PackFile> snapshot() {
        if (inst == null) return List.of();
        synchronized (inst) {
            return new ArrayList<>(inst.files);
        }
    }

    private void refreshAll() {
        if (inst == null) return;
        iconBtn.setIcon(new javax.swing.ImageIcon(mclauncher.util.IconImages.render(inst.id, inst.name, repo.iconFile(inst), 76)));
        if (!nameField.hasFocus()) nameField.setText(inst.name);
        versionLine.setText("Minecraft " + inst.mcVersion
                + (inst.loader == null || inst.loader == LoaderType.VANILLA ? "" : "  ·  " + inst.loaderLabel())
                + "  ·  versión del pack " + inst.packVersion + (inst.hidden ? "  ·  oculta para los jugadores" : ""));
        uploadBtn.setVisible(tab.isList());
        rebuildTabs();
        if (tab.isList()) {
            bodyCards.show(body, "list");
            rebuildList();
        } else {
            bodyCards.show(body, "tree");
            if (editing != null && !snapshot().contains(editing)) {
                editing = null;
                editorDirty = false;
            }
            rebuildTree();
        }
        revalidate();
        repaint();
    }

    /** Quién añade el archivo: la cuenta de administrador (con GitHub nunca el usuario de Windows de este PC). */
    private static String user() {
        mclauncher.vault.VaultContext ctx = mclauncher.vault.VaultContext.current;
        if (ctx != null) return ctx.admin == null ? null : ctx.admin.username;
        String u = System.getProperty("user.name");
        return u == null || u.isBlank() ? null : u;
    }

    private static DocumentListener onChange(Runnable r) {
        return new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { r.run(); }
            @Override public void removeUpdate(DocumentEvent e) { r.run(); }
            @Override public void changedUpdate(DocumentEvent e) { r.run(); }
        };
    }
}
