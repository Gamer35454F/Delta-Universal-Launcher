package mclauncher.install;

import com.sun.jna.Function;
import com.sun.jna.Memory;
import com.sun.jna.NativeLibrary;
import com.sun.jna.Pointer;
import com.sun.jna.ptr.IntByReference;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * ¿Está Minecraft abierto con esta carpeta? Se mira la línea de comandos de los procesos de Java: el juego recibe
 * su carpeta en {@code --gameDir} (launcher oficial, CurseForge, Modrinth) o en las rutas de la instancia (Prism).
 * Solo se lee; nunca se toca ningún proceso.
 */
public final class GameProcesses {
    private GameProcesses() {}

    private static final int PROCESS_QUERY_LIMITED_INFORMATION = 0x1000;
    private static final int PROCESS_COMMAND_LINE_INFORMATION = 60;
    private static final int STATUS_INFO_LENGTH_MISMATCH = 0xC0000004;

    public static boolean running(Path gameDir) {
        List<String> needles = needles(gameDir);
        long self = ProcessHandle.current().pid();
        for (ProcessHandle p : ProcessHandle.allProcesses().toList()) {
            if (p.pid() == self) continue;
            Optional<String> cmd = p.info().command();
            if (cmd.isEmpty()) continue;
            String exe = cmd.get().toLowerCase(Locale.ROOT).replace('\\', '/');
            if (!(exe.endsWith("/java.exe") || exe.endsWith("/javaw.exe") || exe.endsWith("/java"))) continue;
            String line = commandLine(p);
            if (line != null && matches(line, needles)) return true;
        }
        return false;
    }

    /** Rutas que identifican la carpeta en una línea de comandos. */
    static List<String> needles(Path gameDir) {
        Path dir = gameDir.toAbsolutePath().normalize();
        List<String> out = new ArrayList<>();
        out.add(norm(dir.toString()));
        // Prism / MultiMC no pasan --gameDir: su línea lleva la carpeta de la instancia (la de encima de .minecraft).
        String name = dir.getFileName() == null ? "" : dir.getFileName().toString().toLowerCase(Locale.ROOT);
        if ((name.equals(".minecraft") || name.equals("minecraft")) && dir.getParent() != null
                && java.nio.file.Files.isRegularFile(dir.getParent().resolve("mmc-pack.json"))) {
            out.add(norm(dir.getParent().toString()));
        }
        return out;
    }

    static boolean matches(String commandLine, List<String> needles) {
        String line = norm(commandLine);
        for (String n : needles) {
            int from = 0;
            while (true) {
                int i = line.indexOf(n, from);
                if (i < 0) break;
                int end = i + n.length();
                // Que no sea solo el principio de otra carpeta (C:\mc no debe coincidir con C:\mc2).
                char next = end < line.length() ? line.charAt(end) : ' ';
                if (!Character.isLetterOrDigit(next) && next != '-' && next != '_' && next != '.') return true;
                from = i + 1;
            }
        }
        return false;
    }

    private static String norm(String s) {
        String t = s.replace('\\', '/').toLowerCase(Locale.ROOT);
        while (t.endsWith("/")) t = t.substring(0, t.length() - 1);
        return t;
    }

    /** Línea de comandos completa de otro proceso (en Windows con NtQueryInformationProcess). */
    static String commandLine(ProcessHandle p) {
        if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")) {
            try {
                // Java no da las líneas largas, y la de Minecraft lo es.
                String line = new String(java.nio.file.Files.readAllBytes(Path.of("/proc", String.valueOf(p.pid()), "cmdline")),
                        java.nio.charset.StandardCharsets.UTF_8).replace('\0', ' ').strip();
                if (!line.isEmpty()) return line;
            } catch (java.io.IOException | RuntimeException e) {
                // macOS, o un proceso de otro usuario
            }
            return p.info().commandLine().orElse(null);
        }
        Pointer h = null;
        try {
            NativeLibrary k32 = NativeLibrary.getInstance("kernel32");
            h = k32.getFunction("OpenProcess").invokePointer(new Object[]{PROCESS_QUERY_LIMITED_INFORMATION, false, (int) p.pid()});
            if (h == null) return null;
            Function query = NativeLibrary.getInstance("ntdll").getFunction("NtQueryInformationProcess");
            IntByReference needed = new IntByReference();
            int status = query.invokeInt(new Object[]{h, PROCESS_COMMAND_LINE_INFORMATION, null, 0, needed});
            if (status != STATUS_INFO_LENGTH_MISMATCH && status != 0) return null;
            int size = Math.max(needed.getValue(), 16);
            Memory buf = new Memory(size);
            status = query.invokeInt(new Object[]{h, PROCESS_COMMAND_LINE_INFORMATION, buf, size, needed});
            if (status != 0) return null;
            // UNICODE_STRING { USHORT Length; USHORT MaximumLength; PWSTR Buffer; }
            int length = buf.getShort(0) & 0xFFFF;
            Pointer text = buf.getPointer(com.sun.jna.Native.POINTER_SIZE);
            if (text == null || length == 0) return null;
            return new String(text.getCharArray(0, length / 2));
        } catch (Throwable e) {
            return null;
        } finally {
            if (h != null) {
                try {
                    NativeLibrary.getInstance("kernel32").getFunction("CloseHandle").invokeInt(new Object[]{h});
                } catch (Throwable ignored) {
                    // nada
                }
            }
        }
    }
}
