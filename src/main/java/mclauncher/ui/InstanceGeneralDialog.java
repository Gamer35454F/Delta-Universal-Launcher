package mclauncher.ui;

import mclauncher.db.InstanceRepository;
import mclauncher.loader.LoaderVersions;
import mclauncher.model.Instance;
import mclauncher.model.LoaderType;
import mclauncher.model.PackFile;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingWorker;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/** Nombre, versión de Minecraft, loader y opciones de una instancia (crear o editar). */
final class InstanceGeneralDialog extends JDialog {
    private final Instance inst;
    private final boolean isNew;
    /** Al crearla se puede dejar oculta; después se cambia desde su página. */
    private final boolean canHide;
    private boolean ok;

    private final JTextField nameField = new JTextField();
    private final JTextArea descArea = new JTextArea(3, 20);
    private final JComboBox<String> mcCombo = new JComboBox<>();
    private final JComboBox<LoaderType> loaderCombo = new JComboBox<>(LoaderType.values());
    private final JComboBox<String> loaderVersionCombo = new JComboBox<>();
    private final JButton reloadVersionsBtn = new JButton("↻");
    private final JSpinner ramSpinner = new JSpinner(new SpinnerNumberModel(0, 0, 65536, 512));
    private final JTextField cleanField = new JTextField();
    private final JCheckBox cleanAll = new JCheckBox("Mods, resource packs y shaders");
    private final JTextField jvmField = new JTextField();
    private final JCheckBox hiddenCheck = new JCheckBox("Que solo la vean los administradores hasta que la publique");
    private final JLabel busyLabel = new JLabel(" ");

    InstanceGeneralDialog(Window owner, InstanceRepository repo, Instance inst, boolean isNew) {
        super(owner, isNew ? "Nueva instancia" : "Ajustes de la instancia", ModalityType.APPLICATION_MODAL);
        this.inst = inst;
        this.isNew = isNew;
        this.canHide = isNew && repo instanceof mclauncher.db.VaultRepository;

        JPanel content = new Starfield(new BorderLayout(0, 12));
        content.setBorder(BorderFactory.createEmptyBorder(16, 18, 14, 18));
        content.add(buildForm(), BorderLayout.CENTER);
        content.add(buildButtons(), BorderLayout.SOUTH);
        Theme.seeThrough(content);
        setContentPane(content);
        pack();
        setSize(Math.max(getWidth(), 720), getHeight());
        setLocationRelativeTo(owner);

        loadMcVersions();
        loadLoaderVersions();
    }

    boolean showDialog() {
        setVisible(true);
        return ok;
    }

    private JPanel buildForm() {
        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(5, 4, 5, 4);
        c.fill = GridBagConstraints.HORIZONTAL;

        nameField.setText(inst.name == null ? "" : inst.name);
        descArea.setText(inst.description == null ? "" : inst.description);
        descArea.setLineWrap(true);
        descArea.setWrapStyleWord(true);
        mcCombo.setEditable(true);
        mcCombo.setSelectedItem(inst.mcVersion);
        loaderCombo.setSelectedItem(inst.loader == null ? LoaderType.VANILLA : inst.loader);
        loaderVersionCombo.setEditable(true);
        loaderVersionCombo.setSelectedItem(inst.loaderVersion);
        ramSpinner.setValue(inst.recommendedRamMb);
        cleanAll.setSelected(mclauncher.install.CleanFolders.all(inst));
        cleanAll.setOpaque(false);
        cleanAll.setToolTipText("Al instalar o reparar, en mods, resourcepacks y shaderpacks se quitan los archivos que no sean del pack "
                + "(se guarda copia en .launcher/backup, las 3 últimas). Los ajustes del juego y de los mods (config...) no se tocan.");
        cleanField.setText(String.join(", ", inst.cleanFolders.stream().filter(s -> !"*".equals(s)).toList()));
        cleanField.setToolTipText("Carpetas donde se quita lo que no sea del pack (se guarda copia en .launcher/backup)");
        cleanField.putClientProperty("JTextField.placeholderText", "p. ej. kubejs (config nunca se limpia)");
        cleanField.setEnabled(!cleanAll.isSelected());
        cleanAll.addActionListener(e -> cleanField.setEnabled(!cleanAll.isSelected()));
        jvmField.setText(inst.extraJvmArgs == null ? "" : inst.extraJvmArgs);
        jvmField.putClientProperty("JTextField.placeholderText", "Opcional, p. ej. -XX:+UseG1GC");

        loaderCombo.addActionListener(e -> loadLoaderVersions());
        mcCombo.addActionListener(e -> {
            if ("comboBoxChanged".equals(e.getActionCommand())) loadLoaderVersions();
        });
        reloadVersionsBtn.setToolTipText("Recargar versiones del loader");
        reloadVersionsBtn.addActionListener(e -> loadLoaderVersions());

        int y = 0;
        addRow(form, c, y++, "Nombre", nameField);
        JScrollPane descScroll = new JScrollPane(descArea);
        descScroll.setPreferredSize(new Dimension(100, 64));
        addRow(form, c, y++, "Descripción", descScroll);

        JPanel versions = new JPanel(new GridBagLayout());
        GridBagConstraints v = new GridBagConstraints();
        v.insets = new Insets(0, 0, 0, 8);
        v.fill = GridBagConstraints.HORIZONTAL;
        v.weightx = 0.3;
        versions.add(mcCombo, v);
        v.weightx = 0;
        versions.add(new JLabel("Loader"), v);
        v.weightx = 0.2;
        versions.add(loaderCombo, v);
        v.weightx = 0;
        versions.add(new JLabel("Versión"), v);
        v.weightx = 0.5;
        versions.add(loaderVersionCombo, v);
        v.weightx = 0;
        v.insets = new Insets(0, 0, 0, 0);
        versions.add(reloadVersionsBtn, v);
        addRow(form, c, y++, "Minecraft", versions);

        JPanel extra = new JPanel(new GridBagLayout());
        GridBagConstraints x = new GridBagConstraints();
        x.insets = new Insets(0, 0, 0, 8);
        x.fill = GridBagConstraints.HORIZONTAL;
        extra.add(ramSpinner, x);
        extra.add(new JLabel("MB (0 = la del jugador)"), x);
        addRow(form, c, y++, "RAM recomendada", extra);
        JPanel cleanRow = new JPanel(new GridBagLayout());
        cleanRow.setOpaque(false);
        GridBagConstraints k = new GridBagConstraints();
        k.insets = new Insets(0, 0, 0, 8);
        cleanRow.add(cleanAll, k);
        k.weightx = 1;
        k.fill = GridBagConstraints.HORIZONTAL;
        k.insets = new Insets(0, 0, 0, 0);
        cleanRow.add(cleanField, k);
        addRow(form, c, y++, "Carpetas limpias", cleanRow);
        addRow(form, c, y++, "Args. JVM extra", jvmField);
        hiddenCheck.setOpaque(false);
        hiddenCheck.setSelected(inst.hidden);
        if (canHide) addRow(form, c, y++, "Oculta", hiddenCheck);
        c.gridy = y;
        c.gridx = 1;
        form.add(Ui.style(busyLabel, "foreground: $Label.disabledForeground; font: -1"), c);
        return form;
    }

    private static void addRow(JPanel form, GridBagConstraints c, int y, String label, java.awt.Component comp) {
        c.gridy = y;
        c.gridx = 0;
        c.weightx = 0;
        form.add(new JLabel(label), c);
        c.gridx = 1;
        c.weightx = 1;
        form.add(comp, c);
    }

    private JPanel buildButtons() {
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        JButton cancel = Theme.outline("Cancelar");
        JButton save = Theme.primary(isNew ? "Crear instancia" : "Guardar");
        Ui.style(save, "margin: 6,16,6,16");
        cancel.addActionListener(e -> dispose());
        save.addActionListener(e -> save());
        right.add(cancel);
        right.add(save);
        getRootPane().setDefaultButton(save);
        return right;
    }

    private String mcVersion() {
        Object o = mcCombo.getEditor().getItem();
        return o == null ? "" : o.toString().trim();
    }

    private String loaderVersion() {
        Object o = loaderVersionCombo.getEditor().getItem();
        return o == null ? "" : o.toString().trim();
    }

    private void loadMcVersions() {
        String current = mcVersion();
        async("Cargando versiones de Minecraft...", LoaderVersions::minecraftReleases, list -> {
            mcCombo.removeAllItems();
            for (String s : list) mcCombo.addItem(s);
            mcCombo.setSelectedItem(current);
        });
    }

    private void loadLoaderVersions() {
        LoaderType type = (LoaderType) loaderCombo.getSelectedItem();
        boolean vanilla = type == null || type == LoaderType.VANILLA;
        loaderVersionCombo.setEnabled(!vanilla);
        reloadVersionsBtn.setEnabled(!vanilla);
        if (vanilla) return;
        String mc = mcVersion();
        String current = loaderVersion();
        if (mc.isEmpty()) return;
        async("Cargando versiones de " + type.display() + " para " + mc + "...", () -> LoaderVersions.forLoader(type, mc), list -> {
            loaderVersionCombo.removeAllItems();
            for (String s : list) loaderVersionCombo.addItem(s);
            if (!current.isEmpty() && list.contains(current)) loaderVersionCombo.setSelectedItem(current);
            else if (!list.isEmpty()) loaderVersionCombo.setSelectedIndex(0);
            else loaderVersionCombo.setSelectedItem(current);
            busyLabel.setText(list.isEmpty() ? "No hay versiones de " + type.display() + " para " + mc : " ");
        });
    }

    private void save() {
        String name = nameField.getText().trim();
        String mc = mcVersion();
        LoaderType loader = (LoaderType) loaderCombo.getSelectedItem();
        String lv = loaderVersion();
        if (name.isEmpty()) { Ui.error(this, "Falta información", "Ponle un nombre a la instancia."); return; }
        if (mc.isEmpty()) { Ui.error(this, "Falta información", "Elige la versión de Minecraft."); return; }
        if (loader != LoaderType.VANILLA && lv.isEmpty()) {
            Ui.error(this, "Falta información", "Elige la versión de " + loader.display() + ".");
            return;
        }
        inst.name = name;
        inst.description = descArea.getText().trim();
        inst.mcVersion = mc;
        inst.loader = loader;
        inst.loaderVersion = loader == LoaderType.VANILLA ? "" : lv;
        inst.recommendedRamMb = (Integer) ramSpinner.getValue();
        inst.extraJvmArgs = jvmField.getText().trim();
        List<String> clean = new ArrayList<>();
        if (cleanAll.isSelected()) clean.add(mclauncher.install.CleanFolders.ALL);
        for (String s : cleanField.getText().split(",")) {
            String n = PackFile.normalizePath(s);
            if (n != null) clean.add(n);
        }
        inst.cleanFolders = clean;
        if (canHide) inst.hidden = hiddenCheck.isSelected();
        ok = true;
        dispose();
    }

    private <T> void async(String label, Callable<T> work, Consumer<T> done) {
        busyLabel.setText(label);
        new SwingWorker<T, Void>() {
            @Override protected T doInBackground() throws Exception { return work.call(); }

            @Override protected void done() {
                try {
                    T value = get();
                    busyLabel.setText(" ");
                    done.accept(value);
                } catch (Exception e) {
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    busyLabel.setText("Sin conexión: " + cause.getMessage());
                }
            }
        }.execute();
    }
}
