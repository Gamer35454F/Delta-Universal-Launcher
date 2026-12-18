package mclauncher.ui;

import mclauncher.install.FileMetadata;
import mclauncher.loader.Modrinth;
import mclauncher.model.PackFile;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.TransferHandler;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.datatransfer.DataFlavor;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Stream;

/**
 * «Subir archivos»: una cola donde se sueltan o eligen archivos y carpetas; de cada uno se leen nombre, autor,
 * versión e icono (y se busca en Modrinth), se avisa si ya está subido (idéntico u otra versión del mismo mod) y se
 * elige qué hacer: omitir, subir igualmente o actualizar (reemplazar el que ya está). Nada se sube hasta pulsar Subir.
 */
final class UploadDialog {

    /** Prepara la entrada de un archivo del disco (hash, tamaño, ruta en la instancia). */
    interface Preparer {
        PackFile prepare(Path src, String dest) throws IOException;
    }

    /** Lo que hay que subir y, para cada archivo que actualiza otro, el que reemplaza. */
    record Result(List<PackFile> add, Map<PackFile, PackFile> replaces) {}

    private enum Dup { NONE, IDENTICAL, OTHER_VERSION, SAME_PATH, IN_QUEUE }

    private enum Action {
        UPLOAD("Subir"), SKIP("Omitir"), ANYWAY("Subir igualmente"), UPDATE("Actualizar");
        final String label;
        Action(String label) { this.label = label; }
        @Override public String toString() { return label; }
    }

    private static final class Entry {
        final Path src;
        final String dest;
        final long size;
        PackFile f;          // null mientras se lee
        String problem;      // no se puede subir (muy grande, no se pudo leer)
        Dup dup = Dup.NONE;
        PackFile match;      // el ya subido con el que coincide
        Entry queueMatch;    // otro de la cola con el mismo contenido
        Action action = Action.UPLOAD;
        boolean chosen;      // la acción la eligió el usuario
        boolean pending;     // todavía se está leyendo (o buscando en Modrinth)
        String shown;        // qué se dibujó la última vez (para no rehacer la tarjeta sin motivo)
        JComponent card;

        Entry(Path src, String dest, long size) {
            this.src = src;
            this.dest = dest;
            this.size = size;
        }
    }

    private final JDialog d;
    private final List<PackFile> existing;
    private final String folder;
    private final boolean listTab;
    private final long maxBytes;
    private final Preparer preparer;
    private final FilePicker.Filter filter;
    private final List<Entry> entries = new ArrayList<>();
    private final ExecutorService reader = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "leer-subida");
        t.setDaemon(true);
        return t;
    });
    private final JPanel list = new JPanel();
    private final JLabel count = Theme.label(" ", Theme.TEXT, "font: +4 bold");
    private final JLabel counts = Theme.label(" ", Theme.MUTED, "font: -1");
    private final JLabel footer = Theme.label(" ", Theme.MUTED, "font: -1");
    private final JComboBox<String> show = new JComboBox<>(new String[]{"Todos los archivos", "Para subir", "Duplicados", "Omitidos"});
    private final JButton upload = Theme.primary("Subir");
    private Result result;

    private UploadDialog(Window owner, List<PackFile> existing, String folder, boolean listTab, long maxBytes,
                         Preparer preparer, FilePicker.Filter filter) {
        this.existing = existing;
        this.folder = folder;
        this.listTab = listTab;
        this.maxBytes = maxBytes;
        this.preparer = preparer;
        this.filter = filter;
        d = new JDialog(owner, "Subir archivos", Dialog.ModalityType.APPLICATION_MODAL);
        d.setContentPane(build());
        d.setSize(900, 700);
        d.setMinimumSize(new Dimension(720, 520));
        d.setLocationRelativeTo(owner);
        d.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosed(java.awt.event.WindowEvent e) { reader.shutdownNow(); }
        });
    }

    /**
     * Abre la ventana (con {@code initial} ya en la cola, si hay) y espera. Devuelve lo que hay que subir, o null si
     * se canceló.
     */
    static Result show(Window owner, List<PackFile> existing, String folder, boolean listTab, long maxBytes,
                       Preparer preparer, FilePicker.Filter filter, List<File> initial) {
        UploadDialog u = new UploadDialog(owner, existing, folder, listTab, maxBytes, preparer, filter);
        if (initial != null && !initial.isEmpty()) u.enqueue(initial);
        u.refresh();
        u.d.setVisible(true);
        return u.result;
    }

    // ------------------------------------------------------------------ ventana

    private JPanel build() {
        JPanel root = new Starfield(new BorderLayout());
        root.setBorder(BorderFactory.createEmptyBorder(22, 28, 18, 28));

        JPanel top = new JPanel();
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        JLabel title = Ui.style(new JLabel("Subir archivos"), "font: +6 bold");
        title.setAlignmentX(Component.CENTER_ALIGNMENT);
        JLabel sub = Theme.label("Los mods se leen solos: si uno ya está subido, puedes actualizarlo en vez de duplicarlo.", Theme.MUTED, "font: -1");
        sub.setAlignmentX(Component.CENTER_ALIGNMENT);
        top.add(title);
        top.add(Box.createVerticalStrut(8));
        top.add(sub);
        top.add(Box.createVerticalStrut(18));
        JComponent zone = dropZone();
        zone.setAlignmentX(Component.CENTER_ALIGNMENT);
        top.add(zone);
        top.add(Box.createVerticalStrut(18));

        JPanel summary = new JPanel(new BorderLayout());
        JPanel left = new JPanel();
        left.setLayout(new BoxLayout(left, BoxLayout.Y_AXIS));
        left.add(count);
        left.add(Box.createVerticalStrut(4));
        left.add(counts);
        summary.add(left, BorderLayout.WEST);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        show.setPreferredSize(new Dimension(180, 34));
        show.addActionListener(e -> rebuildList());
        JButton clear = Theme.outline("Vaciar cola");
        clear.addActionListener(e -> {
            entries.clear();
            rebuildList();
            refresh();
        });
        right.add(show);
        right.add(clear);
        JPanel rightWrap = new JPanel(new GridBagLayout());
        rightWrap.add(right);
        summary.add(rightWrap, BorderLayout.EAST);
        summary.setAlignmentX(Component.CENTER_ALIGNMENT);
        summary.setMaximumSize(new Dimension(Integer.MAX_VALUE, 60));
        top.add(summary);
        top.add(Box.createVerticalStrut(10));
        JComponent line = new JComponent() {
            @Override protected void paintComponent(Graphics g) {
                g.setColor(Theme.BORDER);
                g.fillRect(0, 0, getWidth(), 1);
            }
        };
        line.setPreferredSize(new Dimension(10, 1));
        line.setMaximumSize(new Dimension(Integer.MAX_VALUE, 1));
        top.add(line);
        top.add(Box.createVerticalStrut(10));
        root.add(top, BorderLayout.NORTH);

        list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
        list.setOpaque(false);
        JScrollPane sp = Theme.clear(new JScrollPane(list));
        sp.setBorder(null);
        sp.getVerticalScrollBar().setUnitIncrement(24);
        root.add(sp, BorderLayout.CENTER);

        JPanel bottom = new JPanel(new BorderLayout());
        bottom.setBorder(BorderFactory.createEmptyBorder(14, 0, 0, 0));
        bottom.add(footer, BorderLayout.WEST);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        JButton cancel = Theme.outline("Cancelar");
        cancel.addActionListener(e -> d.dispose());
        upload.addActionListener(e -> finish());
        buttons.add(cancel);
        buttons.add(upload);
        bottom.add(buttons, BorderLayout.EAST);
        root.add(bottom, BorderLayout.SOUTH);

        Theme.seeThrough(root);
        installDrop(root);
        installDrop(list);
        return root;
    }

    /** Recuadro discontinuo donde se sueltan archivos, con «Elegir archivos» y «Elegir carpeta». */
    private JComponent dropZone() {
        JPanel z = new JPanel(new BorderLayout(16, 0)) {
            @Override protected void paintComponent(Graphics g0) {
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(new Color(20, 20, 26, 200));
                g.fillRoundRect(1, 1, getWidth() - 3, getHeight() - 3, 18, 18);
                g.setColor(new Color(255, 255, 255, 90));
                g.setStroke(new BasicStroke(1.3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, new float[]{6f, 5f}, 0f));
                g.drawRoundRect(1, 1, getWidth() - 3, getHeight() - 3, 18, 18);
                g.dispose();
            }
        };
        z.setOpaque(false);
        z.setBorder(BorderFactory.createEmptyBorder(22, 24, 22, 20));
        z.setMaximumSize(new Dimension(Integer.MAX_VALUE, 110));
        JComponent arrow = new JComponent() {
            @Override protected void paintComponent(Graphics g0) {
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(Theme.MUTED);
                g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                int cx = getWidth() / 2, top = 4;
                g.drawLine(cx, top, cx, top + 16);
                g.drawLine(cx - 7, top + 7, cx, top);
                g.drawLine(cx + 7, top + 7, cx, top);
                g.drawLine(cx - 10, top + 22, cx + 10, top + 22);
                g.dispose();
            }
        };
        arrow.setPreferredSize(new Dimension(28, 30));
        JPanel arrowWrap = new JPanel(new GridBagLayout());
        arrowWrap.add(arrow);
        z.add(arrowWrap, BorderLayout.WEST);
        JPanel text = new JPanel();
        text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
        text.add(Theme.label("Suelta aquí archivos o carpetas", Theme.TEXT, "font: +1 bold"));
        text.add(Box.createVerticalStrut(5));
        text.add(Theme.label("Revisa nombres, autores, versiones y duplicados antes de subir · Destino: "
                + (folder.isEmpty() ? "carpeta raíz" : folder), Theme.MUTED, "font: -1"));
        JPanel textWrap = new JPanel(new GridBagLayout());
        GridBagConstraints gc = new GridBagConstraints();
        gc.weightx = 1;
        gc.anchor = GridBagConstraints.WEST;
        textWrap.add(text, gc);
        z.add(textWrap, BorderLayout.CENTER);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        JButton files = Theme.outline("Elegir archivos");
        files.addActionListener(e -> {
            List<Path> chosen = FilePicker.files(d, "Elegir archivos", null, filter);
            if (!chosen.isEmpty()) enqueue(chosen.stream().map(Path::toFile).toList());
        });
        JButton dirs = Theme.outline("Elegir carpeta");
        dirs.addActionListener(e -> {
            List<Path> chosen = FilePicker.folders(d, "Elegir carpeta", null);
            if (!chosen.isEmpty()) enqueue(chosen.stream().map(Path::toFile).toList());
        });
        buttons.add(files);
        buttons.add(dirs);
        JPanel buttonsWrap = new JPanel(new GridBagLayout());
        buttonsWrap.add(buttons);
        z.add(buttonsWrap, BorderLayout.EAST);
        for (Component c : new Component[]{arrowWrap, text, textWrap, buttons, buttonsWrap}) ((JComponent) c).setOpaque(false);
        return z;
    }

    private void installDrop(JComponent c) {
        c.setTransferHandler(new TransferHandler() {
            @Override public boolean canImport(TransferSupport s) {
                return s.isDataFlavorSupported(DataFlavor.javaFileListFlavor);
            }

            @Override public boolean importData(TransferSupport s) {
                if (!canImport(s)) return false;
                try {
                    @SuppressWarnings("unchecked")
                    List<File> files = (List<File>) s.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                    List<File> copy = new ArrayList<>(files);
                    SwingUtilities.invokeLater(() -> enqueue(copy));
                    return true;
                } catch (Exception e) {
                    return false;
                }
            }
        });
    }

    // ------------------------------------------------------------------ cola

    /** Añade archivos (las carpetas, con todo su contenido) y los lee en segundo plano. */
    void enqueue(List<File> chosen) {
        List<Entry> added = new ArrayList<>();
        Set<String> queued = new HashSet<>();
        for (Entry e : entries) queued.add(e.src.toAbsolutePath().normalize().toString().toLowerCase(Locale.ROOT));
        for (File file : chosen) {
            Path src = file.toPath();
            try {
                if (Files.isDirectory(src)) {
                    try (Stream<Path> walk = Files.walk(src)) {
                        for (Path p : walk.filter(Files::isRegularFile).sorted().toList()) {
                            // En mods, packs y shaders van sueltos a su carpeta; en el resto se respeta la estructura.
                            String dest = listTab ? folder + p.getFileName()
                                    : folder + src.getFileName() + "/" + src.relativize(p).toString().replace('\\', '/');
                            add(added, queued, p, dest);
                        }
                    }
                } else if (Files.isRegularFile(src)) {
                    add(added, queued, src, folder + src.getFileName());
                }
            } catch (IOException ignored) {
                // carpeta que no se puede leer: se salta
            }
        }
        if (added.isEmpty()) return;
        entries.addAll(added);
        rebuildList();
        refresh();
        reader.submit(() -> read(added));
    }

    private void add(List<Entry> into, Set<String> queued, Path p, String dest) throws IOException {
        if (!queued.add(p.toAbsolutePath().normalize().toString().toLowerCase(Locale.ROOT))) return; // ya en la cola
        Entry e = new Entry(p, dest, Files.size(p));
        e.pending = true;
        if (e.size > maxBytes) {
            e.problem = "Pesa " + Ui.humanSize(e.size) + ": el máximo es " + Ui.humanSize(maxBytes) + ". No se subirá.";
            e.action = Action.SKIP;
            e.pending = false;
        }
        into.add(e);
    }

    /** Lee cada archivo (fuera de la interfaz) y luego busca en Modrinth los mods, packs y shaders. */
    private void read(List<Entry> batch) {
        List<PackFile> lists = new ArrayList<>();
        for (Entry e : batch) {
            if (Thread.currentThread().isInterrupted()) return;
            PackFile f = null;
            String problem = e.problem;
            if (problem == null) {
                try {
                    f = preparer.prepare(e.src, e.dest);
                    if (f.category().isList()) {
                        FileMetadata.read(f, f.pendingSource);
                        lists.add(f);
                    }
                } catch (Exception ex) {
                    problem = "No se pudo leer: " + ex.getMessage();
                }
            }
            PackFile ready = f;
            String prob = problem;
            boolean waitsModrinth = f != null && f.category().isList();
            SwingUtilities.invokeLater(() -> {
                e.f = ready;
                e.problem = prob;
                if (prob != null) e.action = Action.SKIP;
                if (!waitsModrinth) e.pending = false;
                update();
            });
        }
        if (!lists.isEmpty()) {
            try {
                Modrinth.identify(lists);
            } catch (IOException ignored) {
                // sin conexión: se completa más tarde en la página
            }
            for (PackFile f : lists) f.metaChecked = true;
        }
        SwingUtilities.invokeLater(() -> {
            for (Entry e : batch) e.pending = false;
            update();
        });
    }

    /** Recalcula duplicados y acciones, y rehace solo las tarjetas que cambiaron. */
    private void update() {
        for (int i = 0; i < entries.size(); i++) {
            Entry e = entries.get(i);
            if (e.f == null || e.problem != null) continue;
            Dup dup = Dup.NONE;
            PackFile match = null;
            Entry qm = null;
            for (PackFile o : existing) {
                if (e.f.sha1 != null && e.f.sha1.equalsIgnoreCase(o.sha1)) {
                    dup = Dup.IDENTICAL;
                    match = o;
                    break;
                }
            }
            if (dup == Dup.NONE) {
                for (PackFile o : existing) {
                    if (o.category() == e.f.category() && sameProject(e.f, o)) {
                        dup = Dup.OTHER_VERSION;
                        match = o;
                        break;
                    }
                }
            }
            if (dup == Dup.NONE) {
                for (PackFile o : existing) {
                    if (o.path.equalsIgnoreCase(e.f.path)) {
                        dup = Dup.SAME_PATH;
                        match = o;
                        break;
                    }
                }
            }
            if (dup == Dup.NONE) {
                for (int j = 0; j < i; j++) {
                    Entry o = entries.get(j);
                    if (o.f != null && e.f.sha1 != null && e.f.sha1.equalsIgnoreCase(o.f.sha1)) {
                        dup = Dup.IN_QUEUE;
                        qm = o;
                        break;
                    }
                }
            }
            if (dup != e.dup || match != e.match || qm != e.queueMatch) {
                e.dup = dup;
                e.match = match;
                e.queueMatch = qm;
                if (!e.chosen || !options(dup).contains(e.action)) e.action = options(dup).get(0);
            }
        }
        for (Entry e : entries) {
            String sig = signature(e);
            if (!sig.equals(e.shown)) {
                int at = indexInList(e);
                e.card = card(e);
                e.shown = sig;
                if (at >= 0) {
                    list.remove(at);
                    list.add(e.card, at);
                }
            }
        }
        if (!"Todos los archivos".equals(show.getSelectedItem())) rebuildList();
        list.revalidate();
        list.repaint();
        refresh();
    }

    private static boolean sameProject(PackFile a, PackFile b) {
        if (a.modrinthProject != null && a.modrinthProject.equals(b.modrinthProject)) return true;
        return a.modId != null && !a.modId.isBlank() && a.modId.equalsIgnoreCase(b.modId);
    }

    private static List<Action> options(Dup dup) {
        return switch (dup) {
            case NONE -> List.of(Action.UPLOAD, Action.SKIP);
            case IDENTICAL -> List.of(Action.SKIP, Action.ANYWAY, Action.UPDATE);
            case OTHER_VERSION -> List.of(Action.UPDATE, Action.ANYWAY, Action.SKIP);
            case SAME_PATH -> List.of(Action.UPDATE, Action.SKIP);
            case IN_QUEUE -> List.of(Action.SKIP, Action.ANYWAY);
        };
    }

    private String signature(Entry e) {
        return (e.f == null ? "leyendo" : "listo:" + e.f.modrinthProject + ":" + e.f.iconUrl + ":" + e.f.author)
                + "|" + e.problem + "|" + e.dup + "|" + System.identityHashCode(e.match) + "|" + System.identityHashCode(e.queueMatch)
                + "|" + e.action;
    }

    private int indexInList(Entry e) {
        if (e.card == null) return -1;
        for (int i = 0; i < list.getComponentCount(); i++) if (list.getComponent(i) == e.card) return i;
        return -1;
    }

    private boolean visible(Entry e) {
        String mode = (String) show.getSelectedItem();
        if ("Para subir".equals(mode)) return e.problem == null && e.action != Action.SKIP;
        if ("Duplicados".equals(mode)) return e.dup != Dup.NONE;
        if ("Omitidos".equals(mode)) return e.problem != null || e.action == Action.SKIP;
        return true;
    }

    private void rebuildList() {
        list.removeAll();
        for (Entry e : entries) {
            if (!visible(e)) continue;
            String sig = signature(e);
            if (e.card == null || !sig.equals(e.shown)) {
                e.card = card(e);
                e.shown = sig;
            }
            list.add(e.card);
            list.add(Box.createVerticalStrut(10));
        }
        if (entries.isEmpty()) {
            JLabel empty = Theme.label("Todavía no hay archivos en la cola.", Theme.DIM, null);
            empty.setAlignmentX(Component.LEFT_ALIGNMENT);
            list.add(Box.createVerticalStrut(20));
            list.add(empty);
        }
        list.revalidate();
        list.repaint();
    }

    private void refresh() {
        long bytes = 0;
        int skipped = 0, replaces = 0, toUpload = 0, reading = 0;
        for (Entry e : entries) {
            if (e.pending) reading++;
            bytes += e.size;
            if (e.problem != null || e.action == Action.SKIP) skipped++;
            else {
                toUpload++;
                if (e.action == Action.UPDATE) replaces++;
            }
        }
        count.setText(entries.size() + (entries.size() == 1 ? " archivo · " : " archivos · ") + Ui.humanSize(bytes));
        counts.setText(skipped + (skipped == 1 ? " omitido" : " omitidos") + " · " + replaces + (replaces == 1 ? " reemplazo" : " reemplazos")
                + (reading > 0 ? " · leyendo " + reading + "…" : ""));
        footer.setText(entries.isEmpty() ? " " : skipped + (skipped == 1 ? " omitido" : " omitidos"));
        upload.setEnabled(reading == 0 && toUpload > 0);
        upload.setText(toUpload > 0 ? "Subir " + toUpload : "Subir");
    }

    // ------------------------------------------------------------------ tarjeta

    private JComponent card(Entry e) {
        Theme.Card card = new Theme.Card(new BorderLayout(14, 0), 16) {
            @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
        };
        card.setBorder(BorderFactory.createEmptyBorder(14, 16, 14, 12));
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        PackFile f = e.f;

        PackFile forIcon = f;
        if (forIcon == null) {
            forIcon = new PackFile();
            forIcon.path = e.dest;
        }
        JLabel icon = new JLabel(FileIcons.get(forIcon, 46, card));
        JPanel iconWrap = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 2));
        iconWrap.setOpaque(false);
        iconWrap.add(icon);
        card.add(iconWrap, BorderLayout.WEST);

        JPanel text = new JPanel();
        text.setOpaque(false);
        text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
        String fileName = e.dest.substring(e.dest.lastIndexOf('/') + 1);
        JPanel line1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        line1.setOpaque(false);
        JLabel name = Theme.label(f == null ? fileName : FileMetadata.stripFormatting(f.displayName()), Theme.TEXT, "font: +2 bold");
        line1.add(name);
        if (f != null && f.modrinthProject != null) line1.add(Theme.Badge.plain("Modrinth"));
        if (f != null && f.version != null && !f.version.isBlank()) line1.add(Theme.Badge.mono(f.version));
        text.add(left(line1));
        text.add(Box.createVerticalStrut(4));
        text.add(left(Theme.label(e.dest, new Color(0xCFCFD6), "font: -1")));
        text.add(Box.createVerticalStrut(2));
        text.add(left(Theme.label(Ui.humanSize(e.size), Theme.MUTED, "font: -1")));
        if (f == null && e.problem == null) {
            text.add(Box.createVerticalStrut(2));
            text.add(left(Theme.label("Leyendo…", Theme.MUTED, "font: -1")));
        } else if (f != null) {
            text.add(Box.createVerticalStrut(2));
            String who = f.author != null && !f.author.isBlank()
                    ? (f.modrinthProject != null ? "Autor en Modrinth: " : "Autor: ") + FileMetadata.stripFormatting(f.author)
                    : "Autor no declarado";
            text.add(left(Theme.label(who, Theme.MUTED, "font: -1")));
            if (f.description != null && !f.description.isBlank()) {
                String desc = FileMetadata.stripFormatting(f.description).replace('\n', ' ');
                JLabel dl = Theme.label(desc.length() > 120 ? desc.substring(0, 117) + "…" : desc, new Color(0xCFCFD6), "font: -1");
                if (desc.length() > 120) dl.setToolTipText("<html><div style='width:380px'>" + desc.replace("&", "&amp;").replace("<", "&lt;") + "</div></html>");
                text.add(Box.createVerticalStrut(2));
                text.add(left(dl));
            }
        }
        JComponent notice = notice(e);
        if (notice != null) {
            text.add(Box.createVerticalStrut(10));
            text.add(notice);
        }
        if (f != null && e.problem == null && e.action != Action.SKIP) {
            text.add(Box.createVerticalStrut(10));
            text.add(fields(f));
        }
        card.add(text, BorderLayout.CENTER);

        JButton remove = Theme.small("✕");
        remove.setToolTipText("Quitar de la cola");
        remove.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        remove.addActionListener(ev -> {
            entries.remove(e);
            rebuildList();
            update();
        });
        JPanel east = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        east.setOpaque(false);
        east.add(remove);
        card.add(east, BorderLayout.EAST);
        Theme.seeThrough(card);
        return card;
    }

    /** Aviso de duplicado o de problema, con el desplegable de qué hacer. */
    private JComponent notice(Entry e) {
        String msg;
        Color color = Theme.MUTED;
        if (e.problem != null) {
            msg = "✕  " + e.problem;
            color = Theme.RED;
        } else if (e.f == null || e.dup == Dup.NONE) {
            return null;
        } else {
            String other = e.match == null ? "" : FileMetadata.stripFormatting(e.match.displayName());
            String ver = e.match != null && e.match.version != null && !e.match.version.isBlank() ? " " + e.match.version : "";
            msg = switch (e.dup) {
                case IDENTICAL -> "✓  Idéntico a «" + other + "», ya subido.";
                case OTHER_VERSION -> "↻  Otra versión de «" + other + "»" + ver + " ya está subida.";
                case SAME_PATH -> "!  Ya hay un archivo con este nombre: «" + other + "».";
                case IN_QUEUE -> "✓  Repetido en la cola (igual que «" + e.queueMatch.dest.substring(e.queueMatch.dest.lastIndexOf('/') + 1) + "»).";
                default -> "";
            };
        }
        JPanel box = new JPanel(new BorderLayout(12, 0)) {
            @Override protected void paintComponent(Graphics g0) {
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(new Color(255, 255, 255, 10));
                g.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 12, 12);
                g.dispose();
            }

            @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
        };
        box.setOpaque(false);
        box.setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 8));
        box.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel l = Theme.label(msg, color, "font: -1");
        box.add(l, BorderLayout.CENTER);
        if (e.problem == null) {
            JComboBox<Action> what = new JComboBox<>(options(e.dup).toArray(new Action[0]));
            what.setSelectedItem(e.action);
            what.setPreferredSize(new Dimension(170, 30));
            what.addActionListener(ev -> {
                Action a = (Action) what.getSelectedItem();
                if (a == null || a == e.action) return;
                e.action = a;
                e.chosen = true;
                SwingUtilities.invokeLater(this::update);
            });
            box.add(what, BorderLayout.EAST);
        }
        return box;
    }

    /** Nombre y versión que se mostrarán en el launcher (se pueden cambiar). */
    private JComponent fields(PackFile f) {
        JPanel p = new JPanel(new GridBagLayout()) {
            @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
        };
        p.setOpaque(false);
        p.setAlignmentX(Component.LEFT_ALIGNMENT);
        JTextField name = new JTextField(FileMetadata.stripFormatting(f.displayName()));
        name.putClientProperty("JTextField.placeholderText", "Nombre");
        name.setToolTipText("Nombre que se verá en el launcher");
        JTextField version = new JTextField(f.version == null ? "" : f.version);
        version.putClientProperty("JTextField.placeholderText", "Versión (opcional)");
        name.getDocument().addDocumentListener(change(() -> {
            String t = name.getText().strip();
            f.title = t.isEmpty() ? null : t;
        }));
        version.getDocument().addDocumentListener(change(() -> {
            String t = version.getText().strip();
            f.version = t.isEmpty() ? null : t;
        }));
        GridBagConstraints gc = new GridBagConstraints();
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.weightx = 2;
        gc.insets = new Insets(0, 0, 0, 8);
        p.add(name, gc);
        gc.weightx = 1;
        gc.insets = new Insets(0, 0, 0, 0);
        p.add(version, gc);
        return p;
    }

    private static DocumentListener change(Runnable r) {
        return new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { r.run(); }
            @Override public void removeUpdate(DocumentEvent e) { r.run(); }
            @Override public void changedUpdate(DocumentEvent e) { r.run(); }
        };
    }

    private static JComponent left(JComponent c) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0)) {
            @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
        };
        p.setOpaque(false);
        p.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.add(c);
        return p;
    }

    // ------------------------------------------------------------------ resultado

    /** Prepara lo que se sube: nombres que no choquen y qué archivo reemplaza cada «Actualizar». */
    private void finish() {
        Set<String> taken = new HashSet<>();
        for (PackFile o : existing) taken.add(o.path.toLowerCase(Locale.ROOT));
        List<PackFile> add = new ArrayList<>();
        Map<PackFile, PackFile> replaces = new LinkedHashMap<>();
        for (Entry e : entries) {
            if (e.f == null || e.problem != null || e.action == Action.SKIP) continue;
            PackFile f = e.f;
            if (e.action == Action.UPDATE && e.match != null) {
                replaces.put(f, e.match);
                taken.remove(e.match.path.toLowerCase(Locale.ROOT));
            } else {
                f.path = unique(f.path, taken);
            }
            taken.add(f.path.toLowerCase(Locale.ROOT));
            add.add(f);
        }
        if (add.isEmpty()) return;
        result = new Result(add, replaces);
        d.dispose();
    }

    /** «mods/x.jar» → «mods/x (2).jar» si ya existe esa ruta. */
    private static String unique(String path, Set<String> taken) {
        if (!taken.contains(path.toLowerCase(Locale.ROOT))) return path;
        int slash = path.lastIndexOf('/');
        String dir = path.substring(0, slash + 1), file = path.substring(slash + 1);
        int dot = file.lastIndexOf('.');
        String base = dot > 0 ? file.substring(0, dot) : file, ext = dot > 0 ? file.substring(dot) : "";
        for (int n = 2; ; n++) {
            String p = dir + base + " (" + n + ")" + ext;
            if (!taken.contains(p.toLowerCase(Locale.ROOT))) return p;
        }
    }
}
