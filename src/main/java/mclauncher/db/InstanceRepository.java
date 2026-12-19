package mclauncher.db;

import mclauncher.model.Instance;
import mclauncher.model.PackFile;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/**
 * Origen de las instancias. Hoy es un archivo JSON local ({@link LocalJsonRepository});
 * más adelante se puede añadir una implementación que lea de un servidor sin tocar el resto.
 */
public interface InstanceRepository {
    List<Instance> list() throws IOException;

    /** Crea o actualiza. Copia al almacenamiento los archivos con pendingSource. */
    void save(Instance instance) throws IOException;

    /**
     * Igual, avisando cuando cada archivo nuevo (PackFile con pendingSource) ya está guardado, para mostrar el progreso.
     */
    default void save(Instance instance, java.util.function.Consumer<PackFile> saved) throws IOException {
        java.util.List<PackFile> pending = instance.files.stream().filter(f -> f.pendingSource != null).toList();
        save(instance);
        if (saved != null) pending.forEach(saved);
    }

    void delete(String id) throws IOException;

    /** Archivo local de un PackFile de origen LOCAL. */
    Path localFile(Instance instance, PackFile file);

    /**
     * true si el contenido de un archivo sirve tal cual para cualquier instancia (se guarda una sola vez, por su
     * huella): copiarlo a otra instancia no necesita descargarlo ni volver a subirlo.
     */
    default boolean sharesFiles() { return false; }

    /** Imagen del icono de la instancia, o null si usa el generado. */
    Path iconFile(Instance instance);

    /** Imagen de fondo de la instancia, o null si usa el fondo generado. */
    default Path bannerFile(Instance instance) { return null; }

    /** false para un repositorio remoto de solo lectura (oculta el modo administrador). */
    boolean isEditable();
}
