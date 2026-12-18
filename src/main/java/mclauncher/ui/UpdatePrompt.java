package mclauncher.ui;

import mclauncher.update.Release;
import mclauncher.update.Updater;

import javax.swing.JOptionPane;
import java.awt.Component;
import java.io.IOException;

/** Aviso de «hay una versión nueva del launcher», con Reiniciar ahora / Más tarde. */
final class UpdatePrompt {
    private UpdatePrompt() {}

    static void offer(Component parent, Release r) {
        String notes = r.notes() == null || r.notes().isBlank() ? "" : "\n\nNovedades:\n" + r.notes();
        String head = "Hay una versión nueva del launcher: " + r.version() + " (compilación " + r.build() + ")." + notes;
        if (Updater.exe() == null) {
            JOptionPane.showMessageDialog(parent, head + "\n\nYa está descargada: se usará la próxima vez que abras el launcher.",
                    "Actualización del launcher", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        Object[] options = {"Reiniciar ahora", "Más tarde"};
        int c = JOptionPane.showOptionDialog(parent, head + "\n\nYa está descargada y se instala al reiniciar el launcher.\n"
                        + "Si eliges «Más tarde», se usará la próxima vez que lo abras.",
                "Actualización del launcher", JOptionPane.DEFAULT_OPTION, JOptionPane.INFORMATION_MESSAGE, null, options, options[0]);
        if (c != 0) return;
        try {
            Updater.restart();
        } catch (IOException e) {
            Ui.error(parent, "No se pudo reiniciar el launcher", e);
        }
    }
}
