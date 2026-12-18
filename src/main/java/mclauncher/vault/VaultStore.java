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

    /** Otro administrador guardó a la vez: hay que volver a leer y repetir. */
    final class ConflictException extends IOException {
        public ConflictException(String message) { super(message); }
    }
}
