#!/bin/sh
# Instala (o actualiza) el launcher para tu usuario, sin sudo. No borra nada.
set -e

if [ "$(id -u)" = 0 ]; then
    echo "Ejecútalo con tu usuario normal, sin sudo: se instala en tu carpeta personal." >&2
    exit 1
fi

datos=${XDG_DATA_HOME:-$HOME/.local/share}
app=$datos/delta-launcher
bin=$HOME/.local/bin
menu=$datos/applications/delta-launcher.desktop
aqui=$(dirname "$(readlink -f "$0")")

mkdir -p "$app" "$bin" "$datos/applications"
# Primero con otro nombre: así se puede reinstalar aunque el launcher esté abierto.
for f in launcher.jar delta-launcher logo.png; do
    cp "$aqui/$f" "$app/$f.nuevo"
    mv -f "$app/$f.nuevo" "$app/$f"
done
chmod 755 "$app/delta-launcher"
ln -sf "$app/delta-launcher" "$bin/delta-launcher"

cat > "$menu" <<FIN
[Desktop Entry]
Type=Application
Name=Delta Universal Launcher
Comment=Launcher de instancias de Minecraft
Exec="$app/delta-launcher"
Icon=$app/logo.png
Terminal=false
Categories=Game;
StartupWMClass=mclauncher-update-Boot
FIN
if command -v update-desktop-database >/dev/null 2>&1; then
    update-desktop-database "$datos/applications" >/dev/null 2>&1 || true
fi

echo "Instalado. Ábrelo desde el menú de aplicaciones: «Delta Universal Launcher»."
echo
"$app/delta-launcher" --comprobar || true
