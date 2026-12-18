package mclauncher.ui;

import mclauncher.vault.AdminSession;
import mclauncher.vault.GitHubStore;
import mclauncher.vault.Vault;
import mclauncher.vault.VaultContext;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Desktop;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.StringSelection;
import java.net.URI;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** Pantallas de administración del contenido: entrar, cuentas, token de GitHub y primera configuración. */
final class VaultAdminUi {
    private VaultAdminUi() {}

    /** Página de GitHub para crear el token de escritura (fine-grained). */
    static final String TOKEN_PAGE = "https://github.com/settings/personal-access-tokens/new";

    // ------------------------------------------------------------------ utilidades

    /** Ejecuta {@code work} fuera de la interfaz mostrando un aviso; devuelve el resultado o lanza su error. */
    /** Trabajo largo que va contando por dónde va. */
    interface Progress<T> {
        T run(java.util.function.Consumer<String> status) throws Exception;
    }

    static <T> T busy(Window owner, String text, Callable<T> work) throws Exception {
        return busy(owner, text, status -> work.call());
    }

    static <T> T busy(Window owner, String text, Progress<T> work) throws Exception {
        JDialog d = new JDialog(owner, "Un momento", Dialog.ModalityType.APPLICATION_MODAL);
        d.setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
        JLabel l = new JLabel(text);
        java.util.function.Consumer<String> status = s -> SwingUtilities.invokeLater(() -> {
            l.setText(s);
            if (d.isShowing() && d.getPreferredSize().width > d.getWidth()) {
                d.pack();
                d.setLocationRelativeTo(owner);
            }
        });
        l.setBorder(BorderFactory.createEmptyBorder(24, 30, 24, 30));
        JPanel root = new Starfield(new BorderLayout());
        root.add(l);
        Theme.seeThrough(root);
        d.setContentPane(root);
        d.pack();
        d.setMinimumSize(new Dimension(360, d.getHeight()));
        d.setLocationRelativeTo(owner);
        AtomicReference<T> result = new AtomicReference<>();
        AtomicReference<Exception> error = new AtomicReference<>();
        AtomicBoolean finished = new AtomicBoolean();
        Thread t = new Thread(() -> {
            try {
                result.set(work.run(status));
            } catch (Exception e) {
                error.set(e);
            } finally {
                finished.set(true);
                SwingUtilities.invokeLater(d::dispose);
            }
        }, "vault-admin");
        t.setDaemon(true);
        t.start();
        if (!finished.get()) d.setVisible(true);
        if (error.get() != null) throw error.get();
        return result.get();
    }

    static void error(Component parent, String title, Exception e) {
        String msg = e.getMessage() == null ? e.toString() : e.getMessage();
        JOptionPane.showMessageDialog(parent, msg, title, JOptionPane.ERROR_MESSAGE);
    }

    private static JDialog dialog(Window owner, String title, String heading, String desc, JComponent center, JComponent buttons) {
        JDialog d = new JDialog(owner, title, Dialog.ModalityType.APPLICATION_MODAL);
        JPanel top = new JPanel();
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        top.setBorder(BorderFactory.createEmptyBorder(24, 28, 12, 28));
        JLabel h = Ui.style(new JLabel(heading), "font: +8 bold");
        h.setAlignmentX(Component.LEFT_ALIGNMENT);
        top.add(h);
        if (desc != null) {
            top.add(Box.createVerticalStrut(6));
            JLabel dl = new JLabel("<html><div style='width:400px'>" + desc + "</div></html>");
            dl.setForeground(Theme.MUTED);
            dl.setAlignmentX(Component.LEFT_ALIGNMENT);
            top.add(dl);
        }
        JPanel root = new Starfield(new BorderLayout());
        root.add(top, BorderLayout.NORTH);
        if (center != null) {
            JPanel wrap = new JPanel(new BorderLayout());
            wrap.setBorder(BorderFactory.createEmptyBorder(0, 28, 0, 28));
            wrap.add(center);
            root.add(wrap, BorderLayout.CENTER);
        }
        buttons.setBorder(BorderFactory.createEmptyBorder(14, 20, 18, 20));
        root.add(buttons, BorderLayout.SOUTH);
        Theme.seeThrough(root);
        d.setContentPane(root);
        return d;
    }

    private static JPanel row(JComponent... cs) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        for (JComponent c : cs) p.add(c);
        return p;
    }

    private static JPanel column(Component... cs) {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        for (Component c : cs) {
            if (c instanceof JComponent j) j.setAlignmentX(Component.LEFT_ALIGNMENT);
            p.add(c);
        }
        return p;
    }

    private static JPasswordField secret() {
        JPasswordField p = new JPasswordField();
        Ui.style(p, "showRevealButton: true");
        return p;
    }

    private static void show(JDialog d, Window owner) {
        d.pack();
        d.setResizable(false);
        d.setLocationRelativeTo(owner);
        d.setVisible(true);
    }

    /** Contraseña aleatoria fácil de dictar: 12 caracteres sin letras que se confundan (unos 60 bits). */
    static String generatePassword() {
        String alphabet = "abcdefghjkmnpqrstuvwxyz23456789";
        SecureRandom r = new SecureRandom();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 12; i++) {
            if (i > 0 && i % 4 == 0) sb.append('-');
            sb.append(alphabet.charAt(r.nextInt(alphabet.length())));
        }
        return sb.toString();
    }

    private static void openTokenPage(Component parent) {
        try {
            Desktop.getDesktop().browse(URI.create(TOKEN_PAGE));
        } catch (Exception e) {
            JOptionPane.showMessageDialog(parent, "Abre en tu navegador:\n" + TOKEN_PAGE, "Token de GitHub", JOptionPane.INFORMATION_MESSAGE);
        }
    }

    private static String tokenHelp(VaultContext ctx) {
        return "En GitHub crea un <b>fine-grained token</b>: <i>Repository access</i> → <i>Only select repositories</i> → <b>"
                + ctx.cfg.fullName() + "</b>; <i>Permissions</i> → <b>Contents: Read and write</b>. Pon la caducidad más larga "
                + "que permita. Se guarda cifrado: solo los administradores pueden usarlo, desde el launcher.";
    }

    // ------------------------------------------------------------------ entrar como administrador

    private static int failures;
    private static long lockedUntil;

    /** Usuario y contraseña de una cuenta de administrador. Devuelve la sesión o null. */
    static AdminSession adminLogin(Window owner, VaultContext ctx) {
        JTextField user = new JTextField();
        JPasswordField pass = secret();
        JLabel error = new JLabel(" ");
        error.setForeground(Theme.RED);
        JButton cancel = Theme.outline("Cancelar");
        JButton ok = Theme.primary("Entrar");
        JDialog d = dialog(owner, "Administrar", "Entrar como administrador",
                "Con una cuenta de administrador puedes crear, editar y borrar instancias y gestionar cuentas. "
                        + "La sesión se cierra sola tras 5 minutos sin actividad.",
                column(VaultLoginWindow.field("Usuario", user), VaultLoginWindow.field("Contraseña", pass), error), row(cancel, ok));
        AtomicReference<AdminSession> result = new AtomicReference<>();
        cancel.addActionListener(e -> d.dispose());
        ok.addActionListener(e -> {
            long wait = lockedUntil - System.currentTimeMillis();
            if (wait > 0) {
                error.setText("Demasiados intentos. Espera " + ((wait + 999) / 1000) + " s.");
                return;
            }
            char[] pw = pass.getPassword();
            String name = user.getText().trim();
            try {
                AdminSession s = busy(d, "Comprobando…", () -> {
                    try {
                        return AdminSession.login(ctx.cfg, ctx.vault, name, pw);
                    } finally {
                        Arrays.fill(pw, '\0');
                    }
                });
                if (s == null) {
                    failures++;
                    if (failures >= 3) lockedUntil = System.currentTimeMillis() + Math.min(60, 5L << Math.min(4, failures - 3)) * 1000;
                    error.setText("Usuario o contraseña incorrectos.");
                    pass.setText("");
                    return;
                }
                failures = 0;
                result.set(s);
                d.dispose();
            } catch (Exception ex) {
                error.setText("<html><div style='width:400px'>" + ex.getMessage() + "</div></html>");
                d.pack();
            }
        });
        d.getRootPane().setDefaultButton(ok);
        show(d, owner);
        return result.get();
    }

    // ------------------------------------------------------------------ primera configuración

    /** Crea el contenido en GitHub con la cuenta del propietario y el token de escritura. Devuelve true si se creó. */
    static boolean firstSetup(Window owner, VaultContext ctx) {
        JTextField user = new JTextField();
        JPasswordField pass = secret(), repeat = secret(), token = secret();
        JLabel error = new JLabel(" ");
        error.setForeground(Theme.RED);
        JButton github = Theme.outline("Crear token en GitHub");
        github.addActionListener(e -> openTokenPage(owner));
        JLabel help = new JLabel("<html><div style='width:400px'>" + tokenHelp(ctx) + "</div></html>");
        help.setForeground(Theme.MUTED);
        JPanel center = column(
                VaultLoginWindow.field("Usuario del propietario", user),
                VaultLoginWindow.field("Contraseña (mínimo " + Vault.MIN_PASSWORD + " caracteres)", pass),
                VaultLoginWindow.field("Repite la contraseña", repeat),
                VaultLoginWindow.field("Token de GitHub", token), help, Box.createVerticalStrut(8), github,
                Box.createVerticalStrut(8), error);
        JButton cancel = Theme.outline("Cancelar");
        JButton ok = Theme.primary("Crear");
        JDialog d = dialog(owner, "Configurar", "Configurar el contenido",
                "Se creará el contenido cifrado en <b>" + ctx.cfg.fullName() + "</b> con tu cuenta de propietario. "
                        + "<b>Guárdala bien: si se pierden todas las contraseñas, el contenido no se puede recuperar.</b>",
                center, row(cancel, ok));
        AtomicBoolean done = new AtomicBoolean();
        cancel.addActionListener(e -> d.dispose());
        ok.addActionListener(e -> {
            char[] p1 = pass.getPassword(), p2 = repeat.getPassword();
            String name = user.getText().trim();
            String tk = new String(token.getPassword()).trim();
            String problem = Vault.validate(name, p1);
            if (problem == null && !Arrays.equals(p1, p2)) problem = "Las contraseñas no coinciden.";
            if (problem == null && tk.isEmpty()) problem = "Falta el token de GitHub.";
            Arrays.fill(p2, '\0');
            if (problem != null) {
                Arrays.fill(p1, '\0');
                error.setText(problem);
                d.pack();
                return;
            }
            try {
                Vault.Unlocked u = busy(d, "Comprobando el token y creando las claves…", () -> {
                    try {
                        String bad = AdminSession.checkToken(ctx.cfg, tk);
                        if (bad != null) throw new IllegalArgumentException(bad);
                        Vault.initialize(new GitHubStore(ctx.cfg, () -> tk), name, p1, tk);
                        ctx.store.invalidate();
                        Vault v = Vault.open(ctx.store);
                        ctx.vault = v;
                        return v.unlock(name, p1);
                    } finally {
                        Arrays.fill(p1, '\0');
                    }
                });
                ctx.unlocked = u;
                done.set(true);
                d.dispose();
            } catch (Exception ex) {
                error.setText("<html><div style='width:400px'>" + ex.getMessage() + "</div></html>");
                d.pack();
            }
        });
        d.getRootPane().setDefaultButton(ok);
        show(d, owner);
        return done.get();
    }

    // ------------------------------------------------------------------ token

    /** El propietario pone un token de escritura nuevo. Devuelve true si se cambió. */
    static boolean changeToken(Window owner, VaultContext ctx, String reason) {
        AdminSession s = ctx.admin;
        if (s == null || s.role != Vault.Role.OWNER) return false;
        JPasswordField token = secret();
        JLabel error = new JLabel(" ");
        error.setForeground(Theme.RED);
        JButton github = Theme.outline("Crear token en GitHub");
        github.addActionListener(e -> openTokenPage(owner));
        JButton cancel = Theme.outline("Cancelar");
        JButton ok = Theme.primary("Guardar");
        JDialog d = dialog(owner, "Token de GitHub", "Token de GitHub",
                (reason == null ? "" : "<b>" + reason + "</b><br><br>") + tokenHelp(ctx),
                column(VaultLoginWindow.field("Token nuevo", token), github, Box.createVerticalStrut(8), error), row(cancel, ok));
        AtomicBoolean done = new AtomicBoolean();
        cancel.addActionListener(e -> d.dispose());
        ok.addActionListener(e -> {
            String tk = new String(token.getPassword()).trim();
            if (tk.isEmpty()) return;
            try {
                busy(d, "Comprobando y guardando…", () -> {
                    String bad = AdminSession.checkToken(ctx.cfg, tk);
                    if (bad != null) throw new IllegalArgumentException(bad);
                    Vault.Unlocked u = s.require();
                    s.tokenChanged(tk); // el commit se hace ya con el token nuevo
                    ctx.vault.setToken(u, tk);
                    return null;
                });
                done.set(true);
                d.dispose();
            } catch (Exception ex) {
                error.setText("<html><div style='width:400px'>" + ex.getMessage() + "</div></html>");
                d.pack();
            }
        });
        d.getRootPane().setDefaultButton(ok);
        show(d, owner);
        return done.get();
    }

    // ------------------------------------------------------------------ cuentas

    static void accounts(Window owner, VaultContext ctx) {
        AdminSession s = ctx.admin;
        boolean isOwner = s.role == Vault.Role.OWNER;
        DefaultListModel<Vault.Account> model = new DefaultListModel<>();
        JList<Vault.Account> list = new JList<>(model);
        list.setCellRenderer((l, a, index, selected, focus) -> {
            JLabel c = new JLabel(a.name() + "   ·   " + a.role().label);
            c.setBorder(BorderFactory.createEmptyBorder(6, 10, 6, 10));
            c.setOpaque(selected);
            if (selected) c.setBackground(l.getSelectionBackground());
            if (a.role() != Vault.Role.PLAYER) c.setFont(c.getFont().deriveFont(java.awt.Font.BOLD));
            return c;
        });
        JScrollPane scroll = new JScrollPane(list);
        scroll.setPreferredSize(new Dimension(440, 240));
        JButton addAdmin = Theme.primary("Añadir administrador");
        JButton remove = Theme.outline("Quitar");
        JButton close = Theme.outline("Cerrar");
        addAdmin.setVisible(isOwner);
        remove.setVisible(isOwner);
        JDialog d = dialog(owner, "Cuentas", "Cuentas de administrador",
                "Los jugadores no necesitan cuenta. Estas cuentas son para editar las instancias: se entra con el "
                        + "usuario y la contraseña en el botón de abajo de la barra lateral. En GitHub no se ven ni los "
                        + "nombres ni las contraseñas. Solo el propietario añade o quita administradores.",
                scroll, row(close, remove, addAdmin));
        Runnable load = () -> {
            try {
                List<Vault.Account> all = busy(d.isShowing() ? d : owner, "Leyendo cuentas…", () -> ctx.vault.accounts(s.require()));
                model.clear();
                all.forEach(model::addElement);
            } catch (Exception e) {
                error(d, "Cuentas", e);
            }
        };
        close.addActionListener(e -> d.dispose());
        addAdmin.addActionListener(e -> add(d, ctx, Vault.Role.ADMIN, load));
        remove.addActionListener(e -> {
            Vault.Account a = list.getSelectedValue();
            if (a == null) return;
            if (a.role() == Vault.Role.OWNER) {
                JOptionPane.showMessageDialog(d, "La cuenta del propietario no se puede quitar.", "Quitar", JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            String newToken = null;
            if (a.role() == Vault.Role.ADMIN) {
                if (!isOwner) {
                    JOptionPane.showMessageDialog(d, "Solo el propietario puede quitar administradores.", "Quitar", JOptionPane.INFORMATION_MESSAGE);
                    return;
                }
                JPasswordField tk = secret();
                tk.setPreferredSize(new Dimension(380, 34));
                Object[] msg = {"<html><div style='width:380px'>\"" + a.name() + "\" podía usar el token de GitHub. Lo más seguro "
                        + "es revocarlo en GitHub y pegar aquí uno nuevo. Si lo dejas vacío se mantiene el actual.</div></html>", tk};
                int r = JOptionPane.showConfirmDialog(d, msg, "Quitar administrador", JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
                if (r != JOptionPane.OK_OPTION) return;
                newToken = new String(tk.getPassword()).trim();
                if (newToken.isEmpty()) newToken = null;
            } else {
                int r = JOptionPane.showConfirmDialog(d, "¿Quitar a \"" + a.name() + "\"?\n\nYa no podrá entrar. Se cambiarán las claves y se "
                        + "volverá a cifrar todo el contenido.\nLos demás tendrán que volver a iniciar sesión.", "Quitar cuenta",
                        JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
                if (r != JOptionPane.YES_OPTION) return;
            }
            String tk = newToken;
            try {
                busy(d, "Cambiando las claves del contenido…", () -> {
                    Vault.Unlocked u = s.require();
                    if (tk != null) {
                        String bad = AdminSession.checkToken(ctx.cfg, tk);
                        if (bad != null) throw new IllegalArgumentException(bad);
                        s.tokenChanged(tk);
                    }
                    Vault.Unlocked u2 = ctx.vault.removeAccount(u, a.name(), tk, mclauncher.util.ProgressListener.NONE);
                    s.updated(u2);
                    Vault.Unlocked mine = ctx.unlocked;
                    ctx.unlocked = new Vault.Unlocked(u2.key(), u2.keyVersion(), mine == null ? u2.username() : mine.username(),
                            mine == null ? u2.role() : mine.role(), null, u2.adminVersion());
                    return null;
                });
                load.run();
            } catch (Exception ex) {
                error(d, "Quitar cuenta", ex);
            }
        });
        d.pack();
        d.setLocationRelativeTo(owner);
        SwingUtilities.invokeLater(load);
        d.setVisible(true);
    }

    private static void add(Window owner, VaultContext ctx, Vault.Role role, Runnable reload) {
        String what = role == Vault.Role.ADMIN ? "administrador" : "jugador";
        String name = JOptionPane.showInputDialog(owner, "Usuario del nuevo " + what + " (3 a 32 caracteres: letras, números, . - _):",
                "Añadir " + what, JOptionPane.PLAIN_MESSAGE);
        if (name == null || name.isBlank()) return;
        String pw = generatePassword();
        char[] chars = pw.toCharArray();
        String problem = Vault.validate(name.trim(), chars);
        if (problem != null) {
            JOptionPane.showMessageDialog(owner, problem, "Añadir " + what, JOptionPane.WARNING_MESSAGE);
            return;
        }
        try {
            busy(owner, "Creando la cuenta y guardándola en GitHub…", () -> {
                ctx.vault.addAccount(ctx.admin.require(), name.trim(), chars, role);
                return null;
            });
            Arrays.fill(chars, '\0');
            showPassword(owner, name.trim(), pw, role);
            reload.run();
        } catch (Exception ex) {
            error(owner, "Añadir " + what, ex);
        }
    }

    private static void showPassword(Window owner, String name, String pw, Vault.Role role) {
        JTextField field = new JTextField("Usuario: " + name + "    Contraseña: " + pw);
        field.setEditable(false);
        JButton copy = Theme.primary("Copiar");
        JButton close = Theme.outline("Listo");
        JDialog d = dialog(owner, "Cuenta creada", "Cuenta de " + role.label.toLowerCase() + " creada",
                "Pásale estos datos. <b>La contraseña no se guarda en ningún sitio</b>: si se pierde, quita la cuenta y crea otra.",
                field, row(close, copy));
        copy.addActionListener(e -> Toolkit.getDefaultToolkit().getSystemClipboard()
                .setContents(new StringSelection("Usuario: " + name + "\nContraseña: " + pw), null));
        close.addActionListener(e -> d.dispose());
        show(d, owner);
    }

    /** Cuenta atrás de la sesión, para el menú. */
    static String timeLeft(AdminSession s) {
        long sec = s.millisLeft() / 1000;
        return "La sesión se cierra en " + (sec / 60) + ":" + String.format("%02d", sec % 60) + " sin actividad";
    }
}
