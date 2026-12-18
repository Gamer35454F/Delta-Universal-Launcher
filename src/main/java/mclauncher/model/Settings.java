package mclauncher.model;

import mclauncher.mc.MinecraftRoot;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/** Ajustes del jugador en esta PC (no viajan con la base de datos). */
public class Settings {
    /** Carpeta .minecraft del launcher oficial. Vacío = la predeterminada. */
    public String minecraftDir = "";
    /** Ya no se usa (los loaders los instala el jugador). Se conserva para leer ajustes antiguos. */
    public String javaPath = "";
    /** Fondo de estrellas en movimiento (false = estrellas quietas, sin gasto de CPU). */
    public boolean animatedBackground = true;
    /** RAM para todas las instancias en MB (0 = la que recomienda cada instancia). */
    public int defaultRamMb;
    /** Argumentos de Java que se añaden a todas las instancias (se filtran los peligrosos). */
    public String defaultJvmArgs = "";
    /** Tamaño de la ventana del juego para todas las instancias (0 = el normal de Minecraft). */
    public int defaultWidth;
    public int defaultHeight;
    /** Abrir el juego en pantalla completa (se escribe en options.txt al instalar o reparar). */
    public boolean fullscreen;
    /** Archivos que se descargan a la vez. */
    public int downloadThreads = 8;
    /** Condiciones de uso aceptadas: huella del texto aceptado y fecha (vacío = sin aceptar). */
    public String termsAccepted = "";
    public String termsAcceptedAt = "";
    /** Último usuario de jugador con el que se entró (la contraseña nunca se guarda). */
    public String vaultUser = "";
    /** sha1 de la copia de trabajo del administrador tal como se publicó o se trajo (para saber si hay cambios). */
    public String vaultSynced = "";
    /** Fecha de la publicación con la que se sincronizó la copia de trabajo. */
    public long vaultSyncedAt;
    /** Estado local por id de instancia. */
    public Map<String, LocalInstance> instances = new HashMap<>();

    public static class LocalInstance {
        /** Carpeta donde se instala la instancia (mods, config, saves...). */
        public String gameDir;
        /** Versión creada en el launcher oficial (p. ej. fabric-loader-0.16.9-1.21.1), o null si no hay perfil. */
        public String installedVersionId;
        /** Crear perfil en el launcher oficial: null = automático (sí, salvo carpetas de otros launchers). */
        public Boolean officialProfile;
        public int installedPackVersion;
        /** RAM en MB (0 = la recomendada por la instancia). */
        public int ramMb;
        public String jvmArgs = "";
        /** Resolución de la ventana (0 = la del launcher oficial). */
        public int width;
        public int height;
    }

    public LocalInstance local(String instanceId) {
        return instances.computeIfAbsent(instanceId, k -> new LocalInstance());
    }

    public Path minecraftRoot() {
        return minecraftDir == null || minecraftDir.isBlank() ? MinecraftRoot.defaultMinecraftDir() : Path.of(minecraftDir.trim());
    }

    /** Ancho y alto de la ventana del juego para una instancia: los suyos o, si no tiene, los generales. */
    public int[] resolutionFor(Instance inst) {
        LocalInstance l = instances.get(inst.id);
        if (l != null && l.width > 0 && l.height > 0) return new int[]{l.width, l.height};
        if (defaultWidth > 0 && defaultHeight > 0) return new int[]{defaultWidth, defaultHeight};
        return null;
    }

    /** RAM efectiva para una instancia. */
    public int ramFor(Instance inst) {
        LocalInstance l = instances.get(inst.id);
        if (l != null && l.ramMb > 0) return l.ramMb;
        if (defaultRamMb > 0) return defaultRamMb;
        return inst.recommendedRamMb > 0 ? inst.recommendedRamMb : 4096;
    }
}
