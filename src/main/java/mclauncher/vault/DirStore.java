package mclauncher.vault;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** Bóveda en una carpeta local (pruebas o copia sin conexión). */
public final class DirStore implements VaultStore {
    private final Path root;

    public DirStore(Path root) { this.root = root.toAbsolutePath().normalize(); }

    private Path resolve(String path) throws IOException {
        Path p = root.resolve(path).normalize();
        if (!p.startsWith(root)) throw new IOException("Ruta no válida: " + path);
        return p;
    }

    @Override public byte[] read(String path) throws IOException {
        Path p = resolve(path);
        return Files.isRegularFile(p) ? Files.readAllBytes(p) : null;
    }

    @Override public List<String> list(String prefix) throws IOException {
        Path dir = resolve(prefix);
        List<String> out = new ArrayList<>();
        if (!Files.isDirectory(dir)) return out;
        try (Stream<Path> s = Files.walk(dir)) {
            s.filter(Files::isRegularFile).forEach(p -> out.add(root.relativize(p).toString().replace('\\', '/')));
        }
        return out;
    }

    @Override public synchronized void commit(Map<String, byte[]> puts, Collection<String> deletes, String message) throws IOException {
        for (Map.Entry<String, byte[]> e : puts.entrySet()) {
            Path p = resolve(e.getKey());
            Files.createDirectories(p.getParent());
            Files.write(p, e.getValue());
        }
        for (String d : deletes) Files.deleteIfExists(resolve(d));
    }
}
