package mclauncher.vault;

import java.io.IOException;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/** Dónde vive la bóveda: el repositorio de GitHub o, para pruebas, una carpeta. Rutas relativas a la bóveda. */
public interface VaultStore {
    /** Contenido del archivo, o null si no existe. */
    byte[] read(String path) throws IOException;

    /** Archivos bajo ese prefijo (rutas relativas a la bóveda). */
    List<String> list(String prefix) throws IOException;

    /** Escribe y borra todo de una vez (un solo commit en GitHub). */
    void commit(Map<String, byte[]> puts, Collection<String> deletes, String message) throws IOException;

    /** Igual, avisando de cada archivo ya subido (ruta), para mostrar el progreso. */
    default void commit(Map<String, byte[]> puts, Collection<String> deletes, String message,
                        java.util.function.Consumer<String> uploaded) throws IOException {
        commit(puts, deletes, message);
        if (uploaded != null) for (String p : puts.keySet()) uploaded.accept(p);
    }

    /** Lee otra vez desde el origen, sin copias guardadas (cuando lo leído no se pudo descifrar). null si no existe. */
    default byte[] readFresh(String path) throws IOException { return read(path); }

    /** De dónde salió la última lectura de este hilo (para el registro), o null. */
    default String lastSource() { return null; }

    /** Último commit (cambia con cada guardado), o null si no se sabe. Sirve para mirar cambios sin descargar nada. */
    default String head() { return null; }

    /** Otro administrador guardó a la vez: hay que volver a leer y repetir. */
    final class ConflictException extends IOException {
        public ConflictException(String message) { super(message); }
    }
}
