package mclauncher.update;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;

/**
 * Arranque del launcher. Si hay descargada una actualización más nueva que la que trae el .exe, y su firma y su
 * huella son correctas, se ejecuta esa; si no, la del .exe. Se comprueba en cada arranque (no basta con haberla
 * comprobado al descargarla), así que cambiar los archivos del PC no sirve para meter otro código.
 *
 * Red de seguridad: si una actualización no llega a abrir la ventana principal 3 veces seguidas, se descarta y se
 * vuelve a la versión del .exe (hasta que se publique otra).
 */
public final class Boot {
    private Boot() {}

    public static void main(String[] args) throws Throwable {
        Path jar = null;
        try {
            jar = Updater.chooseForBoot();
        } catch (Throwable t) {
            Updater.log("Arranque: no se pudo comprobar la actualización: " + t);
        }
        if (jar != null) {
            try {
                ClassLoader cl = new ChildFirst(new URL[]{jar.toUri().toURL()}, Boot.class.getClassLoader());
                Thread.currentThread().setContextClassLoader(cl);
                Class<?> main = Class.forName(mainClass(), true, cl);
                main.getMethod("main", String[].class).invoke(null, (Object) args);
                return;
            } catch (InvocationTargetException e) {
                Updater.log("Arranque: la actualización falló al empezar: " + e.getCause());
                Updater.markBad();
            } catch (Throwable t) {
                Updater.log("Arranque: no se pudo cargar la actualización: " + t);
                Updater.markBad();
            }
            Thread.currentThread().setContextClassLoader(Boot.class.getClassLoader());
        }
        Class.forName(mainClass()).getMethod("main", String[].class).invoke(null, (Object) args);
    }

    private static String mainClass() {
        // Las pruebas automáticas arrancan otra clase para ver qué versión se cargó.
        String test = System.getProperty("launcher.bootMain");
        return test != null && !test.isBlank() ? test : "mclauncher.Main";
    }

    /**
     * Carga primero lo del jar de la actualización y, si no está, lo del .exe. Así el código nuevo reemplaza al viejo,
     * y lo que solo va dentro del .exe (el token de lectura, la llave del contenido) se sigue leyendo de allí.
     */
    static final class ChildFirst extends URLClassLoader {
        static {
            registerAsParallelCapable();
        }

        ChildFirst(URL[] urls, ClassLoader parent) {
            super("actualizacion", urls, parent);
        }

        @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(name)) {
                Class<?> c = findLoadedClass(name);
                if (c == null) {
                    // Lo de Java en sí siempre de Java.
                    try {
                        c = ClassLoader.getPlatformClassLoader().loadClass(name);
                    } catch (ClassNotFoundException ignored) {
                        try {
                            c = findClass(name);
                        } catch (ClassNotFoundException e) {
                            c = super.loadClass(name, false);
                        }
                    }
                }
                if (resolve) resolveClass(c);
                return c;
            }
        }

        @Override public URL getResource(String name) {
            URL u = findResource(name);
            return u != null ? u : super.getResource(name);
        }

        @Override public Enumeration<URL> getResources(String name) throws IOException {
            List<URL> all = new ArrayList<>(Collections.list(findResources(name)));
            ClassLoader parent = getParent();
            if (parent != null) all.addAll(Collections.list(parent.getResources(name)));
            return Collections.enumeration(all);
        }
    }

    /** Para las pruebas: escribe qué compilación quedó cargada. */
    public static final class Probe {
        public static void main(String[] args) throws IOException {
            String out = System.getProperty("launcher.probeOut");
            String text = Version.BUILD + " " + ("actualizacion".equals(Probe.class.getClassLoader().getName()) ? "actualizacion" : "exe")
                    + " token=" + (Probe.class.getResource("/mclauncher/reader.token") != null);
            if (Boolean.getBoolean("launcher.probeHealthy")) Updater.markHealthy();
            if (out != null) Files.writeString(Path.of(out), text, StandardCharsets.UTF_8);
            else System.out.println(text);
        }
    }
}
