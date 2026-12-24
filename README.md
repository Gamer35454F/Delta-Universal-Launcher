# Instance Launcher

Instalador de instancias (modpacks) de Minecraft. Instala los mods, las configs y las texturas en la carpeta de una instancia que el jugador ya tiene en **su launcher** (Modrinth App, CurseForge, Prism/MultiMC, el oficial...). Este launcher no descarga ni ejecuta Minecraft: el juego lo inicia el jugador desde su launcher.

## Cómo lo usa un jugador

1. En su launcher, crea una instancia de la versión de Minecraft y el loader que pide la instancia (por ejemplo Minecraft 1.21.1 con Fabric).
2. En este launcher, entra en la instancia (desde el inicio o desde la barra lateral).
3. En **Carpeta de instalación** elige la carpeta de esa instancia (es obligatorio).
   - Se detecta la disposición de carpetas (mods, config, resourcepacks, saves...). Si se elige la carpeta de fuera de una instancia de Prism/MultiMC, se usa la `.minecraft` de dentro. En CurseForge y Prism/MultiMC también se lee la versión y el loader, y se avisa si no coinciden.
4. Pulsa **Instalar**. Se copian todos los archivos de la instancia (mods, resource packs, shaders, configs...) en esa carpeta, y nada más: no se instala ni se comprueba Minecraft ni el loader (Fabric, Forge, NeoForge), ni se crea ningún perfil.
5. Abre su launcher e inicia el juego desde allí.

La página de la instancia solo muestra su versión de Minecraft y loader y lo que ocupa: no enumera su contenido (cuántos mods, configs...).

**Minecraft y el loader los instala el jugador** en su propio launcher. Este launcher no los descarga, no los instala y no comprueba si están.

**Reparar** vuelve a comprobar todos los archivos. Cuando un administrador cambia la instancia en GitHub, el botón **✓ Instalado** se convierte en **Actualizar**.

**Ajustes de la instancia** (en «···», arriba a la derecha de cada una) cambia la RAM, los argumentos de Java y la resolución del perfil oficial. En otros launchers la RAM se ajusta en ese launcher.

### Pantallas

- **Aspecto:** fondo negro con estrellas que flotan y botones blancos que brillan al pasar el ratón. La animación va a 20 fotogramas por segundo, solo vuelve a pintar lo que cambia y se dibuja sin tarjeta gráfica; cuando el launcher no es la ventana activa (por ejemplo mientras juegas) frena poco a poco hasta pararse, y arranca igual de suave al volver. El logo está en `src/main/resources/mclauncher/logo.png` (icono de la ventana, de la barra de tareas y del .exe).
- **Barra lateral:** inicio, todas las instancias, nueva instancia y ajustes del launcher.
- **Condiciones de uso:** al abrir el launcher por primera vez aparecen las condiciones (texto en `src/main/resources/mclauncher/terms.txt`). Hay que leer hasta el final, marcar «He leído y acepto» y pulsar **Aceptar y continuar**; **Salir** o cerrar la ventana cierra el launcher. La aceptación se guarda en `settings.json` con la fecha. Si se cambia el texto de las condiciones, se vuelven a pedir. Se pueden releer en Ajustes → Condiciones de uso.
- **Ajustes** (rueda de la barra lateral): para todas las instancias de esta PC. A la izquierda, General (fondo animado, carpeta del launcher oficial, ventana del juego, descargas a la vez); a la derecha, tarjetas que se desplazan: Memoria, Soporte (versión y registro), Actualizaciones, Almacenamiento (espacio usado y liberar), Argumentos de Java (se quitan los que ejecutan programas o cargan agentes) y Condiciones de uso. Se guarda solo; cada instancia puede tener su propia RAM, argumentos y ventana en sus ajustes.
- **Elegir carpetas y archivos:** con el explorador de Windows. Para carpetas solo se ven carpetas.
- **Inicio:** todas las instancias con su icono y nombre.
- **Inicio:** una tarjeta ancha por instancia, con su logo (el icono sin márgenes transparentes) y su nombre.
- **Instancia:** arriba, la imagen de fondo con un degradado (o un mosaico con los colores del icono si no tiene) y el logo en el centro; debajo, el botón Instalar / Actualizar / Reparar / Instalado y Cambiar carpeta. Arriba a la derecha, «···» (ajustes, reparar, abrir carpeta) y, para los administradores, Eliminar, Ocultar y Editar archivos.
- **Clic derecho en una instancia** (barra lateral o inicio): Abrir carpeta de la instancia, Editar archivos, Exportar como .mrpack, Reparar instancia y Eliminar instancia. Los administradores también tienen **Eliminar** arriba en la página de la instancia: la quita para todos y borra sus archivos subidos que no use otra instancia.

### Qué pasa con los archivos del jugador

- Los archivos de la instancia se **sobrescriben** si cambiaron (se comparan por sha1).
- Los marcados **Solo si no existe** no se tocan si ya están (útil para `options.txt`).
- Con **carpetas limpias** (opción «Mods, resource packs y shaders») se retiran de `mods`, `resourcepacks` y `shaderpacks` los archivos sueltos que no sean de la instancia. Los ajustes del juego y de los mods (`config`...) y las carpetas que crean los mods (p. ej. un shader descomprimido) no se tocan. `config` no se limpia nunca, aunque la instancia lo ponga en la lista.
- No se tocan nunca `config/fml.toml` ni `config/neoforge-*.toml`: los crea NeoForge, y si faltan el juego puede cerrarse al arrancar.
- **Mods ocultos**: al instalar, a cada `.jar` de `mods` se le quitan el nombre visible, la descripción y los enlaces (queda como «Mod 2971e4»); sus iconos (los que indican sus datos y las imágenes de la raíz del `.jar`) se cambian por una imagen transparente, y con eso cambia su huella. A los resource packs y shaders solo se les cambia la huella (un comentario al final del zip), no su contenido. Así Modrinth, Prism o CurseForge no pueden mostrar su página, icono ni autor. Se mantienen el identificador, la versión, las dependencias, los autores, los créditos y la licencia (sin ellos el juego no carga). Dentro del juego, en `latest.log` o abriendo el `.jar` se sigue pudiendo ver qué mod es. Las instalaciones anteriores piden **Reparar** para ocultarlos. Cada archivo se prepara en `.launcher/preparando` y pasa a su carpeta ya cambiado: el original nunca está en `mods`, y si la instalación se corta, la siguiente sigue desde ahí. También cambia el nombre del archivo («mods/mod3f9a0c12b7.jar», ver `ModDisguise.installedPath`); los packs y shaders conservan el suyo porque `options.txt` y los ajustes de cada shader lo usan. En el editor los administradores siguen viendo el original.
  - **Excepciones**: a los mods de `src/main/resources/mclauncher/install/disguise-keep.txt` (por ahora FancyMenu, que si cambia su nombre o descripción muestra «Modified FancyMenu jar found!») se les dejan el nombre y la descripción; igualmente pierden el icono y los enlaces y cambia su huella. El launcher trata igual, sin estar en la lista, a cualquier mod cuyo código contenga su propia descripción. Para añadir otro, se pone su `modId` en ese archivo.
  - Las imágenes que usa el propio código del mod (p. ej. watermedia, Entity Texture Features, photon) no se vacían.
- Nada se borra al instalar: lo retirado o reemplazado va a `.launcher/backup/<fecha>/`, dentro de la carpeta de instalación. Se guardan las 3 copias más recientes.
- Antes de tocar `launcher_profiles.json` por primera vez se guarda `launcher_profiles.json.antes-instancelauncher.bak`.

## Modo administrador (crear y editar instancias)

Para crear, editar o borrar instancias hay que entrar con una **cuenta de administrador** (botón de abajo del todo de la barra lateral; ver «Contenido en GitHub»). Con la sesión iniciada aparecen el **+**, **Editar archivos** y **Eliminar**, y todo se guarda directamente en GitHub. La sesión se cierra sola tras 5 minutos sin actividad.

- Sin `vault.json` el launcher funciona como antes, con una base de datos local en este PC y cuentas de administrador locales (`database/admins.json`, PBKDF2-SHA256). Eso solo protege la interfaz.

El **+** de la barra lateral (o la tarjeta **Nueva instancia**) pide nombre, versión de Minecraft, loader y RAM, y abre la página **Archivos** de la instancia. A esa página también se llega con **Editar archivos**.

- **Arriba:** icono (clic para cambiarlo o elegir el fondo de la portada) y nombre, que se edita directamente. **Ajustes de la instancia** cambia versión, loader, RAM y demás.
- **Buscar actualizaciones:** compara los archivos de Modrinth con la última versión compatible y deja elegir cuáles actualizar.
- **Buscar en Modrinth:** mods, resource packs o shaders compatibles; **Agregar** incluye las dependencias obligatorias.
- **Copiar de otra instancia:** elige archivos de otra instancia. No se descargan ni se vuelven a subir: se apunta al mismo contenido.
- **Ocultar / Publicar:** una instancia oculta solo la ven los administradores (botón en su página, clic derecho, o al crearla). Va en `hidden.enc`, cifrada con la clave de administración, y sus archivos en `hidden/`: el launcher de un jugador no la recibe.
- **Subir archivo(s):** abre la ventana **Subir archivos**: una cola donde se sueltan o eligen archivos y carpetas (también se pueden **arrastrar desde el explorador** a la página: van a la pestaña abierta o, en Configs y Extra, a la carpeta del árbol donde se sueltan). De cada uno se ve icono, nombre, archivo, tamaño, autor (de Modrinth si lo encuentra) y descripción, y se pueden cambiar el nombre y la versión. Si ya está subido avisa: *idéntico* (por defecto **Omitir**) u *otra versión del mismo mod* (por defecto **Actualizar**, que reemplaza a la anterior); también se puede elegir **Subir igualmente**. Nada se sube hasta pulsar **Subir N**. Con varios archivos aparece una barra «Subiendo 3/12»; se guardan por tandas de 5 (un commit cada una) y la lista se va actualizando. La versión del pack sube una sola vez, al terminar, para que a los jugadores no les salga «Actualizar» a medias. Si GitHub pide ir más despacio (muchas subidas seguidas), el launcher espera lo que indica y sigue. Cada archivo puede pesar como mucho **95 MB**; si sueltas uno más grande, se avisa y se suben los demás.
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

## Linux (Arch, Ubuntu, Debian, Fedora...)

`.\gradlew.bat linux` crea `build/linux/delta-universal-launcher-<versión>-linux.tar.gz`. El jugador lo descomprime y ejecuta `sh instalar.sh` (sin sudo); después sale en su menú de aplicaciones. Usa el Java 21 del sistema (en Arch, `jre21-openjdk`) y, si falta, dice qué instalar. Como el `.exe`, lleva dentro `launcher.key` y `reader.token`: se reparte, pero no se sube al repositorio. Se actualiza solo, igual que en Windows.

Diferencias en Linux: el selector enseña las carpetas ocultas y empieza en la de Prism, Modrinth o `~/.minecraft`; carpetas y enlaces se abren con `xdg-open`; la clave de la caché se guarda en un archivo que solo lee su dueño (no hay DPAPI).

## Actualizaciones del launcher

El launcher se actualiza solo, sin reinstalar el `.exe`:

1. Al abrirse, antes de mostrar nada, y después cada 5 minutos, mira `updates/latest.json` en el repositorio de GitHub (con el token de lectura si el repositorio es privado).
2. Si hay una compilación más nueva que la suya, la descarga a `%APPDATA%\.instancelauncher\update\` y comprueba la **firma** y la **huella** (SHA-256).
3. Si la encontró al abrirse, la instala y se reinicia solo, sin preguntar (`StartupUpdate`). Sin conexión, si tarda más de 6 segundos en responder o si algo falla, se abre con la versión que ya tiene; y solo se reinicia una vez por versión. Si la encontró con el launcher ya abierto, avisa: **Reiniciar ahora** o **Más tarde**. Con «Más tarde» se usa la próxima vez que se abra. Nunca interrumpe una instalación ni una subida.
4. Al arrancar, `Boot` vuelve a comprobar firma y huella y ejecuta la versión descargada. Si no vale, ejecuta la del `.exe`.

En **Ajustes → Actualizaciones** se ve la versión y se puede buscar al momento.

**Seguridad:**
- Cada versión va firmada con Ed25519. La llave privada está solo en el PC del desarrollador (`%USERPROFILE%\.delta-launcher\update-signing.key`), nunca en el repositorio ni en el launcher, que solo trae la pública.
- Un administrador con permiso de escritura en GitHub no puede publicar código que los launchers acepten.
- Tampoco sirve cambiar los archivos descargados en el PC.
- No se puede volver a una compilación más vieja: solo se instalan números mayores.
- El jar publicado no lleva el token de lectura ni la llave del contenido: esos se siguen leyendo del `.exe` instalado.

**Red de seguridad:** si una versión no llega a abrir la ventana principal 3 veces seguidas, se descarta y el launcher vuelve a la versión del `.exe` hasta que se publique otra.

**Publicar una versión nueva** (en el PC con la llave):

1. Sube `launcherBuild` en `gradle.properties` (y `launcherVersion` si quieres).
2. Firma la versión:
   ```powershell
   .\gradlew.bat publishUpdate "-Pnotes=Qué se arregló"
   ```
   Deja en `updates/` el jar firmado, `latest.json` y `latest.sig`.
3. Haz commit de `updates/` y del código y súbelo a GitHub. Los launchers lo ven en unos minutos.

**Importante:**
- **Haz una copia de seguridad de la llave** (`%USERPROFILE%\.delta-launcher\update-signing.key`). Sin ella no se pueden publicar más actualizaciones y habría que repartir un `.exe` nuevo con otra llave.
- Los jugadores que tienen un `.exe` anterior a esta función tienen que instalar una vez el `.exe` nuevo. A partir de ahí se actualizan solos.
- Cambiar el token de lectura o la llave del contenido sí necesita un `.exe` nuevo.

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

`build` genera `build/libs/instance-launcher-<versión>-all.jar` (se abre con doble clic si hay Java 21).

### Ejecutable de Windows (.exe)

```powershell
.\gradlew.bat exe
```

Genera la carpeta `build\dist\Instance Launcher\` (unos 50 MB) con `Instance Launcher.exe` y el logo como icono. Lleva su propio Java dentro, así que el jugador no necesita tenerlo instalado. El `.exe` solo no funciona: necesita las carpetas `app` y `runtime` de al lado. Para repartirlo, usa el instalador. El icono sale de `src/main/resources/mclauncher/logo.png`; si cambias esa imagen, el siguiente `exe` usa la nueva (la convierte a .ico con `tools/MakeIco.java`).

### Instalador (lo que se reparte a los jugadores)

```powershell
.\gradlew.bat installer
```

Genera `build\installer\Instalar Delta Universal Launcher.exe` (unos 37 MB): un solo archivo con el launcher y su Java dentro. Se compila con el C# que trae Windows (.NET 4.8), sin instalar nada más. El código está en `installer/Installer.cs`. La tarea vuelve a crear el `.exe`, así que hay que cerrar el launcher si se abrió desde `build\dist`.

- Se instala solo para el usuario, en `%LOCALAPPDATA%\Programs\Delta Universal Launcher`, sin pedir permisos de administrador. Si la carpeta elegida ya tiene otras cosas, se instala en una subcarpeta.
- Crea el acceso del menú Inicio (y, si se marca, el del escritorio) y aparece en **Configuración → Aplicaciones**, desde donde se desinstala (`Desinstalar.exe`). Al desinstalar pregunta si borrar también los ajustes y la caché (`%APPDATA%\.instancelauncher`).
- Ejecutarlo otra vez sobre una instalación la actualiza. Si el launcher está abierto, ofrece cerrarlo.
- Sin firma digital, Windows SmartScreen avisa la primera vez («Windows protegió su PC»): **Más información → Ejecutar de todas formas**. Para quitar ese aviso hace falta un certificado de firma de código.
- Opciones: `/silent /dir=RUTA /nodesktop /nolaunch` (instalador) y `/silent /purge` (desinstalador).


## Estructura del código

```
src/main/java/mclauncher/
  model/     Instance, PackFile, Settings
  db/        InstanceRepository + VaultRepository (instancias en GitHub) y LocalJsonRepository (sin vault.json, o para subir las antiguas)
  vault/     contenido cifrado en GitHub: Vault (cuentas, roles, claves, edición), VaultCrypto, GitHubStore (lectura y commits),
             AdminSession (sesión de administrador con contraseña, caducidad de 5 min)
  mc/        .minecraft y JSON de versiones
  loader/    listas de versiones de loaders, Modrinth
  update/    Boot (arranque con la versión descargada), Updater (buscar, descargar, comprobar), Release (firma Ed25519), Version
  install/   comprobación de loaders (LoaderCheck), InstanceInstaller, PackSync (archivos), TargetDetector (de qué launcher es la carpeta), OfficialLauncher (perfil opcional),
             FileMetadata (datos de mods y packs) y MrpackExporter
  ui/        ventana principal, página de archivos (InstanceFilesPage), diálogos de Modrinth, ajustes
```

### Pasar la base de datos a un servidor

Implementa `db/InstanceRepository` leyendo un JSON por HTTP, usa archivos de tipo `URL` y haz que `isEditable()` devuelva `false` (oculta el modo administrador). Cámbialo en `Main.java`.

## Límites conocidos

- El launcher oficial lee los perfiles al arrancar. Si ya estaba abierto, hay que reiniciarlo para ver un perfil nuevo.
- Quilt y otros loaders no están soportados: solo se comprueban Fabric, Forge y NeoForge.
