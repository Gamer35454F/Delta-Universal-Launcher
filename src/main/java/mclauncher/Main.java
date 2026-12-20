package mclauncher;

import mclauncher.db.LocalJsonRepository;
import mclauncher.model.Settings;
import mclauncher.model.SettingsStore;
import mclauncher.ui.MainWindow;
import mclauncher.ui.TermsWindow;

import javax.swing.SwingUtilities;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

public final class Main {
    private Main() {}

    public static void main(String[] args) {
        // La interfaz se pinta por software: así la animación del fondo no tiene a la tarjeta gráfica
        // copiando la ventana entera en cada fotograma (y gasta menos CPU que con Direct3D).
        if (System.getProperty("sun.java2d.d3d") == null) System.setProperty("sun.java2d.d3d", "false");
        SwingUtilities.invokeLater(() -> {
            mclauncher.ui.Look.install();
            // Antes que nada, la versión nueva si la hay (se instala y reinicia sola).
            mclauncher.ui.StartupUpdate.run(Main::start);
        });
    }

    private static void start() {
        Settings settings = SettingsStore.load();
        String terms = TermsWindow.version();
        if (terms.equals(settings.termsAccepted)) {
            openLauncher(settings);
            return;
        }
        // Primera vez (o condiciones nuevas): hay que aceptarlas para usar el launcher.
        TermsWindow.showAtStartup(() -> {
            settings.termsAccepted = terms;
            settings.termsAcceptedAt = LocalDate.now().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
            try {
                SettingsStore.save(settings);
            } catch (Exception e) {
                // Si no se puede guardar, se volverán a pedir la próxima vez.
            }
            openLauncher(settings);
        });
    }

    private static void openLauncher(Settings settings) {
        mclauncher.vault.VaultConfig cfg = mclauncher.vault.VaultConfig.get();
        if (!cfg.configured()) {
            // Sin contenido en GitHub: base de datos local, como siempre.
            new MainWindow(new LocalJsonRepository(), settings).setVisible(true);
            return;
        }
        // Contenido cifrado en GitHub: primero la cuenta de jugador, que es la que permite descifrarlo.
        mclauncher.db.VaultRepository.cleanTemp(true);
        mclauncher.vault.VaultContext ctx = new mclauncher.vault.VaultContext(cfg);
        mclauncher.vault.VaultContext.current = ctx;
        mclauncher.db.VaultRepository published = new mclauncher.db.VaultRepository(ctx);
        mclauncher.ui.VaultLoginWindow.show(ctx, settings, published,
                () -> new MainWindow(published, settings).setVisible(true));
    }
}
