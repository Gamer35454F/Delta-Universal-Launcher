package mclauncher.install;

import mclauncher.db.InstanceRepository;
import mclauncher.mc.MinecraftRoot;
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
 * Los loaders (Fabric, Forge, NeoForge) no se instalan: el jugador debe tenerlos ya ({@link LoaderCheck}).
 * Opcional: crear un perfil en el launcher oficial con el loader que ya tiene.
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

    public static Result install(Instance inst, Settings settings, InstanceRepository repo, ProgressListener l) throws IOException {
        Settings.LocalInstance local = settings.local(inst.id);
        if (local.gameDir == null || local.gameDir.isBlank()) throw new IOException("Elige la carpeta de instalación.");
        Path gameDir = Path.of(local.gameDir);
        Files.createDirectories(gameDir);
        List<String> notes = new ArrayList<>();

        TargetDetector.Target target = TargetDetector.detect(gameDir, settings.minecraftRoot());
        l.log("Carpeta: " + gameDir + " (" + target.describe() + ")");

        // Los loaders no los instala este launcher: el jugador tiene que tenerlo ya.
        LoaderCheck.Found loader = null;
        if (LoaderCheck.required(inst)) {
            LoaderCheck.Check check = LoaderCheck.check(inst, target, settings.minecraftRoot());
            if (!check.ok()) throw new IOException(LoaderCheck.missingMessage(inst, check));
            loader = check.found();
            l.log(inst.loader.display() + " " + loader.version() + " encontrado en: " + loader.where());
        }

        String versionId = null;
        if (wantsOfficialProfile(local, target)) {
            if (loader != null) {
                versionId = loader.versionId();
                if (versionId == null) {
                    notes.add(inst.loader.display() + " está instalado en " + loader.where()
                            + ", así que no se creó perfil en el launcher oficial. Inicia el juego desde " + loader.where() + ".");
                }
            } else if (MinecraftRoot.hasVersion(settings.minecraftRoot(), inst.mcVersion)) {
                versionId = inst.mcVersion; // vanilla
            } else {
                notes.add("No se creó el perfil en el launcher oficial porque no tiene Minecraft " + inst.mcVersion
                        + ". Si lo vas a usar, juega " + inst.mcVersion + " una vez allí y pulsa Reparar.");
            }
        }

        PackSync.sync(inst, gameDir, repo, l);
        if (settings.fullscreen) {
            PackSync.setOption(gameDir, "fullscreen", "true");
            l.log("Pantalla completa activada en options.txt");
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
