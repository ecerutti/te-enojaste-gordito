#!/bin/bash
# Dibuja las 20 tarjetas y las deja en app/src/main/assets/estilos/tarjetas. Uso: tools/tarjetas/hacer.sh carpeta_de_trabajo
# Necesita Node con playwright (y su Chromium) y Python con numpy y pillow (PY=ruta/al/python).
set -e
D=$(cd "$(dirname "$0")" && pwd); A=$D/../../app/src/main/assets/estilos/tarjetas; PY=${PY:-python3}; mkdir -p "$1" "$A"; cd "$1"; cp "$D"/*.js "$D"/*.py .
[ -d node_modules/three ] || { [ -f package.json ] || npm init -y >/dev/null; npm i three@0.170 esbuild @fontsource/noto-serif @fontsource/roboto >/dev/null; }
export NODE_PATH=$(npm root -g)
npx esbuild modelos.js --bundle --outfile=modelos.bundle.js --log-level=error
P="vitral_ship vitral_cannon vitral_balloon vitral_castle $(for t in mosaico cuero ebano; do for k in ship cannon balloon star; do echo ${t}_$k; done; done)"
node relieve.js ship cannon balloon star; node pasadas.js $P; $PY trazo.py $P; node componer.js salida
$PY -c "
import glob,os,sys
from PIL import Image
for f in glob.glob('salida/*.png'): Image.open(f).convert('RGB').resize((600,720),Image.LANCZOS).save(os.path.join(sys.argv[1],os.path.basename(f)[:-4]+'.webp'),quality=86,method=6)" "$A"
