package mclauncher.ui;

import mclauncher.install.FileMetadata;
import mclauncher.model.Instance;
import mclauncher.model.PackFile;
import mclauncher.model.PackFile.Category;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Window;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Elegir archivos de otra instancia para copiarlos a esta. */
final class CopyFilesDialog {
    record Result(Instance from, List<PackFile> files) {}

    private CopyFilesDialog() {}

    static Result choose(Window owner, List<Instance> others, Category initial) {
        JDialog d = new JDialog(owner, "Copiar de otra instancia", JDialog.ModalityType.APPLICATION_MODAL);
        JComboBox<String> from = new JComboBox<>();
        for (Instance i : others) from.addItem(i.name + "  (" + i.mcVersion + " · " + i.loaderLabel() + ")");
        JComboBox<String> cat = new JComboBox<>();
        cat.addItem("Todo");
        for (Category c : Category.values()) cat.addItem(c.title);
        cat.setSelectedIndex(initial.ordinal() + 1);

        JPanel rows = new JPanel();
        rows.setOpaque(false);
        rows.setLayout(new BoxLayout(rows, BoxLayout.Y_AXIS));
        Map<JCheckBox, PackFile> checks = new LinkedHashMap<>();
        JLabel count = Theme.label(" ", Theme.MUTED, "font: -1");
        Runnable updateCount = () -> {
            long n = checks.keySet().stream().filter(JCheckBox::isSelected).count();
            count.setText(n + " de " + checks.size() + " seleccionados");
        };
        Runnable fill = () -> {
            rows.removeAll();
            checks.clear();
            Instance src = others.get(from.getSelectedIndex());
            List<PackFile> files = new ArrayList<>(src.files);
            files.sort(Comparator.comparing(f -> f.path.toLowerCase(Locale.ROOT)));
            for (PackFile f : files) {
                if (cat.getSelectedIndex() > 0 && f.category() != Category.values()[cat.getSelectedIndex() - 1]) continue;
                String label = f.category().isList()
                        ? FileMetadata.stripFormatting(f.displayName()) + "   —   " + f.path
                        : f.path;
                JCheckBox c = new JCheckBox(label + "   (" + Ui.humanSize(f.size) + ")");
                c.setOpaque(false);
                c.addActionListener(e -> updateCount.run());
                checks.put(c, f);
                rows.add(c);
            }
            if (checks.isEmpty()) rows.add(Theme.label("No hay archivos de este tipo en esa instancia.", Theme.MUTED, null));
            updateCount.run();
            rows.revalidate();
            rows.repaint();
        };
        from.addActionListener(e -> fill.run());
        cat.addActionListener(e -> fill.run());
        fill.run();

        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        top.setOpaque(false);
        top.add(new JLabel("Desde"));
        top.add(from);
        top.add(new JLabel("Mostrar"));
        top.add(cat);
        JButton all = Theme.small("Seleccionar todo");
        all.addActionListener(e -> {
            boolean any = checks.keySet().stream().anyMatch(c -> !c.isSelected());
            for (JCheckBox c : checks.keySet()) c.setSelected(any);
            updateCount.run();
        });
        top.add(all);

        JPanel holder = new JPanel(new BorderLayout());
        holder.setOpaque(false);
        holder.add(rows, BorderLayout.NORTH);
        JScrollPane sp = new JScrollPane(holder);
        sp.setBorder(BorderFactory.createLineBorder(Theme.BORDER));
        sp.getViewport().setBackground(Theme.CARD);
        sp.getVerticalScrollBar().setUnitIncrement(20);

        Result[] result = {null};
        JButton copy = Theme.primary("Copiar");
        Ui.style(copy, "margin: 6,16,6,16");
        copy.addActionListener(e -> {
            List<PackFile> chosen = new ArrayList<>();
            checks.forEach((c, f) -> { if (c.isSelected()) chosen.add(f); });
            result[0] = new Result(others.get(from.getSelectedIndex()), chosen);
            d.dispose();
        });
        JButton cancel = Theme.outline("Cancelar");
        cancel.addActionListener(e -> d.dispose());
        JPanel bottom = new JPanel(new BorderLayout());
        bottom.setOpaque(false);
        bottom.add(count, BorderLayout.WEST);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        buttons.setOpaque(false);
        buttons.add(cancel);
        buttons.add(copy);
        bottom.add(buttons, BorderLayout.EAST);

        JPanel content = new Starfield(new BorderLayout(0, 12));
        content.setBorder(BorderFactory.createEmptyBorder(16, 18, 14, 18));
        content.add(top, BorderLayout.NORTH);
        content.add(sp, BorderLayout.CENTER);
        content.add(bottom, BorderLayout.SOUTH);
        d.setContentPane(content);
        d.setSize(820, 600);
        d.setLocationRelativeTo(owner);
        d.setVisible(true);
        return result[0];
    }
}
