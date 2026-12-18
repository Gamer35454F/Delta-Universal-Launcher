package mclauncher.update;

/**
 * Llave pública (Ed25519) con la que se comprueban las actualizaciones. La privada solo está en el PC del
 * desarrollador (tools/PublishUpdate.java); esta se puede ver sin problema: solo sirve para comprobar firmas.
 */
final class UpdateKeys {
    private static final String PUBLIC = "MCowBQYDK2VwAyEAzV8Fy7hni9I+WOtUzmvogl60Gtnr8KyyQyAn9d1bthI=";

    private UpdateKeys() {}

    static String publicKey() {
        // Solo para las pruebas automáticas (con su propia llave); un jugador no puede pasar opciones a Java.
        String test = System.getProperty("launcher.updateTestKey");
        return test != null && !test.isBlank() ? test.trim() : PUBLIC;
    }
}
