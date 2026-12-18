package mclauncher.util;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

/** Descargas en paralelo, saltando lo que ya está bien en disco. */
public final class Downloads {
    /** Archivos que se descargan a la vez (ajustable en Ajustes → Descargas). */
    private static volatile int parallel = 8;

    public static void setParallel(int n) { parallel = Math.max(1, Math.min(16, n)); }

    private Downloads() {}

    /**
     * @param verifyHash si es false solo se comprueba existencia y tamaño (útil para assets,
     *                   cuyo nombre ya es su hash).
     */
    public record Task(String url, Path target, String sha1, long size, boolean verifyHash) {
        boolean needed() {
            try {
                if (!Files.isRegularFile(target)) return true;
                if (size > 0 && Files.size(target) != size) return true;
                return verifyHash && sha1 != null && !Hashing.matches(target, sha1);
            } catch (IOException e) {
                return true;
            }
        }
    }

    public static void run(List<Task> tasks, String label, ProgressListener listener) throws IOException {
        if (tasks.isEmpty()) return;
        listener.status("Comprobando " + label + "...");
        List<Task> pending = new ArrayList<>();
        for (Task t : tasks) if (t.needed()) pending.add(t);
        if (pending.isEmpty()) {
            listener.log(label + ": todo al día (" + tasks.size() + ")");
            return;
        }
        listener.log(label + ": descargando " + pending.size() + " de " + tasks.size());
        listener.status("Descargando " + label + "...");
        AtomicInteger done = new AtomicInteger();
        int total = pending.size();
        listener.progress(0, total);
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(parallel, total));
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (Task t : pending) {
                futures.add(pool.submit(() -> {
                    Http.download(t.url(), t.target(), t.sha1(), t.size());
                    listener.progress(done.incrementAndGet(), total);
                    return null;
                }));
            }
            for (Future<?> f : futures) {
                try {
                    f.get();
                } catch (ExecutionException e) {
                    Throwable c = e.getCause();
                    throw c instanceof IOException io ? io : new IOException(c.getMessage(), c);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("Cancelado");
        } finally {
            pool.shutdownNow();
        }
    }
}
