package mclauncher.ui;

import mclauncher.model.Settings;
import mclauncher.vault.Vault;
import mclauncher.vault.VaultContext;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;

/**
 * Al abrir el launcher (modo GitHub): descarga la lista de instancias y entra solo, sin cuenta. Los jugadores no
 * inician sesión; las cuentas (usuario y contraseña) son solo para administrar, desde el botón de la cuenta.
 * Si el contenido aún no existe en GitHub, el propietario lo crea aquí con «Configurar».
 */
public final class VaultLoginWindow {
    private VaultLoginWindow() {}

    public static void show(VaultContext ctx, Settings settings, mclauncher.db.VaultRepository published, Runnable onDone) {
        JFrame f = new JFrame("Instance Launcher");
        f.setIconImages(Logo.windowIcons());
        f.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        f.addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) { System.exit(0); }
        });

        JLabel info = new JLabel("Cargando las instancias…");
        info.setForeground(Theme.MUTED);
        JButton retry = Theme.outline("Reintentar");
        JButton setup = Theme.primary("Configurar");
        JButton exit = Theme.outline("Salir");
        exit.addActionListener(e -> System.exit(0));
        retry.setVisible(false);
        setup.setVisible(false);
        exit.setVisible(false);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        buttons.setOpaque(false);
        buttons.add(exit);
        buttons.add(retry);
        buttons.add(setup);

        JPanel root = new Starfield(new BorderLayout());
        JPanel header = new JPanel(new BorderLayout(16, 0));
        header.setOpaque(false);
        header.setBorder(BorderFactory.createEmptyBorder(28, 32, 18, 32));
        header.add(new JLabel(Logo.icon(52)), BorderLayout.WEST);
        JPanel titles = new JPanel();
        titles.setOpaque(false);
        titles.setLayout(new BoxLayout(titles, BoxLayout.Y_AXIS));
        titles.add(Ui.style(new JLabel("Instance Launcher"), "font: +12 bold"));
        titles.add(info);
        header.add(titles, BorderLayout.CENTER);
        buttons.setBorder(BorderFactory.createEmptyBorder(10, 32, 24, 32));
        root.add(header, BorderLayout.NORTH);
        root.add(Box.createVerticalGlue(), BorderLayout.CENTER);
        root.add(buttons, BorderLayout.SOUTH);
        f.setContentPane(root);
        f.setSize(520, 230);
        f.setResizable(false);
        f.setLocationRelativeTo(null);

        Runnable[] load = new Runnable[1];
        load[0] = () -> {
            info.setText("Cargando las instancias…");
            retry.setVisible(false);
            setup.setVisible(false);
            exit.setVisible(false);
            Thread t = new Thread(() -> {
                try {
                    Vault v = Vault.open(ctx.store);
                    if (!v.initialized()) {
                        // Un repositorio privado sin token de lectura parece vacío: no ofrecer «Configurar» por error.
                        String problem = ctx.store.accessProblem();
                        if (problem != null) throw new java.io.IOException(problem);
                        SwingUtilities.invokeLater(() -> {
                            ctx.vault = v;
                            info.setText("<html><div style='width:360px'>Todavía no hay contenido en GitHub. Si eres el "
                                    + "propietario, pulsa Configurar para crearlo.</div></html>");
                            setup.setVisible(true);
                            exit.setVisible(true);
                            f.setSize(520, 260);
                        });
                        return;
                    }
                    ctx.vault = v;
                    // Sin cuenta: el contenido se abre con la llave del launcher.
                    ctx.unlocked = v.unlockPublic();
                    if (ctx.unlocked != null) {
                        try {
                            published.refresh();
                        } catch (Exception ignored) {
                            // se reintenta desde la ventana principal
                        }
                    }
                    // Token de lectura caducado (o repositorio ya no accesible): se ve la última copia guardada; se avisa.
                    String stale = ctx.store.accessProblem();
                    SwingUtilities.invokeLater(() -> {
                        if (stale != null) {
                            javax.swing.JOptionPane.showMessageDialog(f, stale + "\nSe muestra la última copia guardada en este PC.",
                                    "Instancias", javax.swing.JOptionPane.WARNING_MESSAGE);
                        }
                        f.dispose();
                        onDone.run();
                    });
                } catch (Exception e) {
                    SwingUtilities.invokeLater(() -> {
                        info.setText("<html><div style='width:360px'>No se pudo conectar: " + escape(e.getMessage()) + "</div></html>");
                        retry.setVisible(true);
                        exit.setVisible(true);
                        f.setSize(520, 260);
                    });
                }
            }, "abrir-contenido");
            t.setDaemon(true);
            t.start();
        };
        retry.addActionListener(e -> load[0].run());
        setup.addActionListener(e -> {
            if (!VaultAdminUi.firstSetup(f, ctx)) return;
            try {
                VaultAdminUi.busy(f, "Descargando las instancias…", published::refresh);
            } catch (Exception ex) {
                // se reintentará desde el launcher
            }
            f.dispose();
            onDone.run();
        });

        f.setVisible(true);
        load[0].run();
    }

    private static String escape(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    static JComponent field(String label, JComponent input) {
        JPanel p = new JPanel(new BorderLayout(0, 6));
        p.setOpaque(false);
        JLabel l = new JLabel(label);
        l.setForeground(Theme.MUTED);
        p.add(l, BorderLayout.NORTH);
        input.setPreferredSize(new Dimension(420, 36));
        p.add(input, BorderLayout.CENTER);
        p.setBorder(BorderFactory.createEmptyBorder(0, 0, 12, 0));
        p.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.setMaximumSize(new Dimension(Integer.MAX_VALUE, 70));
        return p;
    }
}
