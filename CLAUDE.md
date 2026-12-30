# T.E,G. – Te Enojaste, Gordito

Juego de conquista por turnos para Android: sin conexión, sin permisos, contra personas o bots en el mismo teléfono. El README explica
los módulos, el entrenamiento de los bots y las reglas interpretadas. Acá está lo que hace falta para seguir trabajando.

Código, interfaz, commits y conversación en español rioplatense ("vos").

## Este repositorio es público
- Nunca subir la firma (`keystore/`), contraseñas, correos, rutas de una máquina, capturas personales ni datos de quien contribuye.
- Antes de cada commit, mirar `git status` y `git diff --cached`. Lo que entra en el historial queda a la vista aunque después se borre.
- Commits con el correo `noreply` de GitHub, no con uno personal.
- No sumar permisos, internet, publicidad ni rastreo a la app. No copiar gráficos, textos ni marcas de otros juegos.

## Empezar en una máquina nueva
    tools/preparar.sh                                   # baja el SDK si falta y escribe local.properties
    ./gradlew :engine:test :app:testDebugUnitTest       # todas las pruebas, 2 a 4 minutos
    ./gradlew :app:testDebugUnitTest --tests '*cambiarDePais*'   # una sola
    ./gradlew :app:assembleDebug                        # APK para probar

Si no existe `local.properties` ni `ANDROID_HOME`, el módulo `app` no se incluye (`settings.gradle.kts`). Las dependencias
salen primero del espejo de Maven Central de Google, porque el original rechaza (429) descargas desde la nube; `ROBO_REPO` le indica otro
origen a Robolectric.

## Dónde está cada cosa
- `engine/`: `Game` (reglas y fases PLACE, ATTACK, OCCUPY, FORTIFY, OVER), `WorldMap` (países, límites, continentes), `Objectives`, `Battle`
  (probabilidades), `ClassicBot`, `TacticBot`, `SearchBot`, `Net`. Kotlin puro.
- `app/`: `GameModel` (estado, turnos, guardado), `GameScreen` (partida y controles), `MapView` (tablero, zoom, toques), `Screens` (menú,
  nueva partida, reglas, `FitScreen`), `Skins` (materiales), `CardArt`, `DiceArt`, `Ui` (`T`, `FitText`, `Btn`, `Choice`, `Sheet`).
- Los dibujos de `app/src/main/assets/estilos` salen de `tools/`; no se retocan a mano.

## Trampas del código
- `Game` no es observable: todo composable que lo lea tiene que leer antes `vm.tick`.
- El mapa se dibuja en capas guardadas. Lo que cambie su aspecto tiene que ser estado de Compose (`mutableStateOf`); con una variable
  común, la capa queda vieja. Así se rompió la luz de los vecinos al cambiar de país.
- Las pruebas capturan con `screen()` (`PixelCopy`), como lo ve un teléfono. No volver a `decorView.draw()`: redibuja todo y esconde ese error.
- `FitScreen` adapta toda la app cambiando `LocalDensity`; la letra del sistema se limita a 1,15 salvo en las reglas.
- La cámara puede estar en cualquier borde: el mapa, la columna de turnos y la barra se corren (`cuts`, `cutL`, `cutR`).
- El panel de controles mantiene la altura entre estados para que el botón "?" no salte.
- Si cambian las formas o los límites, regenerar `map.json` con `tools/genmap.py`, las capas con `tools/temas.py`, y revisar `WorldMap`.

## Decisiones tomadas (no reabrir sin que se pida)
- Nombre **T.E,G.**, con coma; "Te Enojaste, Gordito" es el subtítulo.
- Mapas: Relieve 3D (el inicial), Vitral, Mosaico, Cuero y Ébano. En todos se distinguen los continentes y la división entre Europa y Asia.
- Botones, tarjetas y dados con el material de cada mapa. Dados: plástico, vidrio ámbar, piedra romana, hueso y ébano con marfil.
- Al elegir un país se apaga todo salvo él y los vecinos que sirven para esa jugada. Se cambia de país tocando otro propio, sin soltar.
- Las fichas se incorporan por tandas: primero por países, después por cada continente, que es lo único iluminado.
  El país se elige tocándolo en el mapa, sin barra con flechas; "Atrás" vuelve a la tanda anterior.
- El porcentaje al atacar es el de conquistar el país (el inicial) o, si se elige en el menú o tocando el porcentaje, el de ganar la próxima tirada con los dados que
  tira cada uno. Con dos dados comparados puede haber empate y se muestra aparte.
- El "?" pide un consejo y, tocado otra vez, lo saca; también se saca tocando el cartel.
- Incorporar: el primer toque elige el país y cada toque más sobre el mismo suma 1, igual que el "+".
- Reagrupar: al elegir el par ya pasa 1, y cada toque más sobre el que recibe pasa otro, igual que el "+". Se puede deshacer. Al canjear se iluminan las tarjetas elegidas.
- Con 5 tarjetas el canje es opcional, como en el reglamento, pero no se recibe otra hasta hacerlo. Los bots canjean apenas pueden.
- Los nombres de los países no están siempre a la vista: aparecen al tocar un país, o todos juntos con el botón "Aa" (un toque los deja,
  apretado los muestra hasta soltar). Los dados se ven grandes sobre el tablero y son opcionales.
- Casi sin sonidos. Nada fijo que tape países: por eso los controles van en las esquinas libres.
- Los bots juegan bien en todos los modos, de 2 a 6 jugadores, y no hacen trampa. No hay juego en línea por ahora.
- Tiene que verse bien en cualquier pantalla: `DevicesTest` y `CameraTest` lo comprueban.

## Forma de trabajar
- Cambios visuales: primero mostrar propuestas en imagen, sobre el tablero real, y aplicar la elegida.
- Un error se reproduce con una prueba que falla antes de corregirlo. Mirar las capturas (`app/build/capturas`), no solo el resultado.
- Antes de entregar: todas las pruebas, el APK final instalado en un emulador o teléfono, y la firma verificada.

## Publicar una versión
1. Subir `versionCode` y `versionName` en `app/build.gradle.kts`.
2. Poner la firma en `keystore/` (`conquista.jks` y `keystore.properties` con `password` y `alias`). La guarda en privado quien mantiene el
   proyecto: hay que pedírsela, nunca crear otra, porque Android no actualiza una app firmada con otra clave.
3. `./gradlew :app:assembleRelease` y `apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk`. El SHA-256 del
   certificado, que es público, tiene que ser `05f2a45d844beff25aa0a26e6e6801e7e9f84e204844f98c601120dce86ff8db`.
4. Etiqueta `vX.Y.Z` y *Release* en GitHub con el APK, llamado `Te-Enojaste-Gordito-vX.Y.Z.apk` (GitHub cambia las comas y los
   espacios por puntos).

En una máquina sin aceleración, el emulador anda con `-accel off -no-window -gpu swiftshader_indirect` (Android 30, x86_64), pero tarda unos
10 minutos en arrancar y varios segundos en responder a cada toque.
