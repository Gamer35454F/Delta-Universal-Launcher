package mclauncher.model;

public enum LoaderType {
    VANILLA("Vanilla"),
    FABRIC("Fabric"),
    FORGE("Forge"),
    NEOFORGE("NeoForge");

    private final String display;

    LoaderType(String display) { this.display = display; }

    public String display() { return display; }

    /** Nombre del loader en la API de Modrinth. */
    public String modrinthName() { return name().toLowerCase(); }

    @Override public String toString() { return display; }
}
