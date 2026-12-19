package mclauncher.model;

import java.util.ArrayList;
import java.util.List;

/** Una instancia (modpack) definida en la base de datos del launcher. */
public class Instance {
    public String id;
    public String name;
    public String description = "";
    public String mcVersion;
    public LoaderType loader = LoaderType.FABRIC;
    public String loaderVersion = "";
    /** Sube cada vez que se guarda la instancia: así el launcher sabe que hay actualización. */
    public int packVersion = 1;
    /** RAM recomendada en MB (0 = usar la de los ajustes del jugador). */
    public int recommendedRamMb = 0;
    public String extraJvmArgs = "";
    /**
     * Carpetas que se dejan exactamente como el pack: lo que sobre se mueve a la copia de
     * seguridad (.launcher/backup), al instalar y al empezar cada partida. "*" = todas menos
     * mundos, capturas y registros (ver CleanFolders). Por defecto, todas.
     */
    public List<String> cleanFolders = new ArrayList<>(List.of("*"));
    public List<PackFile> files = new ArrayList<>();
    /** Archivo del icono dentro de la carpeta icons/ (null = icono generado). */
    public String icon;
    public long updatedAt;
    /** Solo la ven los administradores, hasta que la publiquen (ver Vault.HIDDEN). */
    public boolean hidden;

    /** Imagen de fondo de la página de la instancia dentro de icons/ (null = fondo generado con el icono). */
    public String banner;

    /** Solo en el editor: imagen nueva elegida o petición de quitar el icono / el fondo. */
    public transient java.nio.file.Path pendingIcon;
    public transient boolean removeIcon;
    public transient java.nio.file.Path pendingBanner;
    public transient boolean removeBanner;

    public String loaderLabel() {
        if (loader == null || loader == LoaderType.VANILLA) return "Vanilla";
        return loader.display() + (loaderVersion == null || loaderVersion.isBlank() ? "" : " " + loaderVersion);
    }

    @Override public String toString() { return name; }
}
