package mclauncher.ui;

import mclauncher.auth.AdminAccounts;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Window;
import java.util.Arrays;

/** Iniciar sesión como administrador, crear la primera cuenta, cambiar la contraseña o añadir otro administrador. */
final class LoginDialog extends JDialog {
    enum Mode { LOGIN, CREATE_FIRST, CHANGE_PASSWORD, ADD_ADMIN }

    private final AdminAccounts accounts;
    private final Mode mode;
    private final String currentUser;
    private final JTextField user = new JTextField(22);
    private final JPasswordField pass = new JPasswordField(22);
    private final JPasswordField repeat = new JPasswordField(22);
    private final JLabel error = new JLabel(" ");
    private final JButton ok;
    private String result;

    /** Devuelve el usuario con el que se entró (o el creado), o null si se cancela. */
    static String show(Component parent, AdminAccounts accounts, Mode mode, String currentUser) {
        Window owner = parent instanceof Window w ? w : SwingUtilities.getWindowAncestor(parent);
        LoginDialog d = new LoginDialog(owner, accounts, mode, currentUser);
        d.setVisible(true);
        return d.result;
    }

    private LoginDialog(Window owner, AdminAccounts accounts, Mode mode, String currentUser) {
        super(owner, title(mode), ModalityType.APPLICATION_MODAL);
        this.accounts = accounts;
        this.mode = mode;
        this.currentUser = currentUser;

        String heading = switch (mode) {
            case LOGIN -> "Iniciar sesión";
            case CREATE_FIRST -> "Crear cuenta de administrador";
            case CHANGE_PASSWORD -> "Cambiar contraseña";
            case ADD_ADMIN -> "Añadir administrador";
        };
        String desc = switch (mode) {
            case LOGIN -> "Solo para administrar las instancias (crearlas, editarlas y borrarlas). Para jugar no hace falta.";
            case CREATE_FIRST -> "Todavía no hay ningún administrador. Crea la cuenta que podrá crear, editar y borrar instancias.";
            case CHANGE_PASSWORD -> "Cuenta: " + currentUser;
            case ADD_ADMIN -> "La nueva cuenta también podrá crear, editar y borrar instancias.";
        };
        ok = Theme.primary(switch (mode) {
            case LOGIN -> "Entrar";
            case CREATE_FIRST, ADD_ADMIN -> "Crear cuenta";
            case CHANGE_PASSWORD -> "Cambiar";
        });

        JPanel form = new JPanel();
        form.setLayout(new BoxLayout(form, BoxLayout.Y_AXIS));
        form.setBorder(BorderFactory.createEmptyBorder(26, 30, 8, 30));
        form.add(left(Ui.style(new JLabel(heading), "font: +8 bold")));
        form.add(Box.createVerticalStrut(6));
        JLabel d = new JLabel("<html><div style='width:300px'>" + desc + "</div></html>");
        d.setForeground(Theme.MUTED);
        form.add(left(d));
        form.add(Box.createVerticalStrut(18));

        for (JPasswordField p : new JPasswordField[]{pass, repeat}) Ui.style(p, "showRevealButton: true");
        if (mode == Mode.CHANGE_PASSWORD) {
            form.add(field("Contraseña actual", pass));
            form.add(field("Contraseña nueva", repeat));
        } else {
            form.add(field("Usuario", user));
            form.add(field("Contraseña", pass));
            if (mode != Mode.LOGIN) form.add(field("Repite la contraseña", repeat));
        }
        if (mode != Mode.LOGIN) {
            JLabel hint = Ui.style(new JLabel("Mínimo " + AdminAccounts.MIN_PASSWORD + " caracteres."), "font: -1");
            hint.setForeground(Theme.DIM);
            form.add(left(hint));
            form.add(Box.createVerticalStrut(6));
        }
        error.setForeground(Theme.RED);
        form.add(left(error));

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        buttons.setBorder(BorderFactory.createEmptyBorder(6, 20, 18, 20));
        JButton cancel = Theme.outline("Cancelar");
        cancel.addActionListener(e -> dispose());
        ok.addActionListener(e -> submit());
        buttons.add(cancel);
        buttons.add(ok);
        getRootPane().setDefaultButton(ok);

        JPanel root = new Starfield(new BorderLayout());
        root.add(form, BorderLayout.CENTER);
        root.add(buttons, BorderLayout.SOUTH);
        Theme.seeThrough(root);
        setContentPane(root);
        pack();
        setResizable(false);
        setLocationRelativeTo(owner);
    }

    private static String title(Mode mode) {
        return switch (mode) {
            case LOGIN -> "Iniciar sesión";
            case CREATE_FIRST, ADD_ADMIN -> "Cuenta de administrador";
            case CHANGE_PASSWORD -> "Cambiar contraseña";
        };
    }

    private void submit() {
        String name = user.getText().trim();
        char[] p1 = pass.getPassword(), p2 = repeat.getPassword();
        if (mode == Mode.CREATE_FIRST || mode == Mode.ADD_ADMIN) {
            String problem = AdminAccounts.validate(name, p1, p2);
            if (problem != null) {
                fail(problem);
                clear(p1, p2);
                return;
            }
        }
        if (mode == Mode.CHANGE_PASSWORD) {
            String problem = AdminAccounts.validate(currentUser, p2, null);
            if (problem != null) {
                fail(problem);
                clear(p1, p2);
                return;
            }
        }
        ok.setEnabled(false);
        error.setText(mode == Mode.LOGIN ? "Comprobando…" : "Guardando…");
        error.setForeground(Theme.MUTED);
        // El hash de la contraseña tarda unas décimas: se calcula fuera de la interfaz.
        Thread t = new Thread(() -> {
            String done = null, problem = null;
            try {
                switch (mode) {
                    case LOGIN -> {
                        done = accounts.verify(name, p1);
                        if (done == null) problem = "Usuario o contraseña incorrectos.";
                    }
                    case CREATE_FIRST, ADD_ADMIN -> {
                        accounts.create(name, p1);
                        done = name;
                    }
                    case CHANGE_PASSWORD -> {
                        accounts.changePassword(currentUser, p1, p2);
                        done = currentUser;
                    }
                }
            } catch (AdminAccounts.LockedException e) {
                problem = e.getMessage();
            } catch (IllegalArgumentException e) {
                problem = e.getMessage();
            } catch (Exception e) {
                problem = "No se pudo guardar: " + e.getMessage();
            } finally {
                clear(p1, p2);
            }
            String r = done, msg = problem;
            SwingUtilities.invokeLater(() -> {
                ok.setEnabled(true);
                if (r != null) {
                    result = r;
                    dispose();
                } else {
                    fail(msg);
                    pass.setText("");
                    pass.requestFocusInWindow();
                }
            });
        }, "sesion");
        t.setDaemon(true);
        t.start();
    }

    private void fail(String msg) {
        error.setForeground(Theme.RED);
        error.setText("<html><div style='width:300px'>" + msg + "</div></html>");
        pack();
    }

    private static void clear(char[]... arrays) {
        for (char[] a : arrays) if (a != null) Arrays.fill(a, '\0');
    }

    private static JComponent field(String label, JComponent input) {
        JPanel p = new JPanel(new BorderLayout(0, 6));
        p.setOpaque(false);
        JLabel l = new JLabel(label);
        l.setForeground(Theme.MUTED);
        p.add(l, BorderLayout.NORTH);
        input.setPreferredSize(new Dimension(320, 36));
        p.add(input, BorderLayout.CENTER);
        p.setBorder(BorderFactory.createEmptyBorder(0, 0, 12, 0));
        return left(p);
    }

    private static <T extends JComponent> T left(T c) {
        c.setAlignmentX(Component.LEFT_ALIGNMENT);
        return c;
    }
}
