package mclauncher.ui;

import mclauncher.update.Release;
import mclauncher.update.Updater;
import mclauncher.vault.VaultConfig;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.WindowConstants;
import java.awt.BorderLayout;

/**
 * Al abrir el launcher, antes que nada: busca una versión nueva y, si la hay, la instala y reinicia sin preguntar.
 * Nunca impide entrar: sin conexión, si tarda demasiado o si algo falla, se abre el launcher con la versión que ya
 * tiene (y la ventana principal sigue buscando por su cuenta).
 */
public final class StartupUpdate {
    /** Lo que se espera como mucho a saber si hay versión nueva, y a descargarla si la hay. */
    private static final int SEARCH_MS = 6_000, DOWNLOAD_MS = 90_000;

    private final JFrame frame = new JFrame("Instance Launcher");
    private final JLabel info = new JLabel("Buscando actualizaciones…");
    private final Runnable next;
    private Timer limit;
    private boolean done;

    private StartupUpdate(Runnable next) { this.next = next; }

    /** En el hilo de la interfaz. {@code next} abre el launcher; no se llama si se reinicia con la versión nueva. */
    public static void run(Runnable next) {
        // Sin el .exe (desarrollo) no se puede reiniciar solo: queda el aviso de la ventana principal.
        if (Updater.exe() == null || Boolean.getBoolean("launcher.noStartupUpdate") || !VaultConfig.get().configured()) {
            next.run();
            return;
        }
        new StartupUpdate(next).start();
    }

    private void start() {
        build();
        frame.setVisible(true);
        wait(SEARCH_MS);
        Thread t = new Thread(() -> {
            Release ready = null;
            try {
                ready = Updater.check(VaultConfig.get(), r -> SwingUtilities.invokeLater(() -> found(r)));
            } catch (Exception e) {
                Updater.log("Al abrir: no se pudo buscar: " + e.getMessage());
            }
            Release r = ready;
            SwingUtilities.invokeLater(() -> finish(r));
        }, "actualizacion-al-abrir");
        t.setDaemon(true);
        t.start();
    }

    private void found(Release r) {
        if (done) return;
        info.setText("Instalando la versión " + r.version() + "…");
        wait(DOWNLOAD_MS);
    }

    private void finish(Release r) {
        if (done) return;
        if (r == null || !Updater.claimAutoRestart(r)) {
            open();
            return;
        }
        done = true;
        limit.stop();
        info.setText("Abriendo la versión " + r.version() + "…");
        try {
            Updater.launchAgain();
        } catch (Exception e) {
            Updater.log("Al abrir: no se pudo reiniciar: " + e.getMessage());
            done = false;
            open();
            return;
        }
        // Se deja esta ventana un momento, mientras aparece la de la versión nueva.
        Timer bye = new Timer(1200, e -> System.exit(0));
        bye.setRepeats(false);
        bye.start();
    }

    /** Abre el launcher con la versión que ya hay. */
    private void open() {
        if (done) return;
        done = true;
        limit.stop();
        frame.dispose();
        next.run();
    }

    private void wait(int ms) {
        if (limit != null) limit.stop();
        limit = new Timer(ms, e -> {
            Updater.log("Al abrir: tarda demasiado, se abre con la versión que ya hay");
            open();
        });
        limit.setRepeats(false);
        limit.start();
    }

    /** Igual que la ventana de «Cargando las instancias…», que es la que sale a continuación. */
    private void build() {
        frame.setIconImages(Logo.windowIcons());
        frame.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
        info.setForeground(Theme.MUTED);
        JPanel titles = new JPanel();
        titles.setOpaque(false);
        titles.setLayout(new BoxLayout(titles, BoxLayout.Y_AXIS));
        titles.add(Ui.style(new JLabel("Instance Launcher"), "font: +12 bold"));
        titles.add(info);
        JPanel header = new JPanel(new BorderLayout(16, 0));
        header.setOpaque(false);
        header.setBorder(BorderFactory.createEmptyBorder(28, 32, 18, 32));
        header.add(new JLabel(Logo.icon(52)), BorderLayout.WEST);
        header.add(titles, BorderLayout.CENTER);
        JProgressBar bar = new JProgressBar();
        bar.setIndeterminate(true);
        JPanel south = new JPanel(new BorderLayout());
        south.setOpaque(false);
        south.setBorder(BorderFactory.createEmptyBorder(0, 32, 34, 32));
        south.add(bar);
        JPanel root = new Starfield(new BorderLayout());
        root.add(header, BorderLayout.NORTH);
        root.add(south, BorderLayout.SOUTH);
        frame.setContentPane(root);
        frame.setSize(520, 230);
        frame.setResizable(false);
        frame.setLocationRelativeTo(null);
    }
}
