# Instance Launcher

Instalador de instancias (modpacks) de Minecraft. Instala los mods, las configs y las texturas en la carpeta de una instancia que el jugador ya tiene en **su launcher** (Modrinth App, CurseForge, Prism/MultiMC, el oficial...). Este launcher no descarga ni ejecuta Minecraft: el juego lo inicia el jugador desde su launcher.

## Cómo lo usa un jugador

1. En su launcher, crea una instancia de la versión de Minecraft y el loader que pide la instancia (por ejemplo Minecraft 1.21.1 con Fabric).
2. En este launcher, entra en la instancia (desde la cuadrícula o desde la barra lateral).
3. En **Carpeta de instalación** elige la carpeta de esa instancia (es obligatorio).
   - Se detecta de qué launcher es. En CurseForge y Prism/MultiMC también se lee la versión y el loader, y se avisa si no coinciden.
4. Pulsa **Instalar**. Se copian los archivos de la instancia en esa carpeta.
5. Abre su launcher e inicia el juego desde allí.

**Perfil en el launcher oficial (opcional):** la casilla «Crear también un perfil en el launcher oficial» usa el loader que el jugador ya instaló en la `.minecraft` del launcher oficial y crea un perfil con nombre, icono, carpeta y RAM. Viene marcada para carpetas propias y desmarcada para carpetas de CurseForge, Prism o Modrinth, que instalan su propio loader. Necesita que el launcher oficial tenga esa versión de Minecraft (jugarla una vez).

**Los loaders los instala el jugador.** Este launcher no descarga ni instala Fabric, Forge ni NeoForge. Antes de instalar una instancia comprueba que ya esté instalada la versión del loader que pide (para su versión de Minecraft): en la instancia de CurseForge o Prism elegida, o en `versions/` del launcher oficial. La página de la instancia muestra si está o si falta. Si falta, no instala nada y avisa con un botón a la página oficial (fabricmc.net, files.minecraftforge.net o neoforged.net). Si está en el launcher oficial, el perfil usa esa versión.

**Sesiones (contenido en streaming):** los mods, resource packs y shaders no se instalan de forma permanente. Con la instancia instalada, el botón **JUGAR** los coloca en la carpeta con nombres aleatorios (distintos en cada sesión, p. ej. `mods/3f9a…e1.jar`) y activa los packs con esos nombres. El launcher vigila si Minecraft está abierto con esa carpeta (lee la línea de comandos de los procesos de Java, sin tocarlos) y, al cerrarse el juego, borra lo que colocó y desactiva los packs. **DETENER** quita la sesión si aún no se abrió el juego. Si el launcher se cierra o se cae con una sesión abierta, la termina al volver a abrirse. Configs, `options.txt` y demás se quedan instalados. Lo descargado se guarda en `cache/stream/` cifrado con AES (clave protegida con DPAPI de Windows) y sin nombres reconocibles, para no volver a bajarlo en cada partida. Límites: mientras el juego está abierto los archivos están en el disco y se podrían copiar; y los nombres de dentro de los mods y packs (texturas, clases) no se pueden cambiar porque el juego los busca por su nombre.

**Reparar** vuelve a comprobar todos los archivos y que el loader siga instalado. Cuando un administrador cambia la instancia en GitHub, el botón **✓ Instalado** se convierte en **Actualizar**.

**Ajustes** (arriba a la derecha de cada instancia) cambia la RAM, los argumentos de Java y la resolución del perfil oficial. En otros launchers la RAM se ajusta en ese launcher.

### Pantallas

- **Aspecto:** fondo negro con estrellas que flotan y botones blancos que brillan al pasar el ratón. La animación va a 20 fotogramas por segundo, solo vuelve a pintar lo que cambia y se dibuja sin tarjeta gráfica; cuando el launcher no es la ventana activa (por ejemplo mientras juegas) frena poco a poco hasta pararse, y arranca igual de suave al volver. El logo está en `src/main/resources/mclauncher/logo.png` (icono de la ventana, de la barra de tareas y del .exe).
- **Barra lateral:** inicio, todas las instancias, nueva instancia y ajustes del launcher.
- **Condiciones de uso:** al abrir el launcher por primera vez aparecen las condiciones (texto en `src/main/resources/mclauncher/terms.txt`). Hay que leer hasta el final, marcar «He leído y acepto» y pulsar **Aceptar y continuar**; **Salir** o cerrar la ventana cierra el launcher. La aceptación se guarda en `settings.json` con la fecha. Si se cambia el texto de las condiciones, se vuelven a pedir. Se pueden releer en Ajustes → Soporte.
- **Ajustes** (rueda de la barra lateral): pantalla con pestañas para todas las instancias de esta PC. General (fondo animado), Minecraft (carpeta del launcher oficial, tamaño de la ventana del juego, pantalla completa), Rendimiento (RAM y argumentos de JVM; se quitan los que ejecutan programas o cargan agentes), Descargas (archivos a la vez, caché), Almacenamiento (espacio usado y liberar) y Soporte (versión y registro). Se guarda solo; cada instancia puede tener su propia RAM, argumentos y ventana en sus ajustes.
- **Elegir carpetas y archivos:** con el explorador de Windows. Para carpetas solo se ven carpetas.
- **Inicio:** todas las instancias con su icono y nombre.
- **Instancia:** portada con la imagen de fondo de la instancia (o su icono pixelado si no tiene); abajo a la izquierda el icono, el nombre, Instalar y Reparar, y la carpeta de instalación. Arriba a la derecha Editar archivos y Ajustes.
- **Clic derecho en una instancia** (barra lateral o inicio): Abrir carpeta de la instancia, Editar archivos, Exportar como .mrpack y Reparar instancia. En el inicio también Eliminar instancia.

### Qué pasa con los archivos del jugador

- Los archivos de la instancia se **sobrescriben** si cambiaron (se comparan por sha1).
- Los marcados **Solo si no existe** no se tocan si ya están (útil para `options.txt`).
- En las **carpetas limpias** (por defecto `mods`) se retira lo que no sea de la instancia.
- Nada se borra: lo retirado o reemplazado va a `.launcher/backup/<fecha>/`, dentro de la carpeta de instalación.
- Antes de tocar `launcher_profiles.json` por primera vez se guarda `launcher_profiles.json.antes-instancelauncher.bak`.

## Modo administrador (crear y editar instancias)

Para crear, editar o borrar instancias hay que entrar con una **cuenta de administrador** (botón de abajo del todo de la barra lateral; ver «Contenido en GitHub»). Con la sesión iniciada aparecen el **+**, **Editar archivos** y **Eliminar**, y todo se guarda directamente en GitHub. La sesión se cierra sola tras 5 minutos sin actividad.

- Sin `vault.json` el launcher funciona como antes, con una base de datos local en este PC y cuentas de administrador locales (`database/admins.json`, PBKDF2-SHA256). Eso solo protege la interfaz.

El **+** de la barra lateral (o la tarjeta **Nueva instancia**) pide nombre, versión de Minecraft, loader y RAM, y abre la página **Archivos** de la instancia. A esa página también se llega con **Editar archivos**.

- **Arriba:** icono (clic para cambiarlo o elegir el fondo de la portada) y nombre, que se edita directamente. **Ajustes de la instancia** cambia versión, loader, RAM y demás.
- **Buscar actualizaciones:** compara los archivos de Modrinth con la última versión compatible y deja elegir cuáles actualizar.
- **Buscar en Modrinth:** mods, resource packs o shaders compatibles; **Agregar** incluye las dependencias obligatorias.
- **Copiar de otra instancia:** elige archivos de otra instancia.
- **Subir archivo(s):** jars o zips del disco. También se pueden **arrastrar archivos y carpetas desde el explorador** a la página: van a la pestaña abierta (mods, resource packs, shaders) o, en Configs y Extra, a la carpeta del árbol donde se sueltan. Con varios archivos aparece una barra «Subiendo 3/12»; se guardan por tandas de 5 (un commit cada una) y la lista se va actualizando. La versión del pack sube una sola vez, al terminar, para que a los jugadores no les salga «Actualizar» a medias. Si GitHub pide ir más despacio (muchas subidas seguidas), el launcher espera lo que indica y sigue. Cada archivo puede pesar como mucho **95 MB**; si sueltas uno más grande, se avisa y se suben los demás.
- **Mods, Resource packs, Shaders:** tarjetas con icono, versión, loader, modid, archivo, tamaño, autor y enlace a Modrinth. Cada una tiene reemplazar, editar y eliminar, y hay selección múltiple. Los datos salen del propio archivo (`fabric.mod.json`, `neoforge.mods.toml`, `pack.mcmeta`...) y de Modrinth por su sha1.
- **Se activa solo:** en resource packs y shaders, el launcher los deja activados en el juego (`options.txt` e `iris.properties`).
- **Configs** (carpeta `config/`) y **Extra** (carpeta raíz, como `options.txt` o `servers.dat`): árbol de archivos con buscador y editor de texto.

Cada cambio se guarda al momento en GitHub y sube la versión de la instancia; a los jugadores les aparece **Actualizar**.

**Exportar como .mrpack** genera un modpack de Modrinth: los archivos que están en Modrinth (o GitHub) van como descarga y el resto dentro de `overrides/`. Se puede importar en Modrinth App, Prism o el propio Modrinth.

## Contenido en GitHub (cifrado)

Las instancias no se guardan en el PC: el launcher las lee del repositorio de GitHub configurado en `src/main/resources/mclauncher/vault.json` (ahora `Gamer35454F/Delta-Universal-Launcher`) y, con la sesión de administrador abierta, cada cambio se guarda allí al momento (un commit). Todo va cifrado.

**Dos tokens de GitHub, para dos cosas distintas:**
- **Jugadores (sin cuenta): token de solo lectura.** Va dentro del `.exe`, en `src/main/resources/mclauncher/reader.token`, que no está en el código ni en el repositorio (`.gitignore`). Con él el launcher lee el repositorio aunque sea **privado**. Solo puede leer: no sirve para cambiar nada. Si el `.exe` no lleva token de lectura, se lee sin token, y entonces el repositorio tiene que ser público.
- **Administradores: el token de escritura del propietario.** Va cifrado en el repositorio (`admin.enc`) y solo se abre con usuario y contraseña de administrador (**Entrar**, abajo en la barra lateral). Solo vive en memoria.

**Jugadores: sin cuenta.** El launcher se abre y muestra las instancias directamente. El contenido se descifra con la **llave del launcher** (`src/main/resources/mclauncher/launcher.key`), que también va solo dentro del `.exe` (`.gitignore`). En GitHub solo se ven archivos cifrados con nombres sin sentido. Sin contraseña de administrador no se puede crear, editar ni borrar nada.

**Qué hay en el repositorio** (carpeta `vault/`):
- `accounts.json`: las cuentas de administrador, sin nombres ni contraseñas. Los nombres se guardan como HMAC. Las contraseñas no se guardan: cada una cifra (PBKDF2-SHA256, 310 000 iteraciones + AES-256-GCM) la clave RSA-3072 de esa cuenta. Nombre y rol van cifrados. También guarda la clave del contenido cifrada con la llave del launcher.
- `admin.enc`: el token de escritura de GitHub, cifrado con la clave de administración. Solo lo pueden abrir las cuentas de administrador.
- `manifest.enc`: las instancias (nombres, versiones, mods, URLs...), cifradas con AES-256-GCM.
- `files/<32 hex>.bin`: los archivos propios (configs, packs, iconos), cifrados y con nombres que no dicen nada. Como mucho **95 MB** por archivo; los de más de 16 MB se guardan en trozos (`files/<id>.p0`, `.p1`...), porque la API de GitHub no acepta subidas tan grandes de una vez.

Los mensajes de commit son genéricos («Actualizar contenido»), sin nombres. Si alguien altera un archivo, se rechaza.

**Cuentas** (solo de administración):
- *Administrador*: crea, edita y borra instancias.
- *Propietario*: la cuenta que configuró el contenido. Además añade y quita administradores y cambia el token de GitHub.

**Al abrir el launcher** (tras las condiciones) se descargan las instancias de GitHub, sin pedir nada. Los cambios se miran cada 15 segundos y al volver a la ventana: se pregunta a GitHub por el último commit igual que hace git (`info/refs`, unos 500 bytes, sin el límite de consultas de su API) y solo se descarga algo si cambió. Un administrador con la página de archivos abierta ve al momento lo que suben otros. Si una instancia instalada cambió, el botón **✓ Instalado** se convierte en **Actualizar**. Sin conexión se usa la última copia descargada, que también está cifrada. Exportar como .mrpack es solo para administradores.

**Sesión de administrador.** **Entrar** → usuario y contraseña. Con eso se descifra el token de escritura, que solo vive en memoria, nunca en disco. Al entrar se comprueba que el token puede escribir de verdad en el repositorio. Tras 3 fallos hay que esperar unos segundos. La sesión **se cierra sola a los 5 minutos sin actividad**: después hay que volver a escribir la contraseña. El menú de la cuenta tiene:
- **Cuentas** (propietario): añadir administrador, con una contraseña generada que se muestra una sola vez; quitar.
- **Token de GitHub** (propietario).
- **Subir a GitHub las instancias guardadas en este PC**: para pasar las de versiones anteriores del launcher.

Si dos administradores guardan a la vez, el segundo se repite sobre lo del primero.

**Quitar un administrador** cambia las claves, vuelve a cifrar todo y pide un token nuevo: hay que revocar el anterior en GitHub, porque esa persona podía usarlo. Los jugadores no notan nada.

**Contenido creado con una versión anterior** (cuando los jugadores necesitaban cuenta) o **llave del launcher cambiada**: la página de instancias lo explica con un botón **Entrar como administrador**. Al entrar, el launcher activa el acceso sin cuenta (un commit, una sola vez).

> **Guarda una copia de `launcher.key`.** Si se pierde y se crea otra, los `.exe` ya repartidos dejan de ver el contenido hasta que repartas uno nuevo (un administrador lo reactiva al entrar).

### Puesta en marcha (una vez)

El repositorio se indica en `src/main/resources/mclauncher/vault.json` (ahora `Gamer35454F/Delta-Universal-Launcher`, rama `main`, carpeta `vault`). Para usar otro, cámbialo (plantilla en `vault.example.json`) y recompila. No contiene nada secreto.

1. El repositorio tiene que tener al menos un commit (por ejemplo un README). Puede ser público o privado; si es privado, hace falta el token de lectura del paso 5.
2. El propietario crea en GitHub el **token de escritura** (fine-grained): Settings → Developer settings → Personal access tokens → Fine-grained tokens → *Generate new token*.
   - *Repository access*: *Only select repositories* → ese repositorio.
   - *Permissions* → *Contents: Read and write*.
   - Caducidad: la más larga que permita GitHub.
3. Abre el launcher → **Configurar** → usuario y contraseña del propietario + ese token → **Crear**.
4. Pulsa **Entrar** con esa cuenta y crea las instancias, o súbelas desde el menú si ya las tenías en este PC.
5. **Token de lectura para los jugadores** (obligatorio si el repositorio es privado): crea **otro** fine-grained token, solo con ese repositorio y *Permissions* → *Contents: Read-only*. Guárdalo, él solo en una línea, en `src/main/resources/mclauncher/reader.token` y recompila el `.exe` (`gradlew.bat exe`). Reparte ese `.exe`.

Cuando el token de escritura caduque, el propietario entra y el launcher le pide uno nuevo. Hasta entonces los administradores no pueden entrar; los jugadores siguen jugando.

Cuando el **token de lectura** caduque o lo revoques: con el repositorio público no pasa nada (se lee sin él); con el privado, los jugadores ven un aviso y la última copia guardada hasta que reciban un `.exe` con un token nuevo.

> **Guarda bien la contraseña del propietario:** si se pierden todas las contraseñas de administrador, ya no se puede editar el contenido.

**Límites (sin servidor no se pueden evitar):**
- El token de lectura y la llave del launcher van dentro del `.exe`: quien tenga el launcher y sepa sacarlos podría leer y descifrar lo que hay en el repositorio, aunque sea privado. No podría cambiar nada. Si pasa, revoca el token de lectura en GitHub y reparte un `.exe` nuevo.
- Todos los jugadores comparten el token de lectura, y con él el límite de la API de GitHub (5000 consultas por hora). El launcher casi no lo gasta: mira los cambios por `info/refs` y descarga de raw.githubusercontent.com.
- Mientras se juega, los archivos están descifrados en el PC y se podrían copiar.
- Todos los administradores usan el mismo token de escritura, el del propietario, aunque cifrado y solo en memoria. Que solo el propietario pueda añadir administradores lo hace cumplir el launcher. Un administrador con un launcher modificado podría saltárselo, porque tiene el token: dale esa cuenta solo a gente de confianza.
- Los archivos descargados para no repetir descargas (`cache/stream`, `cache/vault`) se guardan cifrados en el PC.

## Dónde se guarda todo

`%APPDATA%\.instancelauncher\`

| Ruta | Contenido |
|---|---|
| `database/instances.json`, `storage/<id>/` | Solo sin `vault.json` (o instancias de versiones anteriores, para subirlas). Con GitHub las instancias no se guardan en el PC |
| `cache/vault/` | Última copia descargada de GitHub, tal cual (cifrada), para abrir sin conexión |
| `cache/vault-tmp/`, `cache/vault-img/` | Archivos descifrados mientras se instalan e imágenes; se borran al terminar y al abrir |
| `cache/stream/` | Mods y packs descargados, cifrados (AES + DPAPI) |
| `icons/` | Iconos y fondos de las instancias; `icons/files/` iconos de mods y packs |
| `settings.json` | Ajustes de esta PC (carpetas, RAM por instancia) |
| `runtime/` | Java que descargaban versiones anteriores (ya no se usa; se puede borrar desde Ajustes) |
| `logs/launcher.log` | Registro de instalaciones |

## Compilar y ejecutar

Hace falta Java 21 o más reciente.

```powershell
.\gradlew.bat run
```

```powershell
.\gradlew.bat build
```

`build` genera `build/libs/instance-launcher-0.2.0-all.jar` (se abre con doble clic).

### Ejecutable de Windows (.exe)

```powershell
.\gradlew.bat exe
```

Genera la carpeta `build\dist\Instance Launcher\` (unos 50 MB) con `Instance Launcher.exe` y el logo como icono. Lleva su propio Java dentro, así que el jugador no necesita tenerlo instalado: se reparte la carpeta entera (por ejemplo, comprimida en un .zip). El icono sale de `src/main/resources/mclauncher/logo.png`; si cambias esa imagen, el siguiente `exe` usa la nueva (la convierte a .ico con `tools/MakeIco.java`).

## Estructura del código

```
src/main/java/mclauncher/
  model/     Instance, PackFile, Settings
  db/        InstanceRepository + VaultRepository (instancias en GitHub) y LocalJsonRepository (sin vault.json, o para subir las antiguas)
  vault/     contenido cifrado en GitHub: Vault (cuentas, roles, claves, edición), VaultCrypto, GitHubStore (lectura y commits),
             AdminSession (sesión de administrador con contraseña, caducidad de 5 min)
  mc/        .minecraft y JSON de versiones
  loader/    listas de versiones de loaders, Modrinth
  install/   comprobación de loaders (LoaderCheck), InstanceInstaller, PackSync (archivos), TargetDetector (de qué launcher es la carpeta), OfficialLauncher (perfil opcional),
             FileMetadata (datos de mods y packs) y MrpackExporter
  ui/        ventana principal, página de archivos (InstanceFilesPage), diálogos de Modrinth, ajustes
```

### Pasar la base de datos a un servidor

Implementa `db/InstanceRepository` leyendo un JSON por HTTP, usa archivos de tipo `URL` y haz que `isEditable()` devuelva `false` (oculta el modo administrador). Cámbialo en `Main.java`.

## Límites conocidos

- El launcher oficial lee los perfiles al arrancar. Si ya estaba abierto, hay que reiniciarlo para ver un perfil nuevo.
- Quilt y otros loaders no están soportados: solo se comprueban Fabric, Forge y NeoForge.
