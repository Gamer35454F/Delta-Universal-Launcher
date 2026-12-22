package mclauncher.util;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Datos del sistema en el formato que usan los JSON de versiones de Mojang. */
public final class OsInfo {
    private static final String OS = System.getProperty("os.name").toLowerCase(Locale.ROOT);
    private static final String ARCH = System.getProperty("os.arch").toLowerCase(Locale.ROOT);
    private static volatile String version;

    private OsInfo() {}

    public static boolean isWindows() { return OS.contains("win"); }
    public static boolean isLinux() { return !isWindows() && !isMac(); }
    public static boolean isMac() { return OS.contains("mac") || OS.contains("darwin"); }

    /** "windows", "osx" o "linux". */
    public static String name() {
        if (isWindows()) return "windows";
        if (isMac()) return "osx";
        return "linux";
    }

    public static boolean isArm() { return ARCH.contains("aarch64") || ARCH.contains("arm"); }

    public static boolean is64() { return ARCH.contains("64"); }

    /** "x86_64", "arm64" o "x86". */
    public static String arch() {
        if (isArm()) return "arm64";
        return is64() ? "x86_64" : "x86";
    }

    /** Versión del SO; en Windows incluye el build (10.0.19045) para las reglas versionRange. */
    public static String version() {
        if (version == null) {
            String v = System.getProperty("os.version");
            if (isWindows()) {
                try {
                    Process p = new ProcessBuilder("cmd", "/c", "ver").redirectErrorStream(true).start();
                    try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                        String all = r.lines().reduce("", (a, b) -> a + b);
                        Matcher m = Pattern.compile("(\\d+\\.\\d+\\.\\d+)").matcher(all);
                        if (m.find()) v = m.group(1);
                    }
                    p.waitFor();
                } catch (Exception ignored) {
                    // se queda con os.version
                }
            }
            version = v;
        }
        return version;
    }

    /** Clave de plataforma del manifiesto de runtimes de Java de Mojang. */
    public static String runtimePlatform() {
        if (isWindows()) return isArm() ? "windows-arm64" : is64() ? "windows-x64" : "windows-x86";
        if (isMac()) return isArm() ? "mac-os-arm64" : "mac-os";
        return is64() ? "linux" : "linux-i386";
    }

    public static String javaExecutable() { return isWindows() ? "javaw.exe" : "java"; }
    public static String javaConsoleExecutable() { return isWindows() ? "java.exe" : "java"; }

    /** Compara versiones numéricas tipo 10.0.17134. */
    public static int compareVersions(String a, String b) {
        String[] pa = a.split("[^0-9]+"), pb = b.split("[^0-9]+");
        for (int i = 0; i < Math.max(pa.length, pb.length); i++) {
            long x = i < pa.length && !pa[i].isEmpty() ? Long.parseLong(pa[i]) : 0;
            long y = i < pb.length && !pb[i].isEmpty() ? Long.parseLong(pb[i]) : 0;
            if (x != y) return Long.compare(x, y);
        }
        return 0;
    }
}
