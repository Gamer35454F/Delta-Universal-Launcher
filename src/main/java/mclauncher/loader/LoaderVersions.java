package mclauncher.loader;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import mclauncher.mc.VersionResolver;
import mclauncher.model.LoaderType;
import mclauncher.util.Http;
import mclauncher.util.Json;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Listas de versiones disponibles (para el editor de instancias). */
public final class LoaderVersions {
    private LoaderVersions() {}

    /** Versiones release de Minecraft, de la más nueva a la más vieja. */
    public static List<String> minecraftReleases() throws IOException {
        List<String> out = new ArrayList<>();
        for (JsonElement el : Http.getJsonObject(VersionResolver.VERSION_MANIFEST).getAsJsonArray("versions")) {
            JsonObject v = el.getAsJsonObject();
            if ("release".equals(Json.str(v, "type"))) out.add(Json.str(v, "id"));
        }
        return out;
    }

    /** Versiones del loader para esa versión de Minecraft, la más nueva primero. */
    public static List<String> forLoader(LoaderType type, String mc) throws IOException {
        return switch (type) {
            case VANILLA -> List.of();
            case FABRIC -> fabric(mc);
            case FORGE -> forge(mc);
            case NEOFORGE -> neoforge(mc);
        };
    }

    private static List<String> fabric(String mc) throws IOException {
        List<String> stable = new ArrayList<>(), other = new ArrayList<>();
        JsonElement el = Http.getJson("https://meta.fabricmc.net/v2/versions/loader/" + enc(mc));
        for (JsonElement e : el.getAsJsonArray()) {
            JsonObject loader = e.getAsJsonObject().getAsJsonObject("loader");
            boolean isStable = loader.has("stable") && loader.get("stable").getAsBoolean();
            (isStable ? stable : other).add(Json.str(loader, "version"));
        }
        stable.addAll(other);
        return stable;
    }

    private static List<String> forge(String mc) throws IOException {
        JsonObject meta = Http.getJsonObject("https://files.minecraftforge.net/net/minecraftforge/forge/maven-metadata.json");
        JsonArray arr = Json.arr(meta, mc);
        List<String> out = new ArrayList<>();
        if (arr == null) return out;
        for (JsonElement e : arr) {
            String full = e.getAsString();               // 1.20.1-47.2.0
            out.add(full.startsWith(mc + "-") ? full.substring(mc.length() + 1) : full);
        }
        Collections.reverse(out);
        return out;
    }

    private static List<String> neoforge(String mc) throws IOException {
        JsonObject meta = Http.getJsonObject("https://maven.neoforged.net/api/maven/versions/releases/net/neoforged/neoforge");
        String prefix = neoforgePrefix(mc);
        List<String> out = new ArrayList<>();
        for (JsonElement e : meta.getAsJsonArray("versions")) {
            String v = e.getAsString();
            if (v.startsWith(prefix)) out.add(v);
        }
        Collections.reverse(out);
        return out;
    }

    /** 1.21.1 -> "21.1." ; 1.21 -> "21.0." ; 26.1 -> "26.1." */
    static String neoforgePrefix(String mc) {
        if (mc.startsWith("1.")) {
            String[] p = mc.substring(2).split("\\.");
            return p[0] + "." + (p.length > 1 ? p[1] : "0") + ".";
        }
        return mc + ".";
    }

    private static String enc(String s) { return URLEncoder.encode(s, StandardCharsets.UTF_8); }
}
