#!/bin/bash
# Deja lista una máquina Linux o Mac nueva para compilar y probar. Uso, desde la raíz del repo: tools/preparar.sh
# Necesita JDK 17 o superior, curl y unzip. Si ya hay un SDK de Android en ANDROID_HOME, lo usa; si no, lo baja a ~/android-sdk
# (unos 500 MB) y acepta sus licencias. Anota la ruta en local.properties, que no se publica. Se puede repetir sin problema.
set -euo pipefail
cd "$(dirname "$0")/.."
command -v java >/dev/null || { echo "Falta Java: instalá un JDK 17 o superior."; exit 1; }
SDK=${ANDROID_HOME:-$HOME/android-sdk}; M=$SDK/cmdline-tools/latest/bin/sdkmanager
if [ ! -d "$SDK/platforms/android-35" ] || [ ! -d "$SDK/build-tools/35.0.1" ]; then
  if [ ! -x "$M" ]; then
    case $(uname) in Darwin) S=mac;; *) S=linux;; esac
    T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
    curl -fsSL -o "$T/t.zip" "https://dl.google.com/android/repository/commandlinetools-$S-11076708_latest.zip"
    unzip -q "$T/t.zip" -d "$T"; mkdir -p "$SDK/cmdline-tools"; mv "$T/cmdline-tools" "$SDK/cmdline-tools/latest"
  fi
  (yes || true) | "$M" --sdk_root="$SDK" --licenses >/dev/null
  "$M" --sdk_root="$SDK" "platform-tools" "platforms;android-35" "build-tools;35.0.1" >/dev/null
fi
[ -f local.properties ] && grep -q '^sdk.dir=' local.properties || echo "sdk.dir=$SDK" >> local.properties
echo "Listo. SDK en $SDK. Probá: ./gradlew :engine:test :app:testDebugUnitTest"
[ -f keystore/conquista.jks ] || echo "Sin la firma en keystore/: podés compilar y probar, pero no armar un APK que actualice al publicado."
