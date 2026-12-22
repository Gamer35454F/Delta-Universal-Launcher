package mclauncher.install;

import mclauncher.db.InstanceRepository;
import mclauncher.model.Instance;
import mclauncher.model.Settings;
import mclauncher.model.SettingsStore;
import mclauncher.util.IconImages;
import mclauncher.util.ProgressListener;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Instala una instancia en la carpeta que eligió el jugador. El juego lo inicia el jugador
 * desde su propio launcher (CurseForge, Modrinth, Prism, oficial...).
 * Solo se copian los archivos: ni Minecraft ni el loader (Fabric, Forge, NeoForge) se instalan ni se comprueban.
 */
public final class InstanceInstaller {
    private InstanceInstaller() {}

    /** @param officialVersionId versión creada en el launcher oficial, o null si no se creó perfil */
    public record Result(TargetDetector.Target target, String officialVersionId, List<String> notes) {}

    public static boolean isInstalled(Instance inst, Settings settings) {
        Settings.LocalInstance local = settings.instances.get(inst.id);
        return local != null && local.gameDir != null && local.installedPackVersion > 0;
    }

    public static boolean needsInstall(Instance inst, Settings settings) {
        if (!isInstalled(inst, settings)) return true;
        Settings.LocalInstance local = settings.instances.get(inst.id);
        if (local.installedPackVersion < inst.packVersion) return true;
        try {
            return !PackSync.isCurrent(Path.of(local.gameDir), inst);
        } catch (RuntimeException e) {
            return true;
        }
    }

    /** ¿Se crea el perfil del launcher oficial? Por defecto sí, salvo en carpetas de otros launchers. */
    public static boolean wantsOfficialProfile(Settings.LocalInstance local, TargetDetector.Target target) {
        return local.officialProfile != null ? local.officialProfile : !target.thirdParty();
    }

    private static String noPermission(Path dir) {
        return "No tienes permiso para escribir en esta carpeta:\n" + dir + "\n\nElige la carpeta de tu instancia, dentro de tu carpeta personal, "
                + "o cambia sus permisos.";
    }

    public static Result install(Instance inst, Settings settings, InstanceRepository repo, ProgressListener l) throws IOException {
        Settings.LocalInstance local = settings.local(inst.id);
        if (local.gameDir == null || local.gameDir.isBlank()) throw new IOException("Elige la carpeta de instalación.");
        Path gameDir = Path.of(local.gameDir);
        try {
            Files.createDirectories(gameDir);
        } catch (java.nio.file.AccessDeniedException e) {
            throw new IOException(noPermission(gameDir), e);
        }
        if (!mclauncher.util.OsInfo.isWindows() && !Files.isWritable(gameDir)) throw new IOException(noPermission(gameDir));
        List<String> notes = new ArrayList<>();

        TargetDetector.Target target = TargetDetector.detect(gameDir, settings.minecraftRoot());
        l.log("Carpeta: " + gameDir + " (" + target.describe() + ")");

        // Solo se copian los archivos de la instancia. Minecraft y el loader (Fabric, Forge, NeoForge) no se
        // instalan ni se comprueban: el jugador abre el juego desde su propio launcher.
        String versionId = null;

        PackSync.sync(inst, gameDir, repo, l);
        if (settings.fullscreen) {
            PackSync.setOption(gameDir, "fullscreen", "true");
        }

        local.installedVersionId = versionId;
        local.installedPackVersion = inst.packVersion;
        if (versionId != null) updateProfile(inst, settings, repo);
        SettingsStore.save(settings);
        l.status("Instalación completada");
        l.log("Instalación completada: " + inst.name);
        for (String n : notes) l.log("Nota: " + n);
        return new Result(target, versionId, notes);
    }

    /** Reescribe el perfil del launcher oficial (RAM, icono, carpeta), si la instancia tiene uno. */
    public static void updateProfile(Instance inst, Settings settings, InstanceRepository repo) throws IOException {
        Settings.LocalInstance local = settings.local(inst.id);
        if (local.installedVersionId == null) return;
        String icon = IconImages.dataUri(IconImages.render(inst.id, inst.name, repo.iconFile(inst), 128));
        OfficialLauncher.writeProfile(settings.minecraftRoot(), inst, settings, local.installedVersionId, icon);
    }
}
