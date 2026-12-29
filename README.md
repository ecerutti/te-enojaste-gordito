# T.E,G. – Te Enojaste, Gordito

Juego de estrategia por turnos para Android, sin conexión, sin publicidad y sin permisos. Conquistá el mundo contra 1 a 5
rivales, personas o bots, con dominación total u objetivos secretos. Mapa, gráficos, sonidos y código propios.

![Mapa Relieve 3D](docs/relieve.jpg)

| | |
|---|---|
| ![Mapa Vitral](docs/vitral.jpg) | ![Mapa Mosaico](docs/mosaico.jpg) |
| ![Mapa Cuero](docs/cuero.jpg) | ![Mapa Ébano](docs/ebano.jpg) |
| ![Tirada de dados](docs/dados.jpg) | ![Canje de tarjetas](docs/tarjetas.jpg) |

**Para jugar:** bajá el APK de la sección *Releases* de este repositorio y abrilo en el teléfono (Android 7 o superior).

Se aceptan mejoras: abrí un *issue* para avisar de un error o proponer algo, o mandá un *pull request*.

## Licencia
[GPL v3](LICENSE), código, mapas, sonidos y redes de los bots incluidos. Podés usarlo, copiarlo, cambiarlo y distribuirlo; si
distribuís una versión modificada, tiene que llevar la misma licencia y su código fuente.

Proyecto independiente, hecho por aficionados. No está afiliado ni respaldado por los titulares de ningún juego de mesa ni de sus
marcas.

## Módulos
- `engine`: reglas, probabilidades de combate, red neuronal y bots. Kotlin puro, sin Android.
- `trainer`: evolución, entrenamiento y torneos entre bots. Corre en una PC.
- `app`: la aplicación Android (Jetpack Compose). No pide permiso de internet.
- `tools/genmap.py`: el tablero, dibujado a mano para esta app (costas y fronteras escritas como puntos). Genera `map.json`,
  comprueba que los límites y las rutas coincidan con el tablero del motor y avisa si una ruta pisa un país. Uso:
  `python tools/genmap.py app/src/main/assets/map.json` (necesita `shapely`).
- `tools/temas.py`: pinta los otros tipos de mapa sobre las mismas formas. Los estilos son `vitral`, `mosaico`,
  `cuero_negro` y `madera_ebano`.
  `R=2 SAVE=1 python tools/temas.py app/src/main/assets/map.json salida vitral` deja `vitral_fondo.webp` (el mar) y
  `vitral_capa.webp` (vidrio y plomo, encima del color de cada dueño), que van en `app/src/main/assets/estilos/`. Hay que
  repetirlo si cambia el mapa. Pide varios GB de memoria libre (necesita `numpy`, `scipy`, `shapely` y `pillow`).
- `tools/botones.py`: pinta las texturas de botones y paneles (`app/src/main/assets/estilos/botones`); los materiales de cada mapa
  se arman en `Skins.kt`.
- `tools/dados/dados.py`: dados de cada mapa y sus variantes (Python con `numpy` y `pillow`).
- `tools/tarjetas`: modelos en 3D, trazo y marcos de las tarjetas de cada mapa. `tools/tarjetas/hacer.sh carpeta` las dibuja y las deja en
  `app/src/main/assets/estilos/tarjetas` (necesita Node con `playwright` y Python con `numpy` y `pillow`).
- `tools/gensounds.py`: sintetiza los sonidos.

## Compilar
Hace falta JDK 17 o superior. En Linux o Mac, `preparar.sh` baja el SDK de Android si no está; en Windows, abrí la carpeta con Android
Studio.

    git clone https://github.com/ecerutti/te-enojaste-gordito
    cd te-enojaste-gordito
    tools/preparar.sh
    ./gradlew :engine:test :app:testDebugUnitTest

`DevicesTest` recorre toda la app en 14 pantallas (teléfonos chicos y alargados, tabletas, plegables, ventana vertical y letra grande) y falla si
un texto se corta o un botón queda chico o afuera. `CameraTest` hace lo mismo con la cámara en siete lugares. Las capturas quedan en
`app/build/capturas`.

Para armar el APK:

    ./gradlew :app:assembleRelease

La firma no está en el repositorio. Para firmar tu versión, poné en `keystore/` un `conquista.jks` y un `keystore.properties` con las
claves `password` y `alias`; sin eso sale un APK sin firmar. Para probar en tu teléfono alcanza con `./gradlew :app:assembleDebug`.

[CLAUDE.md](CLAUDE.md) resume las decisiones de diseño y las trampas del código; sirve para seguir el proyecto con Claude Code o sin él.

## Entrenar y medir
    ./gradlew :trainer:installDist
    T=trainer/build/install/trainer/bin/trainer
    # 1. evolucionar los pesos tácticos: primero para todo, después afinar cada modo
    $T evolve out t_all.bin min 6 threads 4 mode all
    for m in dom dom2 obj; do $T evolve out t_$m.bin from t_all.bin min 8 threads 4 mode $m sigma .2; done
    $T pack out tactic.bin dom t_dom.bin duel t_dom2.bin obj t_obj.bin
    # 2. red de valor, aprendida de partidas entre esos bots
    $T value out net.bin tac tactic.bin min 9 threads 4 h1 96 h2 32
    # 3. medir: un asiento de A contra B en todos los demás
    $T duel a search:net.bin tac tactic.bin b tactics games 150 sims 48 modes dom6,dom4,obj5
    cp net.bin tactic.bin app/src/main/assets/

Rivales posibles en `duel`: `classic`, `tactics`, `tactic:archivo`, `net:archivo`, `search:archivo`.

## Cómo piensan los bots
- **Recluta** (`ClassicBot`): reglas fijas, como los juegos viejos.
- **General** (`TacticBot`): puntúa cada jugada con 36 pesos (continentes, fronteras, rivales por eliminar, tarjetas,
  objetivo). Los pesos salen de una evolución por torneos, con un juego de pesos por modo. **Oficial** es igual con ruido.
- **Mariscal** (`SearchBot`): para cada decisión prueba varias alternativas; juega muchas veces el resto de su turno y la
  respuesta de todos los rivales, y una red neuronal estima la chance de ganar que quedó. Solo se aparta de la jugada
  táctica si la ventaja supera el ruido de la medición.

Ninguno hace trampa: antes de simular se mezclan las tarjetas que no se ven, se olvidan los objetivos ajenos y se usan
otros dados. `SearchBotTest` lo comprueba.

El entrenamiento por autojuego de la red contra sí misma se probó y se descartó: empeoraba con el tiempo.

## Reglas que hubo que interpretar
- Las fuentes consultadas se contradicen en algunos objetivos: se eligió una sola versión de cada uno.
- «3 países limítrofes entre sí» se cumple con una cadena de 3 conectados.
- Objetivos secretos: desde 3 jugadores.
- Las tarjetas de un jugador eliminado vuelven al mazo.
