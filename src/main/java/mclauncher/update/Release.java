package mclauncher.update;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Una versión publicada del launcher: updates/latest.json en el repositorio, firmado (Ed25519) en latest.sig con la
 * llave privada del desarrollador. El launcher solo trae la llave pública ({@link UpdateKeys}): nadie más (ni un
 * administrador con permiso de escritura en GitHub) puede publicar código que los launchers acepten.
 */
public record Release(int build, String version, String file, String sha256, long size, String notes, String date) {

    /** Comprueba la firma y lee el manifiesto. Lanza SecurityException si la firma no vale. */
    public static Release verify(byte[] manifest, byte[] signature) {
        if (manifest == null || signature == null) throw new SecurityException("Falta el manifiesto o su firma.");
        try {
            PublicKey key = KeyFactory.getInstance("Ed25519")
                    .generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(UpdateKeys.publicKey())));
            Signature s = Signature.getInstance("Ed25519");
            s.initVerify(key);
            s.update(manifest);
            byte[] sig = Base64.getDecoder().decode(new String(signature, StandardCharsets.US_ASCII).trim());
            if (!s.verify(sig)) throw new SecurityException("La firma de la actualización no es válida.");
        } catch (SecurityException e) {
            throw e;
        } catch (Exception e) {
            throw new SecurityException("No se pudo comprobar la firma de la actualización: " + e.getMessage(), e);
        }
        JsonObject o = JsonParser.parseString(new String(manifest, StandardCharsets.UTF_8)).getAsJsonObject();
        Release r = new Release(o.get("build").getAsInt(), str(o, "version"), str(o, "file"), str(o, "sha256"),
                o.has("size") ? o.get("size").getAsLong() : -1, str(o, "notes"), str(o, "date"));
        if (r.file == null || !r.file.matches("launcher-\\d+\\.jar")) throw new SecurityException("Nombre de archivo no válido: " + r.file);
        if (r.sha256 == null || !r.sha256.matches("[0-9a-f]{64}")) throw new SecurityException("Huella no válida.");
        if (r.build <= 0) throw new SecurityException("Número de versión no válido.");
        return r;
    }

    /** true si los bytes son exactamente el archivo publicado. */
    public boolean matches(byte[] jar) {
        return jar != null && (size < 0 || jar.length == size) && sha256.equals(sha256(jar));
    }

    public static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : null;
    }
}
