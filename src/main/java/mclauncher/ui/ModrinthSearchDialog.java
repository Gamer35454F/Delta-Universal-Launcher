package mclauncher.ui;

import com.formdev.flatlaf.FlatClientProperties;
import mclauncher.loader.Modrinth;
import mclauncher.model.Instance;
import mclauncher.model.PackFile;
import mclauncher.model.PackFile.Category;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Window;
import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/** Buscar mods, resource packs o shaders en Modrinth y agregarlos (con sus dependencias) a la instancia. */
final class ModrinthSearchDialog extends JDialog {
    private static final Category[] TYPES = {Category.MODS, Category.RESOURCEPACKS, Category.SHADERS};

    private final Instance inst;
    private final Consumer<List<PackFile>> onAdd;
    private final JTextField query = new JTextField();
    private final JComboBox<String> type = new JComboBox<>(new String[]{"Mods", "Resource packs", "Shaders"});
    private final JPanel results = new JPanel();
    private final JLabel status = new JLabel(" ");
    private final JButton more = Theme.outline("Cargar más");
    private final Set<String> added = new HashSet<>();
    private final Timer debounce;
    private int offset;
    private int generation;

    ModrinthSearchDialog(Window owner, Instance inst, Category initial, Consumer<List<PackFile>> onAdd) {
        super(owner, "Buscar en Modrinth", ModalityType.MODELESS);
        this.inst = inst;
        this.onAdd = onAdd;
        for (PackFile f : inst.files) if (f.modrinthProject != null) added.add(f.modrinthProject);

        JPanel content = new Starfield(new BorderLayout(0, 12));
        content.setBorder(BorderFactory.createEmptyBorder(18, 20, 14, 20));

        JPanel top = new JPanel(new BorderLayout(10, 0));
        top.setOpaque(false);
        query.putClientProperty(FlatClientProperties.TEXT_FIELD_LEADING_ICON, new VIcon(VIcon.Kind.SEARCH, 15, Theme.DIM));
        query.putClientProperty("JTextField.placeholderText", "Buscar en Modrinth...");
        query.putClientProperty(FlatClientProperties.TEXT_FIELD_SHOW_CLEAR_BUTTON, true);
        Ui.style(query, "background: #0E0E12; borderColor: #24242B; focusedBorderColor: #E6E6EA; arc: 10; margin: 7,8,7,8");
        type.setSelectedIndex(switch (initial) { case RESOURCEPACKS -> 1; case SHADERS -> 2; default -> 0; });
        type.setPreferredSize(new Dimension(170, 36));
        top.add(query, BorderLayout.CENTER);
        top.add(type, BorderLayout.EAST);
        JLabel hint = Theme.label("Solo versiones para Minecraft " + inst.mcVersion
                + (inst.loader != null && inst.loader != mclauncher.model.LoaderType.VANILLA ? " con " + inst.loader.display() : "")
                + ". Las dependencias obligatorias se agregan solas.", Theme.MUTED, "font: -1");
        JPanel north = new JPanel(new BorderLayout(0, 8));
        north.setOpaque(false);
        north.add(top, BorderLayout.NORTH);
        north.add(hint, BorderLayout.SOUTH);
        content.add(north, BorderLayout.NORTH);

        results.setOpaque(false);
        results.setLayout(new BoxLayout(results, BoxLayout.Y_AXIS));
        JPanel holder = new JPanel(new BorderLayout());
        holder.setOpaque(false);
        holder.add(results, BorderLayout.NORTH);
        JPanel moreRow = new JPanel(new FlowLayout(FlowLayout.CENTER));
        moreRow.setOpaque(false);
        moreRow.add(more);
        holder.add(moreRow, BorderLayout.CENTER);
        more.setVisible(false);
        more.addActionListener(e -> load(false));
        JScrollPane sp = new JScrollPane(holder);
        sp.setBorder(null);
        Theme.clear(sp);
        sp.getVerticalScrollBar().setUnitIncrement(28);
        content.add(sp, BorderLayout.CENTER);

        status.setForeground(Theme.MUTED);
        JButton close = Theme.outline("Cerrar");
        close.addActionListener(e -> dispose());
        JPanel bottom = new JPanel(new BorderLayout());
        bottom.setOpaque(false);
        bottom.add(status, BorderLayout.WEST);
        bottom.add(close, BorderLayout.EAST);
        content.add(bottom, BorderLayout.SOUTH);
        setContentPane(content);
        setSize(860, 680);
        setLocationRelativeTo(owner);

        debounce = new Timer(350, e -> load(true));
        debounce.setRepeats(false);
        query.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override public void insertUpdate(javax.swing.event.DocumentEvent e) { debounce.restart(); }
            @Override public void removeUpdate(javax.swing.event.DocumentEvent e) { debounce.restart(); }
            @Override public void changedUpdate(javax.swing.event.DocumentEvent e) { debounce.restart(); }
        });
        type.addActionListener(e -> load(true));
        load(true);
    }

    private Category category() { return TYPES[type.getSelectedIndex()]; }

    private void load(boolean reset) {
        if (reset) {
            offset = 0;
            results.removeAll();
            results.revalidate();
            results.repaint();
        }
        int gen = ++generation;
        String q = query.getText().trim();
        String projectType = Modrinth.projectType(category());
        status.setText("Buscando...");
        more.setEnabled(false);
        Thread t = new Thread(() -> {
            try {
                List<Modrinth.Hit> hits = Modrinth.search(q, projectType, inst.mcVersion, inst.loader, offset);
                SwingUtilities.invokeLater(() -> {
                    if (gen != generation) return;
                    for (Modrinth.Hit h : hits) {
                        results.add(new HitRow(h));
                        results.add(Box.createVerticalStrut(8));
                    }
                    offset += hits.size();
                    more.setVisible(hits.size() == 20);
                    more.setEnabled(true);
                    status.setText(offset == 0 ? "Sin resultados" : offset + " resultados");
                    results.revalidate();
                    results.repaint();
                });
            } catch (IOException e) {
                SwingUtilities.invokeLater(() -> {
                    if (gen != generation) return;
                    status.setText("No se pudo buscar: " + e.getMessage());
                    more.setEnabled(true);
                });
            }
        }, "modrinth-search");
        t.setDaemon(true);
        t.start();
    }

    private final class HitRow extends Theme.Card {
        HitRow(Modrinth.Hit h) {
            super(new BorderLayout(14, 0), 14);
            setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));
            PackFile fake = new PackFile();
            fake.path = Modrinth.folderFor(h.projectType()) + "/x";
            fake.iconUrl = h.iconUrl();
            fake.title = h.title();
            add(new JLabel(FileIcons.get(fake, 48, this)), BorderLayout.WEST);

            JPanel text = new JPanel();
            text.setOpaque(false);
            text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
            JPanel l1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
            l1.setOpaque(false);
            l1.add(Theme.label(h.title(), Theme.TEXT, "font: +1 bold"));
            l1.add(Theme.label("de " + h.author(), Theme.MUTED, "font: -1"));
            ((FlowLayout) l1.getLayout()).setHgap(8);
            JLabel desc = Theme.label("<html><div style='width:470px'>" + escape(h.description() == null ? "" : h.description())
                    + "</div></html>", new java.awt.Color(0xCFCFD6), "font: -1");
            JLabel dl = Theme.label(downloads(h.downloads()) + " descargas", Theme.DIM, "font: -1");
            for (javax.swing.JComponent c : new javax.swing.JComponent[]{l1, desc, dl}) c.setAlignmentX(LEFT_ALIGNMENT);
            l1.setBorder(BorderFactory.createEmptyBorder(0, -8, 0, 0));
            text.add(l1);
            text.add(Box.createVerticalStrut(3));
            text.add(desc);
            text.add(Box.createVerticalStrut(3));
            text.add(dl);
            add(text, BorderLayout.CENTER);

            boolean already = added.contains(h.projectId());
            JButton add = already ? Theme.outline("En la instancia") : Theme.primary("Agregar");
            add.setEnabled(!already);
            add.addActionListener(e -> {
                add.setEnabled(false);
                add.setText("Agregando...");
                Thread t = new Thread(() -> {
                    try {
                        List<PackFile> files = Modrinth.withDependencies(h.projectId(), inst.mcVersion, inst.loader);
                        SwingUtilities.invokeLater(() -> {
                            for (PackFile f : files) if (f.modrinthProject != null) added.add(f.modrinthProject);
                            onAdd.accept(files);
                            add.setText(files.size() > 1 ? "Agregado (+" + (files.size() - 1) + " dep.)" : "Agregado ✓");
                        });
                    } catch (IOException ex) {
                        SwingUtilities.invokeLater(() -> {
                            add.setText("Agregar");
                            add.setEnabled(true);
                            Ui.error(ModrinthSearchDialog.this, "No se pudo agregar " + h.title(), ex);
                        });
                    }
                }, "modrinth-add");
                t.setDaemon(true);
                t.start();
            });
            JPanel east = new JPanel(new GridBagLayout());
            east.setOpaque(false);
            east.add(add, new GridBagConstraints());
            add(east, BorderLayout.EAST);
        }

        @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
    }

    private static String downloads(long n) {
        if (n >= 1_000_000) return String.format("%.1f M", n / 1_000_000.0);
        if (n >= 1_000) return String.format("%.1f k", n / 1_000.0);
        return String.valueOf(n);
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
