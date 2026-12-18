package mclauncher.install;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import mclauncher.model.Instance;
import mclauncher.model.LoaderType;
import mclauncher.util.Json;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * El launcher no descarga ni instala loaders (Fabric, Forge, NeoForge): el jugador los instala por su cuenta.
 * Antes de instalar una instancia se comprueba que ya tenga el que pide, en la instancia de su launcher
 * (CurseForge, Prism...) o en el launcher oficial (carpeta versions/).
 */
public final class LoaderCheck {
    private LoaderCheck() {}

    /**
     * @param where     dónde se encontró ("Launcher oficial", "CurseForge"...)
     * @param versionId id de la versión en el launcher oficial (para su perfil), o null si está en otro launcher
     * @param version   versión del loader
     */
    public record Found(String where, String versionId, String version) {}

    /** Resultado: lo encontrado (o null) y otras versiones de ese loader que sí tiene el jugador. */
    public record Check(Found found, List<String> others) {
        public boolean ok() { return found != null; }
    }

    /** ¿Necesita la instancia un loader que el jugador debe tener instalado? */
    public static boolean required(Instance inst) {
        return inst.loader == LoaderType.FABRIC || inst.loader == LoaderType.FORGE || inst.loader == LoaderType.NEOFORGE;
    }

    /** Página oficial de descarga del loader. */
    public static String downloadPage(LoaderType type) {
        return switch (type) {
            case FABRIC -> "https://fabricmc.net/use/installer/";
            case FORGE -> "https://files.minecraftforge.net/";
            case NEOFORGE -> "https://neoforged.net/";
            default -> "https://www.minecraft.net/";
        };
    }

    public static Check check(Instance inst, TargetDetector.Target target, Path officialRoot) {
        String want = normalize(inst.loader, inst.mcVersion, inst.loaderVersion);
        List<String> others = new ArrayList<>();

        // 1) La propia instancia del launcher del jugador (CurseForge, Prism / MultiMC).
        if (target != null && target.thirdParty() && target.loader() == inst.loader && target.loaderVersion() != null) {
            String have = normalize(inst.loader, inst.mcVersion, target.loaderVersion());
            boolean mcOk = target.mcVersion() == null || target.mcVersion().equals(inst.mcVersion);
            if (mcOk && (want == null || want.equals(have))) {
                return new Check(new Found(target.launcher(), null, have), others);
            }
            others.add(have + (mcOk ? "" : " para Minecraft " + target.mcVersion()) + " (en " + target.launcher() + ")");
        }

        // 2) El launcher oficial: versions/<id>/<id>.json de ese loader que herede de esa versión de Minecraft.
        if (officialRoot != null && Files.isDirectory(officialRoot.resolve("versions"))) {
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(officialRoot.resolve("versions"))) {
                for (Path dir : ds) {
                    String id = dir.getFileName().toString();
                    Path json = dir.resolve(id + ".json");
                    if (!Files.isRegularFile(json)) continue;
                    JsonObject o;
                    try {
                        o = Json.readObject(json);
                    } catch (Exception e) {
                        continue;
                    }
                    String mc = Json.str(o, "inheritsFrom");
                    if (mc == null) continue; // una versión normal de Minecraft, sin loader
                    String version = loaderVersion(inst.loader, id, mc, o);
                    if (version == null) continue;
                    if (!mc.equals(inst.mcVersion)) continue;
                    if (want == null || want.equals(version)) {
                        return new Check(new Found("Launcher oficial", id, version), others);
                    }
                    others.add(version + " (en el launcher oficial)");
                }
            } catch (IOException ignored) {
                // Sin acceso a la carpeta: se trata como no instalado.
            }
        }
        return new Check(null, others);
    }

    /** Explicación para el jugador cuando falta el loader. */
    public static String missingMessage(Instance inst, Check c) {
        String name = inst.loader.display();
        String want = normalize(inst.loader, inst.mcVersion, inst.loaderVersion);
        StringBuilder sb = new StringBuilder();
        sb.append("Esta instancia necesita ").append(name).append(' ').append(want != null ? want + " " : "")
                .append("para Minecraft ").append(inst.mcVersion).append(", y no está instalado.\n\n");
        if (!c.others().isEmpty()) {
            sb.append("Tienes otra versión: ").append(String.join(", ", c.others())).append(".\n\n");
        }
        sb.append("Este launcher no instala ").append(name).append(": instálalo tú desde su página oficial (")
                .append(downloadPage(inst.loader)).append(") o desde tu launcher (CurseForge, Prism...). ")
                .append("Después pulsa Instalar otra vez.");
        return sb.toString();
    }

    /** "1.20.1-47.2.0" y "47.2.0" son la misma versión de Forge. Null = cualquier versión. */
    static String normalize(LoaderType type, String mc, String version) {
        if (version == null || version.isBlank()) return null;
        String v = version.trim();
        if (type == LoaderType.FORGE || type == LoaderType.NEOFORGE) {
            if (mc != null && v.startsWith(mc + "-")) v = v.substring(mc.length() + 1);
            if (mc != null && v.endsWith("-" + mc)) v = v.substring(0, v.length() - mc.length() - 1);
        }
        return v;
    }

    /** Versión del loader pedido en una versión del launcher oficial, o null si es de otro loader. */
    static String loaderVersion(LoaderType type, String id, String mc, JsonObject o) {
        // Lo más fiable: la librería del loader que trae el json.
        var libs = Json.arr(o, "libraries");
        if (libs != null) {
            for (JsonElement el : libs) {
                String name = el.isJsonObject() ? Json.str(el.getAsJsonObject(), "name") : null;
                if (name == null) continue;
                String v = switch (type) {
                    case FABRIC -> after(name, "net.fabricmc:fabric-loader:");
                    case FORGE -> after(name, "net.minecraftforge:forge:");
                    case NEOFORGE -> {
                        String n = after(name, "net.neoforged:neoforge:");
                        yield n != null ? n : after(name, "net.neoforged:forge:"); // NeoForge de 1.20.1
                    }
                    default -> null;
                };
                if (v != null) return normalize(type, mc, v);
            }
        }
        // Si no, por el nombre de la carpeta.
        String lower = id.toLowerCase(Locale.ROOT);
        return switch (type) {
            case FABRIC -> lower.startsWith("fabric-loader-") ? normalize(type, mc, stripMc(id.substring(14), mc)) : null;
            case NEOFORGE -> lower.startsWith("neoforge-") ? normalize(type, mc, id.substring(9)) : null;
            case FORGE -> {
                if (lower.contains("neoforge")) yield null;
                int i = lower.indexOf("forge");
                if (i < 0) yield null;
                String rest = id.substring(i + 5);
                if (rest.startsWith("-")) rest = rest.substring(1);
                yield rest.isEmpty() ? null : normalize(type, mc, rest);
            }
            default -> null;
        };
    }

    private static String stripMc(String v, String mc) {
        return v.endsWith("-" + mc) ? v.substring(0, v.length() - mc.length() - 1) : v;
    }

    private static String after(String name, String prefix) {
        if (!name.startsWith(prefix)) return null;
        String v = name.substring(prefix.length());
        int colon = v.indexOf(':');
        return colon < 0 ? v : v.substring(0, colon);
    }
}
