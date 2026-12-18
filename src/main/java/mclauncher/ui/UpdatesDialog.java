package mclauncher.ui;

import mclauncher.install.FileMetadata;
import mclauncher.loader.Modrinth;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Window;
import java.util.ArrayList;
import java.util.List;

/** Lista de actualizaciones encontradas en Modrinth para elegir cuáles aplicar. */
final class UpdatesDialog {
    private UpdatesDialog() {}

    static List<Modrinth.Update> choose(Window owner, List<Modrinth.Update> updates) {
        JDialog d = new JDialog(owner, "Actualizaciones disponibles", JDialog.ModalityType.APPLICATION_MODAL);
        List<JCheckBox> checks = new ArrayList<>();
        JPanel rows = new JPanel();
        rows.setOpaque(false);
        rows.setLayout(new BoxLayout(rows, BoxLayout.Y_AXIS));
        for (Modrinth.Update u : updates) {
            Theme.Card card = new Theme.Card(new BorderLayout(12, 0), 12) {
                @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
            };
            card.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
            JCheckBox c = new JCheckBox();
            c.setSelected(true);
            c.setOpaque(false);
            checks.add(c);
            JPanel west = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
            west.setOpaque(false);
            west.add(c);
            west.add(new JLabel(FileIcons.get(u.current(), 36, card)));
            card.add(west, BorderLayout.WEST);
            JPanel text = new JPanel();
            text.setOpaque(false);
            text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
            JLabel name = Theme.label(FileMetadata.stripFormatting(u.current().displayName()), Theme.TEXT, "font: bold");
            String from = u.current().version != null ? u.current().version : u.current().fileName();
            String to = u.replacement().version != null ? u.replacement().version : u.replacement().fileName();
            JLabel change = Theme.label(from + "  →  " + to, Theme.GREEN, "font: -1");
            text.add(name);
            text.add(Box.createVerticalStrut(2));
            text.add(change);
            card.add(text, BorderLayout.CENTER);
            rows.add(card);
            rows.add(Box.createVerticalStrut(8));
        }
        JPanel holder = new JPanel(new BorderLayout());
        holder.setOpaque(false);
        holder.add(rows, BorderLayout.NORTH);
        JScrollPane sp = new JScrollPane(holder);
        sp.setBorder(null);
        Theme.clear(sp);
        sp.getVerticalScrollBar().setUnitIncrement(24);

        List<Modrinth.Update> result = new ArrayList<>();
        JButton apply = Theme.primary("Actualizar seleccionados");
        Ui.style(apply, "margin: 6,16,6,16");
        apply.addActionListener(e -> {
            for (int i = 0; i < updates.size(); i++) if (checks.get(i).isSelected()) result.add(updates.get(i));
            d.dispose();
        });
        JButton cancel = Theme.outline("Cancelar");
        cancel.addActionListener(e -> d.dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        buttons.setOpaque(false);
        buttons.add(cancel);
        buttons.add(apply);

        JPanel content = new Starfield(new BorderLayout(0, 12));
        content.setBorder(BorderFactory.createEmptyBorder(16, 18, 14, 18));
        content.add(Theme.label(updates.size() + (updates.size() == 1 ? " archivo tiene" : " archivos tienen")
                + " una versión más nueva en Modrinth:", Theme.TEXT, "font: +1 bold"), BorderLayout.NORTH);
        content.add(sp, BorderLayout.CENTER);
        content.add(buttons, BorderLayout.SOUTH);
        d.setContentPane(content);
        d.setSize(620, Math.min(640, 160 + updates.size() * 64));
        d.setLocationRelativeTo(owner);
        d.setVisible(true);
        return result;
    }
}
