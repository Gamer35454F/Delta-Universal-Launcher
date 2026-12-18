package mclauncher.install;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import mclauncher.model.Instance;
import mclauncher.model.LoaderType;
import mclauncher.util.Json;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Reconoce de qué launcher es la carpeta elegida (CurseForge, Prism/MultiMC, Modrinth App, oficial)
 * y, si se puede, qué versión de Minecraft y qué loader tiene.
 */
public final class TargetDetector {
    private TargetDetector() {}

    /**
     * @param thirdParty true si ese launcher instala su propio loader (no hace falta el perfil oficial)
     * @param mcVersion  null si no se pudo leer
     * @param loader     null si no se pudo leer
     */
    public record Target(String launcher, boolean thirdParty, String mcVersion, LoaderType loader, String loaderVersion) {
        public String describe() {
            StringBuilder sb = new StringBuilder(launcher);
            if (mcVersion != null) sb.append(" · Minecraft ").append(mcVersion);
            if (loader != null) {
                sb.append(" · ").append(loader.display());
                if (loaderVersion != null && !loaderVersion.isBlank()) sb.append(' ').append(loaderVersion);
            }
            return sb.toString();
        }
    }

    public static Target detect(Path dir, Path officialRoot) {
        Path d = dir.toAbsolutePath().normalize();
        String p = d.toString().replace('\\', '/').toLowerCase(Locale.ROOT);

        // CurseForge: minecraftinstance.json en la carpeta de la instancia.
        Path cf = d.resolve("minecraftinstance.json");
        if (Files.isRegularFile(cf)) return curseForge(cf);
        if (p.contains("/curseforge/minecraft/instances/")) return new Target("CurseForge", true, null, null, null);

        // Prism / MultiMC / PolyMC: mmc-pack.json junto a la carpeta .minecraft
        for (Path c : new Path[]{d, d.getParent()}) {
            if (c != null && Files.isRegularFile(c.resolve("mmc-pack.json"))) {
                String name = p.contains("prismlauncher") ? "Prism Launcher" : p.contains("multimc") ? "MultiMC"
                        : p.contains("polymc") ? "PolyMC" : "Prism / MultiMC";
                return mmcPack(name, c.resolve("mmc-pack.json"));
            }
        }

        if (p.contains("/modrinthapp/profiles/") || p.contains("/com.modrinth.theseus/profiles/")) {
            return new Target("Modrinth App", true, null, null, null);
        }
        if (p.contains("/atlauncher/instances/")) return new Target("ATLauncher", true, null, null, null);
        if (p.contains("/gdlauncher")) return new Target("GDLauncher", true, null, null, null);

        if (officialRoot != null && d.startsWith(officialRoot.toAbsolutePath().normalize())) {
            return new Target("Launcher oficial", false, null, null, null);
        }
        return new Target("Carpeta propia / otro launcher", false, null, null, null);
    }

    private static Target curseForge(Path file) {
        try {
            JsonObject o = Json.readObject(file);
            String mc = Json.str(o, "gameVersion");
            JsonObject base = Json.obj(o, "baseModLoader");
            String name = Json.str(base, "name");             // forge-47.2.0, neoforge-21.1.77, fabric-0.16.9-1.21.1
            LoaderType type = LoaderType.VANILLA;
            String version = null;
            if (name != null && !name.isBlank()) {
                String n = name.toLowerCase(Locale.ROOT);
                String rest = name.substring(name.indexOf('-') + 1);
                if (n.startsWith("neoforge-")) type = LoaderType.NEOFORGE;
                else if (n.startsWith("forge-")) type = LoaderType.FORGE;
                else if (n.startsWith("fabric-")) type = LoaderType.FABRIC;
                else type = null;
                version = type == LoaderType.FABRIC && mc != null && rest.endsWith("-" + mc)
                        ? rest.substring(0, rest.length() - mc.length() - 1) : rest;
            }
            return new Target("CurseForge", true, mc, type, version);
        } catch (Exception e) {
            return new Target("CurseForge", true, null, null, null);
        }
    }

    private static Target mmcPack(String launcher, Path file) {
        try {
            JsonObject o = Json.readObject(file);
            String mc = null;
            LoaderType type = LoaderType.VANILLA;
            String version = null;
            for (JsonElement el : o.getAsJsonArray("components")) {
                JsonObject c = el.getAsJsonObject();
                String uid = String.valueOf(Json.str(c, "uid"));
                String v = Json.str(c, "version");
                switch (uid) {
                    case "net.minecraft" -> mc = v;
                    case "net.fabricmc.fabric-loader" -> { type = LoaderType.FABRIC; version = v; }
                    case "net.neoforged" -> { type = LoaderType.NEOFORGE; version = v; }
                    case "net.minecraftforge" -> { type = LoaderType.FORGE; version = v; }
                    case "org.quiltmc.quilt-loader" -> { type = null; version = v; }
                    default -> { }
                }
            }
            return new Target(launcher, true, mc, type, version);
        } catch (Exception e) {
            return new Target(launcher, true, null, null, null);
        }
    }

    /** Diferencias importantes entre la carpeta y lo que pide la instancia (vacío = todo bien o no se sabe). */
    public static List<String> problems(Target t, Instance inst) {
        List<String> out = new ArrayList<>();
        if (t.mcVersion() != null && !t.mcVersion().equals(inst.mcVersion)) {
            out.add("La instancia de " + t.launcher() + " es de Minecraft " + t.mcVersion()
                    + ", pero esta necesita Minecraft " + inst.mcVersion + ".");
        }
        if (t.mcVersion() != null || t.loaderVersion() != null) {
            if (t.loader() != inst.loader) {
                out.add("La instancia de " + t.launcher() + " usa " + (t.loader() == null ? "otro loader" : t.loader().display())
                        + ", pero esta necesita " + inst.loader.display() + ".");
            }
        }
        return out;
    }
}
