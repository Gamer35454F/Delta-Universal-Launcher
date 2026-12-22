package mclauncher.ui;

import com.sun.jna.Function;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.NativeLibrary;
import com.sun.jna.Pointer;
import com.sun.jna.WString;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;

import javax.swing.JFileChooser;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.Component;
import java.awt.EventQueue;
import java.awt.SecondaryLoop;
import java.awt.Toolkit;
import java.awt.Window;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Elegir carpetas y archivos con el explorador de Windows (el mismo diálogo que usan los demás programas).
 * Para carpetas solo se ven carpetas. Fuera de Windows, o si el diálogo nativo falla, se usa el de Java.
 */
final class FilePicker {
    private FilePicker() {}

    /** Tipo de archivo que se puede elegir, por ejemplo {@code new Filter("Imágenes", "png", "jpg")}. */
    record Filter(String name, String... extensions) {
        String pattern() {
            StringBuilder b = new StringBuilder();
            for (String e : extensions) b.append(b.isEmpty() ? "" : ";").append("*.").append(e);
            return b.toString();
        }
    }

    /** Una carpeta (o null si se cancela). */
    static Path folder(Component parent, String title, Path start) {
        List<Path> r = show(parent, Mode.FOLDER, title, start, null, null, false);
        return r.isEmpty() ? null : r.get(0);
    }

    /** Varias carpetas (vacía si se cancela). */
    static List<Path> folders(Component parent, String title, Path start) {
        return show(parent, Mode.FOLDER, title, start, null, null, true);
    }

    /** Un archivo (o null si se cancela). {@code filter} puede ser null para cualquier archivo. */
    static Path file(Component parent, String title, Path start, Filter filter) {
        List<Path> r = show(parent, Mode.OPEN, title, start, null, filter, false);
        return r.isEmpty() ? null : r.get(0);
    }

    /** Varios archivos (vacía si se cancela). */
    static List<Path> files(Component parent, String title, Path start, Filter filter) {
        return show(parent, Mode.OPEN, title, start, null, filter, true);
    }

    /** Dónde guardar un archivo nuevo (o null si se cancela); añade la extensión del filtro si falta. */
    static Path save(Component parent, String title, String fileName, Filter filter) {
        List<Path> r = show(parent, Mode.SAVE, title, null, fileName, filter, false);
        if (r.isEmpty()) return null;
        Path p = r.get(0);
        if (filter != null && filter.extensions().length > 0) {
            String ext = "." + filter.extensions()[0];
            if (!p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(ext)) p = p.resolveSibling(p.getFileName() + ext);
        }
        return p;
    }

    // ------------------------------------------------------------------

    private enum Mode { FOLDER, OPEN, SAVE }

    private static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
    private static volatile boolean nativeBroken;

    private static List<Path> show(Component parent, Mode mode, String title, Path start, String fileName, Filter filter, boolean multi) {
        while (start != null && !Files.isDirectory(start)) start = start.getParent();
        Path dir = start;
        if (WINDOWS && !nativeBroken) {
            Window owner = parent == null ? null : parent instanceof Window w ? w : SwingUtilities.getWindowAncestor(parent);
            try {
                return runOffEdt(() -> Win.show(owner, mode, title, dir, fileName, filter, multi));
            } catch (Throwable e) {
                nativeBroken = true;
                System.err.println("Diálogo de Windows no disponible, se usa el de Java: " + e);
            }
        }
        return swing(parent, mode, title, start, fileName, filter, multi);
    }

    /** Con Wine, las carpetas de Linux llegan con el prefijo de abajo, que Java no entiende: son las de la unidad Z:. */
    static String fromWine(String s) {
        String unix = "\\\\?\\unix\\";
        return s.regionMatches(true, 0, unix, 0, unix.length()) ? "Z:\\" + s.substring(unix.length()) : s;
    }

    private interface Task { List<Path> run() throws Exception; }

    /**
     * El diálogo de Windows necesita su propio hilo (COM); mientras está abierto la ventana del launcher
     * se sigue pintando, pero el código que lo pidió espera la respuesta como con un diálogo normal.
     */
    private static List<Path> runOffEdt(Task task) throws Exception {
        AtomicReference<List<Path>> result = new AtomicReference<>(List.of());
        AtomicReference<Throwable> error = new AtomicReference<>();
        boolean edt = EventQueue.isDispatchThread();
        SecondaryLoop loop = edt ? Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop() : null;
        Thread t = new Thread(() -> {
            try {
                result.set(task.run());
            } catch (Throwable e) {
                error.set(e);
            } finally {
                if (loop != null) loop.exit();
            }
        }, "explorador-windows");
        t.setDaemon(true);
        if (loop != null) {
            // Se arranca ya dentro del bucle, para que loop.exit() nunca llegue antes que loop.enter().
            EventQueue.invokeLater(t::start);
            loop.enter();
        } else {
            t.start();
        }
        t.join();
        if (error.get() instanceof Exception e) throw e;
        if (error.get() != null) throw new RuntimeException(error.get());
        return result.get();
    }

    private static List<Path> swing(Component parent, Mode mode, String title, Path start, String fileName, Filter filter, boolean multi) {
        JFileChooser fc = new JFileChooser(start == null ? null : start.toFile());
        fc.setDialogTitle(title);
        fc.setMultiSelectionEnabled(multi);
        // En Linux las carpetas de Minecraft y de los demás launchers están ocultas (~/.minecraft, ~/.local/share...).
        fc.setFileHidingEnabled(false);
        if (mode == Mode.FOLDER) fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (filter != null) fc.setFileFilter(new FileNameExtensionFilter(filter.name(), filter.extensions()));
        if (fileName != null) fc.setSelectedFile(new File(fileName));
        int r = mode == Mode.SAVE ? fc.showSaveDialog(parent) : fc.showOpenDialog(parent);
        if (r != JFileChooser.APPROVE_OPTION) return List.of();
        List<Path> out = new ArrayList<>();
        if (multi) for (File f : fc.getSelectedFiles()) out.add(f.toPath());
        else out.add(fc.getSelectedFile().toPath());
        return out;
    }

    // ------------------------------------------------------------------ IFileOpenDialog / IFileSaveDialog por COM

    private static final class Win {
        private static final NativeLibrary OLE32 = NativeLibrary.getInstance("ole32");
        private static final NativeLibrary SHELL32 = NativeLibrary.getInstance("shell32");

        private static final String CLSID_OPEN = "DC1C5A9C-E88A-4DDE-A5A1-60F82A20AEF7";
        private static final String IID_OPEN = "D57C7288-D4AD-4768-BE02-9D969532D960";
        private static final String CLSID_SAVE = "C0B4E2F3-BA21-4773-8DBA-335EC946EB8B";
        private static final String IID_SAVE = "84BCCD23-5FDE-4CDB-AEA4-AF64B83D78AB";
        private static final String IID_SHELLITEM = "43826D1E-E718-42EE-BC55-A1E261C37BFE";

        private static final int FOS_OVERWRITEPROMPT = 0x2, FOS_NOCHANGEDIR = 0x8, FOS_PICKFOLDERS = 0x20,
                FOS_FORCEFILESYSTEM = 0x40, FOS_ALLOWMULTISELECT = 0x200, FOS_PATHMUSTEXIST = 0x800, FOS_FILEMUSTEXIST = 0x1000;
        private static final int SIGDN_FILESYSPATH = 0x80058000;
        private static final int CANCELLED = 0x800704C7;

        // Posiciones en la tabla de métodos de IFileDialog (IUnknown → IModalWindow → IFileDialog → IFileOpenDialog).
        private static final int RELEASE = 2, SHOW = 3, SET_FILE_TYPES = 4, SET_OPTIONS = 9, GET_OPTIONS = 10,
                SET_FOLDER = 12, SET_FILE_NAME = 15, SET_TITLE = 17, GET_RESULT = 20, SET_DEFAULT_EXTENSION = 22,
                GET_RESULTS = 27;
        // IShellItem
        private static final int ITEM_GET_DISPLAY_NAME = 5;
        // IShellItemArray
        private static final int ARRAY_GET_COUNT = 7, ARRAY_GET_ITEM_AT = 8;

        static List<Path> show(Window owner, Mode mode, String title, Path start, String fileName, Filter filter, boolean multi) {
            int hr = OLE32.getFunction("CoInitializeEx").invokeInt(new Object[]{null, 0x2 | 0x4}); // STA, sin OLE1
            boolean uninit = hr == 0 || hr == 1;
            Pointer dlg = null;
            try {
                boolean save = mode == Mode.SAVE;
                PointerByReference ppv = new PointerByReference();
                check(OLE32.getFunction("CoCreateInstance").invokeInt(new Object[]{
                        guid(save ? CLSID_SAVE : CLSID_OPEN), null, 1, guid(save ? IID_SAVE : IID_OPEN), ppv}), "CoCreateInstance");
                dlg = ppv.getValue();

                IntByReference opts = new IntByReference();
                check(call(dlg, GET_OPTIONS, opts), "GetOptions");
                int o = opts.getValue() | FOS_FORCEFILESYSTEM | FOS_NOCHANGEDIR | FOS_PATHMUSTEXIST;
                if (mode == Mode.FOLDER) o |= FOS_PICKFOLDERS;
                if (mode == Mode.OPEN) o |= FOS_FILEMUSTEXIST;
                if (save) o |= FOS_OVERWRITEPROMPT;
                if (multi && !save) o |= FOS_ALLOWMULTISELECT;
                check(call(dlg, SET_OPTIONS, o), "SetOptions");

                if (title != null) call(dlg, SET_TITLE, new WString(title));
                List<Memory> keep = new ArrayList<>();
                if (filter != null && mode != Mode.FOLDER) {
                    String[][] specs = save
                            ? new String[][]{{filter.name(), filter.pattern()}}
                            : new String[][]{{filter.name(), filter.pattern()}, {"Todos los archivos", "*.*"}};
                    Memory arr = new Memory((long) specs.length * 2 * Native.POINTER_SIZE);
                    for (int i = 0; i < specs.length; i++) {
                        for (int j = 0; j < 2; j++) {
                            Memory s = wide(specs[i][j]);
                            keep.add(s);
                            arr.setPointer((long) (i * 2 + j) * Native.POINTER_SIZE, s);
                        }
                    }
                    keep.add(arr);
                    call(dlg, SET_FILE_TYPES, specs.length, arr);
                    if (save && filter.extensions().length > 0) call(dlg, SET_DEFAULT_EXTENSION, new WString(filter.extensions()[0]));
                }
                if (fileName != null) call(dlg, SET_FILE_NAME, new WString(fileName));
                if (start != null) {
                    Pointer folder = shellItem(start);
                    if (folder != null) {
                        call(dlg, SET_FOLDER, folder);
                        call(folder, RELEASE);
                    }
                }

                Pointer hwnd = owner != null && owner.isDisplayable() ? Native.getWindowPointer(owner) : null;
                hr = call(dlg, SHOW, hwnd);
                keep.clear();
                if (hr == CANCELLED) return List.of();
                check(hr, "Show");

                List<Path> out = new ArrayList<>();
                if (multi && !save) {
                    PointerByReference items = new PointerByReference();
                    check(call(dlg, GET_RESULTS, items), "GetResults");
                    Pointer array = items.getValue();
                    IntByReference count = new IntByReference();
                    call(array, ARRAY_GET_COUNT, count);
                    for (int i = 0; i < count.getValue(); i++) {
                        PointerByReference item = new PointerByReference();
                        if (call(array, ARRAY_GET_ITEM_AT, i, item) == 0) {
                            Path p = path(item.getValue());
                            if (p != null) out.add(p);
                            call(item.getValue(), RELEASE);
                        }
                    }
                    call(array, RELEASE);
                } else {
                    PointerByReference item = new PointerByReference();
                    check(call(dlg, GET_RESULT, item), "GetResult");
                    Path p = path(item.getValue());
                    if (p != null) out.add(p);
                    call(item.getValue(), RELEASE);
                }
                return out;
            } finally {
                if (dlg != null) call(dlg, RELEASE);
                if (uninit) OLE32.getFunction("CoUninitialize").invokeVoid(new Object[0]);
            }
        }

        private static Pointer shellItem(Path dir) {
            PointerByReference ppv = new PointerByReference();
            int hr = SHELL32.getFunction("SHCreateItemFromParsingName").invokeInt(new Object[]{
                    new WString(dir.toAbsolutePath().toString()), null, guid(IID_SHELLITEM), ppv});
            return hr == 0 ? ppv.getValue() : null;
        }

        private static Path path(Pointer item) {
            PointerByReference name = new PointerByReference();
            if (call(item, ITEM_GET_DISPLAY_NAME, SIGDN_FILESYSPATH, name) != 0) return null;
            String s = name.getValue().getWideString(0);
            OLE32.getFunction("CoTaskMemFree").invokeVoid(new Object[]{name.getValue()});
            return Path.of(fromWine(s));
        }

        /** Llama al método número {@code index} de un objeto COM. */
        private static int call(Pointer obj, int index, Object... args) {
            Pointer fn = obj.getPointer(0).getPointer((long) index * Native.POINTER_SIZE);
            Object[] all = new Object[args.length + 1];
            all[0] = obj;
            System.arraycopy(args, 0, all, 1, args.length);
            return Function.getFunction(fn, Function.ALT_CONVENTION).invokeInt(all);
        }

        private static void check(int hr, String what) {
            if (hr < 0) throw new IllegalStateException(what + " falló: 0x" + Integer.toHexString(hr));
        }

        private static Memory wide(String s) {
            Memory m = new Memory((s.length() + 1) * 2L);
            m.setWideString(0, s);
            return m;
        }

        /** GUID en memoria a partir de su texto. */
        private static Memory guid(String s) {
            String h = s.replace("-", "");
            Memory m = new Memory(16);
            m.setInt(0, (int) Long.parseLong(h.substring(0, 8), 16));
            m.setShort(4, (short) Integer.parseInt(h.substring(8, 12), 16));
            m.setShort(6, (short) Integer.parseInt(h.substring(12, 16), 16));
            for (int i = 0; i < 8; i++) m.setByte(8 + i, (byte) Integer.parseInt(h.substring(16 + i * 2, 18 + i * 2), 16));
            return m;
        }
    }
}
