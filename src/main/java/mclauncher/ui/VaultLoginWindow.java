package mclauncher.ui;

import mclauncher.model.Settings;
import mclauncher.model.SettingsStore;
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
import javax.swing.JPasswordField;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.Arrays;

/**
 * Inicio de sesión del jugador al abrir el launcher (modo bóveda). Con el usuario y la contraseña que dio el
 * organizador se descifra la clave del contenido; sin ellos no se puede ver ni instalar nada.
 */
public final class VaultLoginWindow {
    private VaultLoginWindow() {}

    public static void show(VaultContext ctx, Settings settings, mclauncher.db.VaultRepository published, Runnable onDone) {
        JFrame f = new JFrame("Iniciar sesión");
        f.setIconImages(Logo.windowIcons());
        f.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        f.addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) { System.exit(0); }
        });

        CardLayout cards = new CardLayout();
        JPanel body = new JPanel(cards);
        body.setOpaque(false);

        // --- cargando / error / sin contenido
        JLabel info = new JLabel("Conectando con el servidor de contenido…");
        info.setForeground(Theme.MUTED);
        JButton retry = Theme.outline("Reintentar");
        JButton cont = Theme.primary("Configurar");
        JPanel infoButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        infoButtons.setOpaque(false);
        infoButtons.add(retry);
        infoButtons.add(cont);
        retry.setVisible(false);
        cont.setVisible(false);
        JPanel infoPanel = column(info, Box.createVerticalStrut(16), infoButtons);
        body.add(infoPanel, "info");

        // --- formulario
        JTextField user = new JTextField(settings.vaultUser == null ? "" : settings.vaultUser);
        JPasswordField pass = new JPasswordField();
        Ui.style(pass, "showRevealButton: true");
        JLabel error = new JLabel(" ");
        error.setForeground(Theme.RED);
        JButton enter = Theme.primary("Entrar");
        JPanel form = column(field("Usuario", user), field("Contraseña", pass), error);
        body.add(form, "form");

        JButton exit = Theme.outline("Salir");
        exit.addActionListener(e -> System.exit(0));
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        buttons.setOpaque(false);
        buttons.add(exit);
        buttons.add(enter);
        enter.setVisible(false);

        JPanel root = new Starfield(new BorderLayout());
        JPanel header = new JPanel(new BorderLayout(16, 0));
        header.setOpaque(false);
        header.setBorder(BorderFactory.createEmptyBorder(28, 32, 18, 32));
        header.add(new JLabel(Logo.icon(52)), BorderLayout.WEST);
        JPanel titles = new JPanel();
        titles.setOpaque(false);
        titles.setLayout(new BoxLayout(titles, BoxLayout.Y_AXIS));
        titles.add(Ui.style(new JLabel("Iniciar sesión"), "font: +12 bold"));
        JLabel sub = new JLabel("Usa el usuario y la contraseña que te dio el organizador.");
        sub.setForeground(Theme.MUTED);
        titles.add(sub);
        header.add(titles, BorderLayout.CENTER);
        body.setBorder(BorderFactory.createEmptyBorder(0, 32, 0, 32));
        buttons.setBorder(BorderFactory.createEmptyBorder(10, 32, 24, 32));
        root.add(header, BorderLayout.NORTH);
        root.add(body, BorderLayout.CENTER);
        root.add(buttons, BorderLayout.SOUTH);
        f.setContentPane(root);
        f.getRootPane().setDefaultButton(enter);
        f.setSize(520, 400);
        f.setResizable(false);
        f.setLocationRelativeTo(null);

        int[] failures = {0};
        long[] lockedUntil = {0};

        Runnable[] load = new Runnable[1];
        load[0] = () -> {
            info.setText("Conectando con el servidor de contenido…");
            retry.setVisible(false);
            cont.setVisible(false);
            enter.setVisible(false);
            cards.show(body, "info");
            Thread t = new Thread(() -> {
                try {
                    Vault v = Vault.open(ctx.store);
                    SwingUtilities.invokeLater(() -> {
                        ctx.vault = v;
                        if (!v.initialized()) {
                            info.setText("<html><div style='width:380px'>Todavía no hay contenido en GitHub. Si eres el "
                                    + "propietario, pulsa Configurar para crearlo.</div></html>");
                            cont.setVisible(true);
                        } else {
                            cards.show(body, "form");
                            enter.setVisible(true);
                            (user.getText().isBlank() ? user : pass).requestFocusInWindow();
                        }
                    });
                } catch (Exception e) {
                    SwingUtilities.invokeLater(() -> {
                        info.setText("<html><div style='width:380px'>No se pudo conectar: " + escape(e.getMessage())
                                + "</div></html>");
                        retry.setVisible(true);
                    });
                }
            }, "abrir-boveda");
            t.setDaemon(true);
            t.start();
        };
        retry.addActionListener(e -> load[0].run());
        cont.addActionListener(e -> {
            if (!VaultAdminUi.firstSetup(f, ctx)) return;
            try {
                VaultAdminUi.busy(f, "Descargando las instancias…", published::refresh);
            } catch (Exception ex) {
                // se reintentará desde el launcher
            }
            f.dispose();
            onDone.run();
        });

        enter.addActionListener(e -> {
            long wait = lockedUntil[0] - System.currentTimeMillis();
            if (wait > 0) {
                error.setText("Demasiados intentos. Espera " + ((wait + 999) / 1000) + " s.");
                return;
            }
            String name = user.getText().trim();
            char[] pw = pass.getPassword();
            enter.setEnabled(false);
            error.setForeground(Theme.MUTED);
            error.setText("Comprobando…");
            Thread t = new Thread(() -> {
                Vault.Unlocked u = null;
                String problem = null;
                try {
                    u = ctx.vault.unlock(name, pw);
                    if (u == null) problem = "Usuario o contraseña incorrectos.";
                    else {
                        ctx.unlocked = u;
                        SwingUtilities.invokeLater(() -> error.setText("Descargando la lista de instancias…"));
                        published.refresh();
                    }
                } catch (Exception ex) {
                    ctx.unlocked = null;
                    u = null;
                    problem = ex.getMessage();
                } finally {
                    Arrays.fill(pw, '\0');
                }
                Vault.Unlocked ok = u;
                String msg = problem;
                SwingUtilities.invokeLater(() -> {
                    enter.setEnabled(true);
                    if (ok != null) {
                        settings.vaultUser = name;
                        try {
                            SettingsStore.save(settings);
                        } catch (Exception ignored) {
                            // solo se recuerda el usuario
                        }
                        f.dispose();
                        onDone.run();
                    } else {
                        failures[0]++;
                        if (failures[0] >= 3) lockedUntil[0] = System.currentTimeMillis() + Math.min(60, 5L << (failures[0] - 3)) * 1000;
                        error.setForeground(Theme.RED);
                        error.setText(msg);
                        pass.setText("");
                        pass.requestFocusInWindow();
                    }
                });
            }, "abrir-cuenta");
            t.setDaemon(true);
            t.start();
        });

        f.setVisible(true);
        load[0].run();
    }

    private static String escape(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static JPanel column(Component... cs) {
        JPanel p = new JPanel();
        p.setOpaque(false);
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        for (Component c : cs) {
            if (c instanceof JComponent j) j.setAlignmentX(Component.LEFT_ALIGNMENT);
            p.add(c);
        }
        return p;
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
