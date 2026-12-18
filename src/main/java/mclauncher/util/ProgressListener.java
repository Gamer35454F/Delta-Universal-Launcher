package mclauncher.util;

/** Recibe el progreso de tareas largas (instalación, descargas, arranque). */
public interface ProgressListener {
    /** Texto corto de lo que se está haciendo. */
    void status(String text);

    /** Progreso; total &lt;= 0 significa indeterminado. */
    void progress(long done, long total);

    /** Línea para el registro. */
    void log(String line);

    ProgressListener NONE = new ProgressListener() {
        @Override public void status(String text) {}
        @Override public void progress(long done, long total) {}
        @Override public void log(String line) {}
    };
}
