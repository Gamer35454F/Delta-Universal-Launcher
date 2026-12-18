package mclauncher.ui;

import mclauncher.model.Instance;
import mclauncher.model.Settings;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSlider;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.lang.management.ManagementFactory;

/** Ajustes de una instancia en esta PC: RAM, argumentos de Java y resolución. */
public class InstanceSettingsDialog extends JDialog {
    private final Instance inst;
    private final Settings.LocalInstance local;
    private boolean saved;

    private final JSlider ramSlider;
    private final JLabel ramLabel = new JLabel();
    private final JTextField jvmField = new JTextField(32);
    private final JSpinner widthSpinner = new JSpinner(new SpinnerNumberModel(0, 0, 7680, 10));
    private final JSpinner heightSpinner = new JSpinner(new SpinnerNumberModel(0, 0, 4320, 10));

    public InstanceSettingsDialog(JFrame owner, Instance inst, Settings settings) {
        super(owner, "Ajustes de " + inst.name, true);
        this.inst = inst;
        this.local = settings.local(inst.id);

        long totalMb = totalMemoryMb();
        int maxGb = (int) Math.max(4, Math.min(64, totalMb > 0 ? totalMb / 1024 : 16));
        int currentMb = settings.ramFor(inst);
        ramSlider = new JSlider(1, maxGb * 2, Math.max(1, Math.min(maxGb * 2, Math.round(currentMb / 512f))));
        ramSlider.setMajorTickSpacing(2);
        ramSlider.setPaintTicks(true);
        ramSlider.addChangeListener(e -> updateRamLabel());
        updateRamLabel();
        jvmField.setText(local.jvmArgs == null ? "" : local.jvmArgs);
        jvmField.putClientProperty("JTextField.placeholderText", "Opcional, p. ej. -XX:+UseG1GC");
        widthSpinner.setValue(local.width);
        heightSpinner.setValue(local.height);

        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createEmptyBorder(18, 18, 8, 18));
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(6, 6, 6, 6);
        c.anchor = GridBagConstraints.WEST;
        c.fill = GridBagConstraints.HORIZONTAL;

        c.gridy = 0; c.gridx = 0; form.add(Ui.style(new JLabel("Memoria RAM"), "font: bold"), c);
        c.gridx = 1; c.weightx = 1; form.add(ramSlider, c);
        c.gridx = 2; c.weightx = 0; form.add(Ui.style(ramLabel, "font: +2 bold"), c);

        String hint = (inst.recommendedRamMb > 0 ? "Recomendada para esta instancia: " + gb(inst.recommendedRamMb) + ".  " : "")
                + (totalMb > 0 ? "Tu PC tiene " + gb((int) totalMb) + "." : "");
        c.gridy = 1; c.gridx = 1; c.gridwidth = 2;
        form.add(Ui.style(new JLabel(hint), "foreground: $Label.disabledForeground; font: -1"), c);
        c.gridwidth = 1;

        c.gridy = 2; c.gridx = 0; form.add(Ui.style(new JLabel("Argumentos de Java"), "font: bold"), c);
        c.gridx = 1; c.gridwidth = 2; form.add(jvmField, c);
        c.gridwidth = 1;

        JPanel res = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        res.add(widthSpinner);
        res.add(new JLabel("×"));
        res.add(heightSpinner);
        res.add(Ui.style(new JLabel("(0 × 0 = la del launcher oficial)"), "foreground: $Label.disabledForeground; font: -1"));
        c.gridy = 3; c.gridx = 0; form.add(Ui.style(new JLabel("Resolución"), "font: bold"), c);
        c.gridx = 1; c.gridwidth = 2; form.add(res, c);
        c.gridwidth = 1;

        c.gridy = 4; c.gridx = 1; c.gridwidth = 2;
        form.add(Ui.style(new JLabel("<html>Se aplican al perfil del launcher oficial. En Modrinth, CurseForge o Prism<br>"
                        + "la RAM se ajusta en ese launcher.</html>"),
                "foreground: $Label.disabledForeground; font: -1"), c);

        JPanel buttons = new JPanel(new BorderLayout());
        buttons.setBorder(BorderFactory.createEmptyBorder(6, 18, 14, 18));
        JButton reset = Theme.outline("Valores recomendados");
        reset.addActionListener(e -> {
            int rec = inst.recommendedRamMb > 0 ? inst.recommendedRamMb : 4096;
            ramSlider.setValue(Math.max(1, Math.min(ramSlider.getMaximum(), Math.round(rec / 512f))));
            jvmField.setText("");
            widthSpinner.setValue(0);
            heightSpinner.setValue(0);
        });
        buttons.add(reset, BorderLayout.WEST);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        JButton cancel = Theme.outline("Cancelar");
        JButton ok = Theme.primary("Guardar");
        cancel.addActionListener(e -> dispose());
        ok.addActionListener(e -> save());
        right.add(cancel);
        right.add(ok);
        buttons.add(right, BorderLayout.EAST);
        getRootPane().setDefaultButton(ok);

        JPanel root = new Starfield(new BorderLayout());
        root.add(form, BorderLayout.CENTER);
        root.add(buttons, BorderLayout.SOUTH);
        Theme.seeThrough(root);
        setContentPane(root);
        pack();
        setMinimumSize(getSize());
        setLocationRelativeTo(owner);
    }

    public boolean showDialog() {
        setVisible(true);
        return saved;
    }

    private void updateRamLabel() {
        ramLabel.setText(gb(ramSlider.getValue() * 512));
    }

    private static String gb(int mb) {
        double g = mb / 1024.0;
        return (g == Math.floor(g) ? String.valueOf((int) g) : String.format("%.1f", g)) + " GB";
    }

    private void save() {
        int mb = ramSlider.getValue() * 512;
        int rec = inst.recommendedRamMb > 0 ? inst.recommendedRamMb : 4096;
        local.ramMb = mb == rec ? 0 : mb;
        local.jvmArgs = jvmField.getText().trim();
        int w = (Integer) widthSpinner.getValue(), h = (Integer) heightSpinner.getValue();
        local.width = w > 0 && h > 0 ? w : 0;
        local.height = w > 0 && h > 0 ? h : 0;
        saved = true;
        dispose();
    }

    static long totalMemoryMb() {
        try {
            var os = ManagementFactory.getOperatingSystemMXBean();
            if (os instanceof com.sun.management.OperatingSystemMXBean sun) return sun.getTotalMemorySize() / (1024 * 1024);
        } catch (Throwable ignored) {
            // no disponible
        }
        return 0;
    }
}
