# Arquitectura — Ginny Frontend

> **Nota (2026-12-10):** el proyecto Android cambió de licencia, de **MIT a GPL-3.0**, para ser compatible con
> LibretroDroid (GPL-3.0) y con los cores de libretro de la emulación integrada (ver
> [plan-emulacion-integrada.md](plan-emulacion-integrada.md)). `LICENSE` contiene el texto de la GPL-3.0; los textos
> de LibretroDroid y de cada core que Ginny puede instalar están en `licenses/` y en Configuración → Créditos. El
> repositorio desktop y Ginny Assets Manager no cambian de licencia.

> **Nota (2026-10-13):** `ginny.cfg` ya no guarda la carpeta de ROMs, las carpetas de ROMs por sistema ni `lastScanAt`
> (son de cada dispositivo; ver `DEVICE_LOCAL_KEYS` en `GinnyConfigRepository`). Sí guarda `themeMode` y `favorites`, y
> conserva las claves desconocidas al reescribirse.

> **Nota (2026-10-14):** la capa `ui/` fue **reconstruida paso a paso** (etapas 1 y 2, ver
> [plan-reconstruccion-ui.md](plan-reconstruccion-ui.md) y [pendientes-etapa-2.md](pendientes-etapa-2.md)) y el
> respaldo de la UI anterior (`docs/ui-legacy/`) se retiró; si hiciera falta, queda en el historial de git. Este
> documento describe la UI actual (secciones «Estructura de paquetes», «La grilla», «Interfaz actual»); las
> menciones a `PagedFocusGrid`, `TopBar`, `GinnyNavHost`, `GameOptionsDialog` y similares que queden en otros
> apartados son históricas. La capa de datos, lanzadores y audio no cambiaron.

## Stack elegido

**Kotlin nativo + Jetpack Compose.**

Se evaluó Flutter como alternativa (mencionada como opción en el prompt original), pero se
descartó por:

- El requisito central de navegación por D-Pad/gamepad físico se apoya directamente en el modelo
  de eventos de `KeyEvent`/`MotionEvent` de Android y en el sistema de foco de Compose
  (`Modifier.onKeyEvent`, `FocusRequester`) — en Flutter esto exige puentear por platform channels
  o depender de paquetes de terceros con soporte desigual.
- El scroll-snap centrado personalizado (sección "Contenedor central") es más directo de construir
  a mano sobre `LazyVerticalGrid` + `LazyGridState.animateScrollToItem` que replicando el mismo
  comportamiento sobre un `ScrollController` de Flutter.
- Sin dependencia de Play Services, el acceso a `Intent`s explícitos hacia RetroArch/Dolphin/PPSSPP
  es una API de plataforma directa en Kotlin; en Flutter requeriría un plugin de intents.
- Consumo de batería y rendimiento de animaciones: Compose sobre Kotlin nativo evita el overhead
  del engine de Flutter, relevante en hardware de retroconsola de gama baja.

## Estructura de paquetes

```
app/src/main/java/com/ginny/frontend/
├── MainActivity.kt          # Shell único, modo inmersivo; manejo global de B / Menú / Y por hardware (dispatchKeyEvent)
├── GinnyApplication.kt      # Punto de entrada del contenedor de DI manual
├── di/AppContainer.kt       # DI manual (repos + casos de uso), sin Hilt — la app es chica
├── data/
│   ├── model/                # SystemId, SystemDefinition, SystemCatalog (catálogo hardcodeado), EmulatorTarget,
│   │                          # RetroArchCore, GameEntry, RomOrganization, ButtonLayout, MusicTrack
│   ├── SettingsRepository.kt  # DataStore Preferences: filas de grilla, carpetas, emulador/core por sistema,
│   │                          # volúmenes, mapeo de botones, tema, favoritos, pantalla de bienvenida pendiente
│   ├── GinnyConfigRepository.kt # Lee/escribe ginny.cfg en la Carpeta de Usuario (ver docs/ginny-frontend.md)
│   ├── RomRepository.kt       # Escaneo de ROMs vía SAF (DocumentFile), filtrado por extensión
│   ├── GameIndexRepository.kt # Fachada sobre Room: caché de la última corrida de escaneo
│   ├── db/                    # Room: ScannedGameEntity, ScannedGameDao, GinnyDatabase
│   ├── AssetRepository.kt     # Íconos, logos de sistema y diccionario de nombres (names.json) desde Assets/
│   ├── MusicRepository.kt     # Pistas de música de fondo (embebidas + Interface/Background Music)
│   ├── StorageBootstrapper.kt # Crea Assets/<sistema>/{icons/, system.png} en la carpeta de Usuario
│   ├── scrap/                 # Scrapper (ScreenScraper + SteamGridDB): clientes, almacenamiento en Assets/,
│   │                          # orquestador del lote. Ver «Scrapper» más abajo
│   └── ButtonMapping.kt       # Mapeo lógico -> keycode físico remapeable
├── launch/                   # Patrón Strategy: un LauncherStrategy por emulador (RetroArch, Dolphin, melonDS,
│                              # genérico por ACTION_VIEW) + GameLauncher (caso de uso)
├── emulation/                # Emulación integrada (LibretroDroid, GPL-3.0): EmulationActivity, catálogo de cores
│                              # integrados (InternalCore), RomLoader. Ver «Emulación integrada» más abajo
├── audio/SoundManager.kt     # SoundPool (foco / activar / volver) + MediaPlayer en loop (música de fondo)
├── system/BatteryObserver.kt # Heurística de batería no confiable (ver sección abajo)
├── util/SafUtils.kt
└── ui/
    ├── GinnyApp.kt            # Raíz: fondo, cabecera/contenido/pie, pantallas, modales y su orden de prioridad
    ├── theme/                 # Paleta OKLCH por matiz (4 temas + Ciclo animado), tipografía M PLUS Rounded 1c
    ├── layout/                # Header, Content (flecha · grilla · flecha) y Footer: las tres filas de toda pantalla
    ├── components/            # Container (vidrio), Icon, ButtonLegend, GinnyMenu (desplegable propio), PageIndicator,
    │   │                      # DeviceStatus/BatteryIcon, ScrapActivityIcon, GeometricBackground…
    │   ├── game/              # Element (tarjeta), ElementGrid (grilla paginada), GridNavigation (aritmética pura),
    │   │                      # Cursor, PageArrow
    │   ├── box/               # GameBox3D / BoxGeometry: la caja del juego en 3D
    │   └── settings/          # SettingsControls (filas, botones, desplegable…) y SettingsNavigation
    │                          # (foco por cruceta + cursor en Configuración)
    ├── modifiers/             # Backdrop (vidrio desenfocado), InnerShadow
    ├── display/               # Pantalla secundaria (consolas de doble pantalla)
    ├── navigation/Screen.kt   # Screen.Systems | Screen.Games(scope, title): estado simple, sin NavHost
    ├── util/                  # AppContainer, LocalSoundManager, DrawableUri
    └── screens/
        ├── systems/           # SystemsScreen + ViewModel (grilla de sistemas con logos, Favoritos)
        ├── games/             # GamesScreen + ViewModel, GameModal (+ diálogos, video, picker de ícono), GamesScope
        ├── settings/          # SettingsModal: barra lateral + Interfaz / Carpetas / Sistemas / Scrapper / Créditos
        ├── scrap/             # ScrapLaunchModal, ScrapProgressModal, ScrapViewModel
        ├── welcome/           # WelcomeScreen: primer arranque (carpetas, escaneo)
        └── exit/              # ExitConfirmModal: «Cerrar Ginny» desde Sistemas
```

## Gestión de estado

- **ViewModel + StateFlow** por pantalla (`SystemsViewModel`, `GamesViewModel`,
  `SettingsViewModel`, `ScrapViewModel`), instanciados con `viewModelFactory { initializer { } }`
  contra el `AppContainer` — no se usa Hilt/Dagger: la superficie de la app no lo justifica.
- **DataStore Preferences** (`SettingsRepository`) para toda la configuración persistente: filas de
  grilla, URIs de carpetas (ROMs/Usuario), emulador y core por sistema, override
  de package de PS2, volúmenes, mapeo de botones.
- El foco del grid (`focusedIndex`) vive en el ViewModel de cada pantalla, no en el componente de
  grid, para sobrevivir recomposiciones y ser reutilizable entre pantallas.
- **Room** (`data/db/`) cachea el resultado del último escaneo de ROMs — el catálogo de sistemas
  sigue siendo estático (`SystemCatalog`), pero la lista de *juegos* ya no se deriva en vivo. Detalle
  y motivación en "Caché de biblioteca" más abajo.

## La grilla (`ElementGrid`)

Pieza más compleja de la UI, en `ui/components/game/ElementGrid.kt` + `GridNavigation.kt` (aritmética pura, sin
Compose, para razonar la navegación por separado del layout). La usan Sistemas y Juegos a través de `ui/layout/Content.kt`
(flecha izquierda · grilla · flecha derecha). Modelo de **páginas discretas**:

- Lado del elemento = `(alto disponible − separaciones) ÷ filas`, así siempre caben exactamente las filas pedidas;
  columnas = las que entren en el ancho. Una página son `columnas × filas` elementos; si no se llena, el resto son
  huecos (`Element(empty = true)`, los puntos blancos) para que la grilla conserve su forma — también mientras carga.
- Las filas (Configuración > Interfaz) llegan como `Int?`: hasta leer el ajuste no se dibuja la grilla, para que no
  cambie de forma al llegar el valor real.
- Navegación: cruceta y L/R leídas con el `ButtonMapping` remapeable (no hardcodea `KEYCODE_DPAD_*`); izquierda/derecha
  no hacen wrap a la fila adyacente; L/R y las flechas táctiles cambian de página. El cursor (`Cursor`) se desliza al
  elemento nuevo y «rebota» contra los bordes.
- El índice seleccionado vive en el ViewModel de cada pantalla, no en la grilla. Hacia afuera la grilla informa el
  elemento seleccionado y las páginas (`onSelectionChanged` / `onPagingChanged`) para que el pie los muestre.
- Cada `Element` aparece con un fade cuando su imagen está lista; la sombra entra después del fade (con opacidad < 1
  la capa recortaría la sombra).
- B nunca forma parte de la navegación por foco: lo atiende `MainActivity.dispatchKeyEvent` (y `BackHandler`s en
  `GinnyApp`), sin importar qué composable tenga el foco.

## Caché de biblioteca (Room)

Con muchos sistemas/juegos configurados, escanear la carpeta de ROMs completa vía SAF en cada
apertura de Sistemas/Juegos (como hacía v1) se vuelve visiblemente lento — SAF/`DocumentFile` es
mucho más costoso que I/O de archivo normal. Se resolvió así:

- **`RomRepository.scanAllSystems`** hace el walk completo (todos los sistemas) y solo se dispara
  desde un botón explícito, "Escanear biblioteca", en Settings > Carpetas, al lado del selector de
  Carpeta de ROMs (`SettingsViewModel.scanLibrary`). No corre en ningún otro momento — ni al cambiar
  las URIs de carpetas, ni al navegar.
- El resultado se persiste íntegro en **Room** (`data/db/GinnyDatabase.kt`, tabla `scanned_games`
  vía `ScannedGameDao`), reemplazando la tabla entera (`replaceAll`: borra + reinserta) en vez de
  mergear incrementalmente — más simple y evita lidiar con juegos borrados/renombrados en disco desde
  el último escaneo.
- **`GameIndexRepository`** es la única fachada de lectura sobre esa tabla; `SystemsViewModel` y
  `GamesViewModel` la consumen vía `Flow`, así que la UI se actualiza sola apenas termina un escaneo,
  sin necesidad de recargar la pantalla.
- **Por qué Room y no un archivo JSON en `filesDir`**: Room es el mecanismo estándar de Android para
  exactamente este patrón (índice cacheado que la UI observa reactivamente), integra `Flow` de forma
  nativa sin deserializar todo a memoria en cada lectura, y escala mejor si la biblioteca crece a
  miles de juegos. El costo es una dependencia nueva (`androidx.room` + plugin `kapt`, agregado a
  `build.gradle.kts`) que el proyecto no tenía — se evaluó y se consideró que valía la pena frente a
  la alternativa más liviana (JSON), dado que el propósito explícito de esta caché es evitar
  relecturas repetidas de disco.
- El botón "Y Recargar" que ya existía en las pantallas de Sistemas/Juegos se mantuvo, pero ahora es
  solo una relectura manual de la caché (`ViewModel.reload()`) — no dispara un escaneo de SAF. Es
  redundante con el `Flow` reactivo en la práctica, pero se dejó funcional (no como no-op) para no
  repetir el bug de "botón que no hace nada" que motivó esta caché en primer lugar.
- `SettingsRepository.lastScanAt` (DataStore) guarda el timestamp del último escaneo completado, para
  mostrarlo en Settings y para que los mensajes de estado vacío en Sistemas/Juegos puedan sugerir
  "Escaneá la biblioteca" en vez de sonar como que la carpeta de ROMs está mal configurada.
- **`ScanProgressDialog` con alto fijo y cancelación (agregado 2026-08-11)**: el modal original dejaba
  crecer la lista de sistemas escaneados sin límite, así que con muchos sistemas terminaba más alto
  que la pantalla. Ahora la lista vive en un `Column` de alto fijo (`EntriesBoxHeight = 260.dp`) con
  su propio `verticalScroll`, dentro de una caja con borde punteado (dibujado a mano vía
  `Modifier.drawWithContent` + `PathEffect.dashPathEffect`, Compose no trae uno nativo). El título
  muestra el `CircularProgressIndicator` junto al texto en vez de metido en la lista. El botón de
  acción mientras escanea dice "Detener" y ahora cancela de verdad: `SettingsViewModel.scanLibrary`
  guarda el `Job` del `viewModelScope.launch` y `stopScanning()` lo cancela — como
  `GameIndexRepository.replaceAll` recién corre al final del escaneo, cancelar a mitad de camino no
  deja resultados parciales persistidos.

## Lanzamiento de emuladores

Patrón Strategy (`LauncherStrategy`), una implementación por emulador:

- **RetroArch**: intent explícito contra `com.retroarch(.aarch64)/.../RetroActivityFuture` con
  extras `ROM` y `LIBRETRO` (ruta al core `.so`) — esquema documentado y usado por otros frontends
  de terceros. El extra `STATE_SLOT` para forzar un save-state al iniciar se envía "a ver si pega":
  no hay confirmación oficial de que RetroArch lo respete en todas las builds (ver README).
- **Dolphin / PPSSPP / AetherSX2 / Redream**: `ACTION_VIEW` genérico + `setPackage(...)` + permiso
  de lectura sobre el Uri del ROM. Se eligió este enfoque, más portable, en vez de apuntar a una
  Activity interna específica de cada emulador, porque el prompt mismo señala que esos esquemas
  "hay que verificar" — apuntar a una clase interna que cambie de versión rompería el launcher.
- El package de PS2 y de Switch son configurables en Settings (`SystemDefinition.supportsPackageOverride`)
  vía una clave genérica por sistema en `SettingsRepository.packageOverrideFor` — no hardcodeados,
  porque en ambos casos el ecosistema de apps es inestable (forks, o directamente sin emulador
  Android confirmado todavía en el caso de Switch).
- **Emulador no instalado**: cuando `LaunchResult.EmulatorNotInstalled` llega hasta `GamesScreen`, el modal del juego lo
  avisa y deja elegir otro emulador / core / package para ese sistema sin salir de la pantalla (los mismos controles de
  «Gestión de juegos»); `GamesViewModel` expone `settingsRepository` / `assetRepository` directamente.

## Emulación integrada (agregada 2026-12-10, plan en [plan-emulacion-integrada.md](plan-emulacion-integrada.md))

> Estado: **fase 5** (instalar y jugar). Ginny (integrado) es el emulador por defecto de NES, SNES, GB, GBC, GBA y
> Genesis; quien ya había elegido otro lo conserva (`emulatorFor` lee primero lo guardado). Si el emulador elegido es
> RetroArch y no está instalado, el modal del juego ofrece «Usar Ginny y jugar» (`GameDialog.SwitchToIntegrated`,
> `GamesViewModel.switchEmulatorAndLaunch`), que lo guarda para ese sistema y abre el juego. Créditos y `licenses/`
> cubren LibretroDroid y los 5 cores.
>
> **Master System y Game Gear** (2026-12-12): los juega el mismo core Genesis Plus GX; solo se añadieron al catálogo
> (`GINNY` primero y por defecto) y a `InternalCores`. «Definir botones» muestra 1 y 2 (B y A del RetroPad) y Start.
>
> **PC Engine y Neo Geo Pocket / Color** (2026-12-12): cores Beetle PCE Fast y Beetle NeoPop (descargables, ~0,4 y ~0,2 MB;
> sus `.so` existen en el buildbot arm64). `GINNY` primero y por defecto; «Definir botones»: PC Engine I y II (A y B del
> RetroPad) + Select y Run; Neo Geo Pocket A, B y Option. **Juegos de CD** (`.cue`, `.ccd`, `.chd`, `.m3u`;
> `InternalCores.cdRomExtensions`): no se cargan en memoria ni se copian a caché. El core los lee por su **ruta real**
> (`SafUtils.realPathOrNull(romUri)` → `gameFilePath`), lo que exige el permiso `MANAGE_EXTERNAL_STORAGE` («Acceso a todos
> los archivos»). `GameLauncher` devuelve `LaunchResult.NeedsAllFilesAccess` si falta y `GameModal` muestra
> `AllFilesAccessDialog` («Abrir ajustes»); `EmulationActivity` lo revalida y falla con mensaje si la ruta no se puede
> leer. La **BIOS** (PC Engine CD: `syscard3.pce`) se toma de `BIOS/` en la Carpeta de Usuario (`UserSaveSync.pullBios`)
> hacia el directorio de sistema del core, y `InternalCores.missingCdBios` avisa si falta. Se descartó el sistema de
> archivos virtual de LibretroDroid (`gameVirtualFiles`): su VFS es v2 y no ofrece `stat`, que muchos cores usan para
> comprobar que existe cada pista. Solo PC Engine CD por ahora; PS1 y otros usarán el mismo camino.
>
>
> **PlayStation** (2026-12-13): core `pcsx_rearmed` (PCSX ReARMed, ~0,5 MB; existe para arm64 en el buildbot), `GINNY`
> primero y por defecto. Siempre por ruta real (`InternalCores.needsRealPath`, con «Acceso a todos los archivos»), en
> cualquier formato (`.cue`, `.chd`, `.iso`, `.pbp`, `.m3u`). BIOS opcional (sin ella emula la suya); si está en `BIOS/` de
> la Carpeta de Usuario se copia al directorio de sistema (`scph5501.bin`, `scph5500.bin`, `scph5502.bin`, `scph7001.bin`,
> `scph1001.bin`, `scph101.bin`, `psxonpsp660.bin`; nombres sacados del `.so`). «Definir botones»: B, A, Y, X (Cruz,
> Círculo, Cuadrado, Triángulo), L, R, L2, R2, Select y Start. Los sticks analógicos van al core sin reasignarse.
>
> **Arcade: Neo Geo, FinalBurn Neo y MAME** (2026-12-13): cores `fbneo` (Neo Geo y FBNeo, ~18 MB) y `mame2010` (MAME, ~17 MB),
> con `GINNY` primero y por defecto. Usan el mismo camino que los CD (`InternalCores.needsRealPath`): el ROM es un `.zip`
> que depende del romset padre y de la BIOS (`neogeo.zip`) en **su misma carpeta**, así que el core recibe la ruta real
> en vez de una copia en caché, y hace falta «Acceso a todos los archivos». «Definir botones»: B, A, Y, X, L, R, Select
> (monedas) y Start. El romset debe coincidir con la versión del core (FBNeo nightly; MAME 2010 ≈ 0.139).

> **Proceso separado para el juego** (2026-12-12): `EmulationActivity` corre en `android:process=":emu"`. Si un core
> nativo se cae, cae ese proceso y Ginny sigue viva (al volver, `MainActivity.onResume` ve la marca del core roto y
> pregunta «¿Quitarlo?»). Consecuencias de diseño:
> - **Sin `AppContainer` en `:emu`:** `GinnyApplication` solo lo crea en el proceso principal (arrancaría la sincronización
>   de `ginny.cfg` con un DataStore desactualizado). El juego usa `EmulationEnv` (ajustes, música, cores, marca de arranque).
> - **DataStore: un solo proceso escribe.** `:emu` solo lee; el shader y los controles que el juego guarda van por
>   `EmulationPrefsBridge` (broadcast explícito, no exportado) a `EmulationPrefsReceiver`, que escribe en el proceso principal.
> - **`CoreLaunchGuard` es un archivo** (`filesDir/core_launch_guard.txt`, con fsync): SharedPreferences no se comparte bien
>   entre procesos.
> - **Fin del juego:** `EmulationProcess.retire` espera (hasta 10 s) a que terminen las copias a la Carpeta de Usuario
>   (`UserSaveSync.flush`) y mata el proceso `:emu`, salvo que ya se haya abierto otro juego en él. Cada partida empieza con
>   el estado nativo del core limpio.
>
> **Scroll en Configuración:** `SettingsNavigation.ensureVisible` ya no salta a los extremos (arriba del todo / abajo
> del todo) si con eso el control enfocado queda fuera de pantalla (pasaba con «Descargar cores», bajo la lista).
>
> **Cores fuera del APK** (2026-12-12): los `.so` ya no van en `jniLibs` (el APK pesa ~22 MB menos y los cores se
> actualizan a otro ritmo que la app). Se instalan en `filesDir/cores/` por descarga o importación. Al pulsar Jugar con
> un core que falta, `GameLauncher` devuelve `LaunchResult.CoreMissing` y el modal del juego ofrece «Descargar y jugar»
> (`DownloadCoreDialog`, `CoreRepository.installFromBuildbot`). El primer juego de cada sistema exige internet o importar
> el core. Además, al terminar el escaneo de la bienvenida
> (`WelcomeScreen`, fase `Cores`), si la biblioteca tiene sistemas que se juegan con Ginny (integrado) y faltan sus cores,
> se ofrece «Descargar ahora» (los baja uno a uno, con reintento si fallan) o «Más tarde»; si no falta ninguno, el paso
> se omite. `ScanProgressEntry` guarda ahora el `systemId` para saber qué cores necesita la biblioteca.

Ginny puede emular por sí misma con cores de libretro que se descargan o se importan (no vienen en el APK). Es una opción más por sistema
(`EmulatorTarget.GINNY`, «Ginny (integrado)»); RetroArch y el resto de emuladores externos no cambian. El emulador por
defecto de cada sistema sigue siendo el de antes (cambiará en la fase 5): para probarlo hay que elegir «Ginny
(integrado)» en Configuración → Sistemas.

- **Dependencia**: LibretroDroid `0.14.0` desde JitPack (`maven("https://jitpack.io")` limitado a su grupo en
  `settings.gradle.kts`). Se verificó contra el código fuente de la 0.14.0: `GLRetroView(context, GLRetroViewData)`,
  `GLRetroViewData.{coreFilePath, gameFilePath, systemDirectory, savesDirectory, saveRAMState, shader}`,
  `sendKeyEvent` / `sendMotionEvent`, `serializeState` / `unserializeState`, `serializeSRAM` / `unserializeSRAM`,
  `ShaderConfig.{Default, CRT, LCD, Sharp}`. La rama `master` de LibretroDroid ya cambió a otra API
  (`LibretroDroidSession`), pero aún no está publicada: **no actualizar la dependencia sin revisar el código**.
- **Cores**: `.so` de arm64-v8a del buildbot de libretro, instalados en `filesDir/cores/` (no en el APK): mGBA (GBA, y
  también GB/GBC), FCEUmm (NES), Snes9x (SNES), Gambatte (GB, GBC) y Genesis Plus GX (Genesis, Master System y Game
  Gear). `dlopen` desde `filesDir/cores/` funciona con `targetSdk 34` (probado en el Odin 2 Portal). `ndk.abiFilters = arm64-v8a`: el APK ya no incluye
  otras ABI (no instala en emuladores x86 de Android Studio). Catálogo en `emulation/InternalCore.kt`.
- **Lanzamiento**: `InternalLauncher` (siempre «instalado», sin `storeUrl`) arma un `Intent` explícito a
  `EmulationActivity` con la URI del ROM como `data` y extras (sistema, core, nombre del archivo); `GameLauncher`
  resuelve el core integrado (por ahora el primero del catálogo que soporta el sistema).
- **ROM**: `RomLoader` lee la URI SAF con `contentResolver.openInputStream`. Un `.zip` se descomprime en memoria y se
  usa su primer archivo con extensión de ROM. Tope de 128 MB. `EmulationActivity` lo escribe en `cacheDir/rom/<nombre>`
  y se lo pasa al core **por ruta** (`gameFilePath`), no como bytes: FCEUmm declara `need_fullpath` y con
  `gameFileBytes` LibretroDroid le da `data = null` y el core rechaza el juego («El core falló (código 1)» =
  `ERROR_LOAD_GAME`). Por ruta funcionan los cores de ambos tipos (si no hace falta la ruta, LibretroDroid lee el archivo).
  Se conserva el nombre y la extensión originales y la carpeta se borra al cerrar el juego.
- **Espejo en la Carpeta de Usuario** (`UserSaveSync`): la copia de trabajo sigue siendo local, y las partidas se
  duplican en `<Carpeta de Usuario>/Saves/<sistema>/<juego>.srm` y `.../States/<sistema>/<juego>/<id>.*` (para
  Syncthing y copias). Al abrir un juego, `pull` trae a local lo que en la Carpeta de Usuario sea más nuevo (tolerancia
  2 s) o falte; tras guardar la SRAM o una partida, `push` copia en segundo plano, en orden y a nivel de proceso (sobrevive
  al cierre de la Activity). Tras el `pull`, `pushNewer` sube lo local que falte en la carpeta o sea más nuevo (partidas
  anteriores al espejo). Sin Carpeta de Usuario o con error, el juego sigue solo en local.
- **SRAM** (partidas del propio juego): `getExternalFilesDir/saves/<sistema>/<juego>.srm`. Se carga con
  `saveRAMState` al iniciar y se escribe (archivo temporal + renombrado) en `onPause`, **antes** de `super.onPause()`:
  con la vista ya pausada, el hilo de emulación no atiende `serializeSRAM` y la llamada se bloquearía. Solo se guarda
  si el core llegó a dibujar un frame. BIOS opcionales: `getExternalFilesDir/bios/`.
- **Entrada** (mapeo fijo, la fase 3 lo hará configurable): `dispatchKeyEvent`/`dispatchGenericMotionEvent` de la
  Activity reenvían el gamepad al core, con A/B y X/Y intercambiados (layout RetroPad). Con el menú abierto no llega
  nada al core: las teclas se traducen con el `ButtonMapping` de Ginny y navegan el menú.
- **Música de fondo**: se pausa sola porque `MainActivity.onPause` ya llama a `pauseMusic()` al quedar detrás de
  `EmulationActivity`, y se reanuda en su `onResume`. La Activity crea su propio `SoundManager(withMusic = false)`
  solo para los efectos del menú (`playOpenModalSound`, `playFocusSound`, `playActivateSound`, `playBackSound`).

### Cores: selección, importación y core roto (fase 4)

- **Catálogo** (`emulation/InternalCore.kt`): id, nombre, `soFileName` y sistemas de cada core; `InternalCores.defaultFor`
  da el de por defecto (NES FCEUmm, SNES Snes9x, GB/GBC Gambatte, GBA mGBA, Genesis, Master System y Game Gear con Genesis Plus GX).
  `EmulatorTarget.GINNY` está en `availableEmulators` de NES, SNES, GB, GBC, GBA y Genesis, **sin ser el predeterminado**
  (eso es la fase 5). El core elegido por sistema se guarda en DataStore (`internal_core_<SISTEMA>`,
  `SettingsRepository.internalCoreFor`) y `GameLauncher` lo pasa en `LaunchRequest.internalCoreId`. En Configuración →
  Sistemas, con «Ginny (integrado)» elegido, aparece el selector de core (solo si el sistema tiene más de uno: GB y GBC
  pueden usar Gambatte o mGBA).
- **`CoreRepository`**: `resolve(core)` devuelve el `.so` instalado (`filesDir/cores/<soFileName>`); `isInstalled` dice si
  existe. `scan(carpeta)` (SAF, sin recursión) acepta archivos cuyo nombre coincide con un
  `soFileName` o `<soFileName>.zip` (se descomprime en memoria), valida que sea ELF de 64 bits con `e_machine == 0xB7`
  (AArch64) y deja los válidos en `cacheDir/cores-import/`; lo demás se lista como «ignorado» con el motivo.
  `import(...)` **copia** (a un `.tmp` y renombra) a la carpeta privada: Android no deja `dlopen` desde el
  almacenamiento compartido ni desde SAF. Metadatos en `filesDir/cores/cores.json` (archivo de origen, fecha, tamaño,
  SHA-256). `remove` borra el core instalado.
- **Configuración → Cores** (`CoresOptions`): cada core muestra «Instalado el <fecha y hora> · SHA … · origen» con
  «Quitar», o «No instalado» con «Descargar» (un core), más «Descargar cores» (todos), «Exportar» e «Importar cores desde carpeta...» con el resultado («Encontrados: … ; Ignorados: N») y
  confirmación antes de copiar: el resultado sale en un **diálogo** (`CoreScanDialog`: cores encontrados, ignorados y
  «Cancelar» / «Importar N»; B cancela), no en un bloque al final de la lista. `SettingsModal` ofrece
  `LocalSettingsOverlay` (`SettingsOverlayHost.show/hide`) para que una sección abra un diálogo propio encima de todo.
  Cada core presente en el sistema lleva un check (`ic_check`; `CoreRepository.isInstalled`).
  - **Descargar cores**: `CoreRepository.download` baja por HTTPS (`ScrapHttp.client`) el `.so.zip` de cada core del
    buildbot de libretro (`…/nightly/android/latest/arm64-v8a/`), lo valida como ELF arm64 y lo deja en la caché: pasa
    por el mismo «Resultado → ¿Importar?» que la importación, así nada cambia sin confirmar. Son compilaciones
    nocturnas sin versión fija.
  - **Exportar cores**: `CoreRepository.export` escribe en la carpeta elegida un `ginny-cores-<fecha>.zip` con los `.so`
    instalados. `scan` también acepta un `.zip` con varios cores, así que lo exportado
    se puede importar de vuelta.
  - Los textos de botones usan «...» (tres puntos): el «…» de M PLUS Rounded queda centrado en vertical, no sobre la base.
- **Core roto** (`CoreLaunchGuard`): al abrir un juego se anota «arrancando con X» en
  `SharedPreferences` (con `commit()`, síncrono: si el core mata el proceso, DataStore no llegaría a escribir) y se borra
  con el primer frame o al salir sin error del core. `MainActivity.onResume` mira si quedó la marca y muestra
  `CoreFailureModal` («¿Quitarlo?»; A quita el core, que se vuelve a descargar al jugar; B lo conserva).
- **Save states y cores**: cada estado guarda el SHA-256 del core que lo creó; cargarlo con otro core pide confirmar.

### Menú de pausa (fase 2)

- **Cómo se abre**: con el botón Atrás del sistema o con el botón Mode (si el mando lo envía). **No hay combinación de
  botones por defecto** (decisión de Pols, 2026-12-12): Select + Start y otras combinaciones solo existen si el usuario
  las elige en Configuración → Interfaz → Emulación integrada (`PauseHotkeyPreset`, valor `emulationHotkey` en
  `SettingsRepository`; se aplica al abrir el siguiente juego). Con una combinación elegida, la tecla que la completa no
  se envía al core; las anteriores sí se enviaron y se «sueltan» al pausar (`releaseInputs`), igual que cualquier otro
  botón pulsado.
- **Navegación del menú**: las teclas DPAD y también la cruceta (hat) / stick izquierdo (`navigateMenuWithAxes`): el
  Activity consume los eventos de movimiento, así que el sistema no los convierte solo en teclas.
- **Cómo se pausa** (LibretroDroid 0.14.0 no tiene un `pause()` público en `GLRetroView`; su pausa va atada al ciclo de
  vida): `frameSpeed = 0` + `audioEnabled = false`. El hilo GL sigue vivo y en cada frame ejecuta 0 veces
  `retro_run()` y repinta el último frame; por eso `serializeState()` y la captura funcionan durante la pausa. Se
  reanuda con `frameSpeed = 1` y el audio encendido, **después** de que termine el fundido de salida.
- **Animación** (`PauseAnimation`, todas las constantes juntas): al pausar, el negro sube a `PAUSE_DIM_ALPHA = 0.82` en
  200 ms y el menú aparece con fade de 150 ms cuando el fundido va por la mitad; al continuar, el menú sale en 100 ms,
  el juego se aclara en 150 ms y entonces se reanuda. La capa es de Compose sobre la `GLRetroView` (el blur en vivo no
  funciona sobre OpenGL).
- **Estado**: `EmulationViewModel` es una máquina de estados pura (`PauseScreen`: Main, Load, SavePick, Exit) que recibe
  botones lógicos de Ginny y pide al juego, vía `EmulationViewModel.Actions`, guardar / cargar / salir. La UI
  (`emulation/ui/`: `PauseOverlay`, `LoadStateModal`, `ExitGameModal`) solo dibuja ese estado. No usa el cursor
  `SettingsNav` de Configuración ni `GinnyButton`/`GinnyMenu` (dependen de la jerarquía de `GinnyApp`): copia su estilo
  (tarjeta blanca al 90 %, fila resaltada con el acento al 15 %, píldoras).
- **Partidas guardadas** (`SaveStateRepository`, `SavedGame`): ya no hay slots. `getExternalFilesDir/states/<sistema>/<juego>/`
  con `<id>.state` (`serializeState()`), `<id>.png` (miniatura capturada con `PixelCopy` en el instante exacto de la pausa,
  a la mitad de resolución) y `<id>.json` (fecha, core y SHA-256 del core); el `id` es el instante del guardado en ms.
  «Guardar» (y «Sí» al salir) **añade siempre una partida nueva**, con un máximo de 10 (`MAX_SAVES`): al pasarse se borra la
  más antigua, también de la Carpeta de Usuario (`UserSaveSync.deleteStateSlot`). «Cargar» muestra una cuadrícula de 5
  columnas, de la más reciente a la más antigua, con miniatura y fecha «19/12/2026 19:37» (`SaveDates`). Los archivos de
  la versión anterior (`auto`, `1`..`6`) se leen como una partida más. Cargar una de otro SHA de core pide confirmar con
  una segunda pulsación de A.
- **Shaders** (`ShaderPicker`, `GameShader`): Ninguno, CRT, LCD, Nítido y los tres suavizados CUT de LibretroDroid
  (`ShaderConfig`). Vista previa en vivo: al mover el cursor se asigna `GLRetroView.shader` y el negro del menú baja a
  `PREVIEW_DIM_ALPHA` (0.15) mientras esa pantalla está abierta, con el panel a un lado. A confirma y guarda por sistema
  (`SettingsRepository.emulationShaderFor`); B restaura el anterior. Se aplica al iniciar el juego
  (`GLRetroViewData.shader`).
- **Definir botones** (`ButtonMappingScreen`, `RetroPadMapping`): mapeo de los **controles del juego**, separado de
  `ButtonMapping` (navegación de Ginny). `RetroPadButton` = botón del RetroPad + su keycode para LibretroDroid + la tecla
  física por defecto, asignada por **posición** (botón derecho de Android `BUTTON_B` → RetroPad A, etc.).
  `RetroPadMapping.buttonsFor(sistema)` lista los botones que tiene el mando original. Elegir un botón → «Presiona un
  botón… 5» (cuenta regresiva); lo siguiente que se pulse se asigna (si ya lo usaba otro botón, intercambian). Las
  teclas de la hotkey configurada piden confirmar pulsándolas otra vez. Se guarda por sistema en DataStore
  (`emulation_retropad_<SISTEMA>`, solo lo que difiere del valor por defecto); «Restablecer» lo borra. Atrás del sistema
  cancela una asignación en curso. Sticks analógicos: siguen yendo al core por `sendMotionEvent`, sin mapeo.
- **Configuración > Controles** (`ControlesOptions`, `PhysicalControl`): la misma asignación, pero desde el dibujo del mando
  (`arte/controles.svg`, 510 × 306,5 unidades). Se elige un sistema del emulador integrado; los controles que activan un
  botón de ese sistema se pintan de blanco con su nombre (`RetroPadMapping.nativeLabel`: ✕○□△ en PS1, 1/2 en PC Engine y Master System,
  «Moneda» en arcade…) y los demás quedan negros. Tocar un control (o A con el cursor) abre, encima de toda la
  Configuración (`LocalSettingsOverlay`), la lista de botones del sistema; el elegido queda asignado a ese control sin
  quitárselo al que ya lo tenía (un botón puede tener varios controles; un control, un solo botón; «Ninguno» lo deja libre). `PhysicalControl` es la **posición** física (cuatro frontales, L1/R1/L2/R2, Select, Start,
  cruceta —flechas con el ícono `ic_play` girado—, L3/R3); `keyCode(layout)` la traduce al keycode de Android según la distribución. `RetroPadMapping` guarda solo los cambios, tecla → botón
  (`97=A,96=NONE`; sigue leyendo el formato antiguo `BOTÓN=tecla`), y los valores por defecto ahora son **posicionales según la
  distribución** (Nintendo o Xbox, la misma de Interfaz). Al cambiar la distribución, `SettingsRepository.setButtonLayout`
  reubica por posición todos los `emulation_retropad_*` guardados, así que cada control sigue activando el mismo botón.
  L3 y R3 son botones del RetroPad nuevos (PS1).
  **Distribución de fábrica por sistema** (`RetroPadMapping.factoryChanges`, por posición, vale en Xbox y Nintendo). Es la
  configuración que el autor tenía guardada en su dispositivo (leída de los ajustes el 2026-12-27): NES, Game Boy, Game Boy Color,
  GBA y Neo Geo Pocket (B/N y Color) llevan A abajo y B a la izquierda, con el control de la derecha libre; PC Engine, I abajo,
  II a la izquierda y III a la derecha; PICO-8, O a la izquierda y X abajo; N64, A abajo y B a la izquierda, los botones C en las
  direcciones del stick derecho y nada a la derecha ni arriba; Dreamcast, los gatillos L y R en L1 y R1; Naomi, los botones 5, 6, 7
  y 8 en L1, R1, L2 y R2; Atomiswave, el botón 5 en L1 y R1. El resto (SNES, Genesis, Master System, Game Gear, Neo Geo, FBNeo,
  MAME y PS1) sigue con la posición del mando original. «Restablecer» vuelve a esta base. Lo guardado por el usuario son solo
  los cambios sobre ella.
  PC Engine ofrece el mando de **6 botones**: I = RetroPad A, II = B, III = Y, IV = X, V = L, VI = R, y L2 es «Mode Switch» del core
  (cambia entre 2 y 6 botones durante el juego; ícono `ic_pad_switch`). Los ids salen de las descripciones de entrada de
  Beetle PCE Fast (leídas del `.so`); un juego de 2 botones ignora III a VI.
  Los nombres se dibujan con los íconos de `arte/Iconos del sistema` (`ic_pad_*`: A, B, C, D, X, Y, Z, L1, L2, L3, R1, R2, R3, 1 a 6, el cambio de modo y
  los símbolos ✕ ○ □ △), convertidos a vector con un script de una sola vez; donde no hay ícono (Select, Start, Run, Moneda…)
  se escribe el texto.
- **Tamaño**: la pantalla del Odin mide unos 470 dp de alto; por eso las filas del menú son de 40 dp y la lista de
  «Definir botones» (hasta 14 filas) se desplaza siguiendo el cursor.
- **Salir**: «¿Guardar el estado antes de salir?» Sí (guarda `auto` y sale), No, Cancelar. La SRAM del juego siempre se
  guarda (en `onPause`). Si la app pasa a segundo plano con el juego en marcha, al volver se muestra el menú.
- **Mismo proceso**: la Activity corre en el proceso de Ginny; si un core se cae, se cae la app. Mover
  `EmulationActivity` a un proceso propio (`android:process`) está pendiente de decidir (ver el resumen de la fase 1).

## Gestión de juegos (modal del juego)

Las acciones de un juego (jugar, favorito, emulador / core / package del sistema, reescanear el sistema, eliminar) viven en
el modal del juego (`ui/screens/games/GameModal.kt` y `GameModalDialogs.kt`), que se abre al activar un elemento de la
grilla de Juegos. Emulador, core y package son **del sistema** (afectan a todos sus juegos), igual que en Configuración >
Sistemas, y se sincronizan con `ginny.cfg`. (El antiguo menú desplegable ⋮ y `GameOptionsDialog` ya no existen.)

**Reescanear un solo sistema** (`GamesViewModel.rescanSystem`): mismo escaneo SAF que `SettingsViewModel.scanLibrary`
pero acotado a un `systemId`: reutiliza `RomRepository.listGames` y escribe con `GameIndexRepository.replaceForSystem` /
`ScannedGameDao.replaceForSystem` (`DELETE … WHERE systemId = :id` + insert, en vez del `clearAll` de `replaceAll`).

**Eliminar juego** (`GamesViewModel.deleteGame`): irreversible, sin backup, confirmado antes en el modal. Pasos:

1. **`RomRepository.deleteGame`** — busca el `DocumentFile` *por nombre* dentro de `<carpeta ROMs>/<sistema>/`
   (`SafUtils.findChild`), no a partir del `romUri` guardado: en sistemas `FOLDER_PER_GAME` (Switch) ese `romUri` apunta
   solo al archivo base lanzable, y borrar solo ese dejaría atrás updates/DLC. Buscar por `romFileName` (que ahí es el
   nombre de la carpeta) borra la carpeta completa; `DocumentFile.delete()` sobre un directorio es recursivo.
2. **`AssetRepository.deleteIcon`** — borra `Assets/<sistema>/icons/<romFileName>.png` si existe; además
   `ScrapStorage.deleteGameAssets` borra lo que descargó el scrapper. No toca `names.json` (una entrada huérfana no estorba).
3. **`GameIndexRepository.deleteGame`** (`ScannedGameDao.deleteByRomUri`) — saca la fila cacheada y se quita de favoritos.
   Como la grilla observa un `Flow`, se actualiza sola.

**Permiso de escritura sobre la Carpeta de ROMs.** `SettingsViewModel.onRomFolderPicked` persiste también
`FLAG_GRANT_WRITE_URI_PERMISSION`. No es retroactivo: una carpeta configurada antes conserva el grant de solo lectura y el
usuario debe volver a elegirla una vez; hasta entonces `DocumentFile.delete()` falla en silencio (`deleteGame` devuelve
`false`) y se muestra el toast «No se pudo eliminar "<juego>".» (ver `README.md`).

## Sistemas mostrados y organización de ROMs

- La pantalla de sistemas solo lista los que tienen `<carpeta ROMs>/<sistema>/` presente **y** con
  al menos un juego válido adentro (`SystemsViewModel.tiles`, recalculado cada vez que cambian las
  carpetas configuradas) — evita mostrar sistemas vacíos que solo llevarían a un grid en blanco.
  Desde el rediseño 2026-09-25, `tiles` es `List<SystemTileItem>` en vez de `List<SystemDefinition>`
  directamente: antepone un tile sintético "Favoritos" cuando hay al menos un juego marcado como
  favorito (ver "Rediseño visual y de navegación").
- `SystemDefinition.romOrganization` distingue dos formas de escanear un sistema
  (`RomRepository.listGames`): `FLAT_FILES` (un archivo = un juego, todos los sistemas salvo Switch)
  y `FOLDER_PER_GAME` (una subcarpeta = un juego, con el base + updates/DLC juntos adentro — la
  convención de Switch, reconocida igual por emuladores de escritorio como Eden). Para
  `FOLDER_PER_GAME`, `pickBaseGameFile` elige qué archivo de la carpeta lanzar: descarta los que
  tengan "update"/"upd"/"dlc"/"patch" en el nombre, y si eso no alcanza para desambiguar, se queda
  con el más grande.
- Íconos de Switch: se extraen del icon.png en `Assets/switch/icons/<NombreDeCarpeta>.png`, igual
  que el resto de los sistemas — **no** se intenta extraer el ícono embebido de los archivos
  NSP/XCI. Eso requeriría reimplementar buena parte de un parser de contenedores de Switch
  (NCA/PFS0/RomFS) con descifrado AES usando las claves propias del usuario (`prod.keys`), al
  estilo de lo que hace la librería LibHac en Ryujinx — un proyecto en sí mismo, fuera del alcance
  de este frontend.
- **PICO-8 (agregado 2026-08-01), extensiones compuestas**: el formato de cart "visual" de PICO-8
  es `.p8.png` — un PNG real (visible como screenshot/label del juego) con el código y los datos del
  cart esteganografiados en los bits menos significativos de los píxeles; el `.p8` a secas es el cart
  de texto plano, sin imagen. Como `.p8.png` tiene dos puntos, `RomRepository` matchea extensiones
  por sufijo (`matchesExtension`, `endsWith(".$ext")`) en vez de "lo que sigue al último punto"
  (`substringAfterLast`), que solo hubiera visto `"png"`. `SystemCatalog.kt` juega con el core libretro
  **fake-08** (reimplementación open-source compatible con PICO-8, no el runtime oficial de
  Lexaloffle) vía RetroArch, igual que el resto de los sistemas RetroArch.
- **Ícono embebido en el propio ROM (agregado 2026-08-01)**: `SystemDefinition.embeddedIconExtensions`
  marca qué extensiones (compuestas o no) ya son, en sí mismas, una imagen válida — solo PICO-8
  (`.p8.png`) por ahora. `RomRepository.scanFlatFiles` usa el ícono propio de
  `Assets/<sistema>/icons/` cuando existe, y si no, cae al `Uri` del ROM mismo (`GameEntry.iconUri
  = romUri`) en vez del placeholder genérico. Como el cart `.p8.png` es **portrait** (no cuadrado) y
  `AsyncImage` en `GamesScreen.kt` no fija `contentScale` (default de Coil: `ContentScale.Fit`) sobre
  un `FocusableTile` con fondo blanco, el resultado ya sale redimensionado
  para entrar en el cuadrado sin recortar y con el sobrante en blanco — **sin ningún procesamiento de
  bitmap adicional**, es consecuencia directa de cómo ya se renderizaban todos los íconos.

## Diccionario de nombres de juego (`names.json`)

- Muchos sistemas (NeoGeo, MAME, FBNeo, etc.) usan nombres de archivo de ROM en clave arcade
  (`3countb.zip`) en vez del nombre real del juego. Para mostrar un nombre legible sin depender de
  scraping externo, cada sistema admite un diccionario **opcional** y de edición manual:
  `Assets/<sistema>/names.json`, al mismo nivel que `icons/` y `system.png`.
- Formato: un array JSON de objetos `{"file": "<nombre exacto de archivo o carpeta>", "name":
  "<nombre a mostrar>"}`. `file` es el nombre completo tal como aparece en la carpeta de ROMs
  (con extensión para `FLAT_FILES`, nombre de carpeta para `FOLDER_PER_GAME` como Switch) — la
  comparación contra `GameEntry.romFileName` es case-insensitive (`AssetRepository.loadNameIndex`),
  igual que la de íconos.
- Si el archivo no existe, no se puede leer, o el JSON es inválido, se ignora silenciosamente y el
  sistema completo cae al comportamiento anterior (nombre de archivo sin extensión / nombre de
  carpeta). Si existe pero un ROM puntual no tiene entrada, ese ROM individual también cae al mismo
  fallback — el diccionario no necesita cubrir el 100% de los archivos de la carpeta.
- Esto **solo afecta el nombre mostrado** (`GameEntry.displayName`); el nombre de archivo real (`romFileName`) sigue
  siendo la identidad del juego (favoritos, assets, lanzamiento).
- **Nombre de archivo visible junto al nombre bonito (agregado 2026-07-31)**: `GinnyBottomBar`
  (`ui/components/BottomBar.kt`) admite un `selectedSecondaryText` opcional, una segunda línea más
  chica (`labelSmall`, color `palette.muted`) debajo del nombre seleccionado. En
  `GamesScreen` se le pasa `romFileName`, pero **solo cuando difiere de `displayName`** — si no hay
  `names.json` (o el ROM puntual no tiene entrada), `displayName` ya es el nombre de archivo (sin
  extensión, o la carpeta completa en `FOLDER_PER_GAME`), así que mostrar la segunda línea sería
  repetir el mismo texto. La condición es la misma razón por la que el equivalente en Ginny Assets
  Manager muestra el nombre de archivo entre paréntesis solo cuando `displayName !== id`.
- Es un archivo de texto plano en la Carpeta de Usuario. El usuario puede editarlo directamente a
  mano, **o** desde Ginny Assets Manager (la herramienta de escritorio hermana): agregado
  2026-08-01, ahora administra `names.json` para MAME/NeoGeo/FBNeo vía el escaneo automático y para
  cualquier sistema vía "Buscar opciones" o "Editar metadatos" — ver
  `docs/ginny-assets-manager.md#diccionario-de-nombres-namesjson` para el detalle completo (ya no
  aplica la nota de "fuera de alcance" de `docs/prompt-asset-manager-nwjs.md`, desactualizada desde
  ese agregado).

## Batería no confiable

`BatteryObserver` oculta el indicador si: el sistema reporta que no hay batería (`EXTRA_PRESENT` falso, desde 2026-10-14), no llega ningún `ACTION_BATTERY_CHANGED` en los primeros
5s tras registrar el receiver, el valor reportado está fuera de 0–100, o el valor queda exactamente
fijo por más de 10 minutos de uso *sin estar cargando* (para no confundir un 100% real mientras carga
con un valor stub).

## Verificación de build

Este entorno de ejecución no tenía JDK/Android SDK instalados. Se descargaron un JDK y el SDK de
línea de comandos ad-hoc para validar el proyecto real, pero el runner de Gradle de este sandbox no
puede abrir sockets de loopback con JDK 17 (requerido por AGP 8.4.2) — es una restricción del
entorno, no del proyecto. Para no dejar el código sin verificar, se compiló el mismo código fuente
en una copia temporal con versiones más viejas de AGP/Gradle/Kotlin/Compose (compatibles con JDK 11,
que sí pudo abrir el socket) y se llegó a `assembleDebug` exitoso (APK generado). Eso confirma que
el Kotlin/Compose es correcto; lo único no probado end-to-end en este entorno son las versiones
exactas de AGP 8.4.2/Gradle 8.7 que quedaron configuradas en el proyecto real — deberían compilar
igual o mejor en Android Studio con JDK 17, pero conviene que la primera sync la corras vos y me
avises si algo no matchea.

La incorporación de Room + plugin `kapt` (ver "Caché de biblioteca") es posterior a esa verificación
y **no se compiló** — se agregó sin volver a correr el workaround de JDK/SDK ad-hoc descripto arriba.
Primera sync/build después de ese cambio conviene hacerla con más atención de lo normal, en particular
el annotation processing de Room (`kapt`, generación de `GinnyDatabase_Impl`/DAOs).

**Actualización 2026-09-25**: en esta máquina sí había un JDK/Android SDK reales instalados
(`C:\Program Files\Android\Android Studio\jbr`, el JBR de Android Studio, JDK 21; y el SDK en
`%LOCALAPPDATA%\Android\Sdk`) — se corrió `gradlew compileDebugKotlin` y `gradlew assembleDebug`
**vía PowerShell, no bash** (el sandbox de bash de este entorno sigue sin poder abrir sockets de
loopback, pero PowerShell no tiene esa restricción) con las versiones reales del proyecto (Gradle
8.7, Kotlin 1.9.24, AGP tal como está en `build.gradle.kts`), sin downgrades. Ambos terminaron en
`BUILD SUCCESSFUL`. Esto verifica compilación y empaquetado (dexing, recursos, fuentes, manifest)
del rediseño completo (ver sección siguiente), pero **no** verifica renderizado/comportamiento en
un dispositivo real: no había ningún emulador/dispositivo conectado (`adb devices` vacío) para
tomar capturas o probar la navegación por D-Pad a mano. Conviene correrlo vos y avisar si algo no
se ve como se espera.

## Interfaz actual (reconstruida 2026-09-27 → 2026-10)

Look «glass»/pastel derivado de OKLCH, a partir de la maqueta `docs/diseño/`. Se reconstruyó paso a paso (historia y
decisiones en [plan-reconstruccion-ui.md](plan-reconstruccion-ui.md)).

**Estructura**: `GinnyApp` dibuja el fondo (`GeometricBackground`) y, encima, tres filas: `Header`, `Content` y `Footer`.
No hay `NavHost`: `Screen` (`Systems` / `Games(scope, title)`) es un estado simple y el cambio entre pantallas es un
fundido de 180 ms (`AnimatedContent`; entrar a Juegos además crece de 0.97 a 1; la pantalla que sale no responde a la
cruceta). Cada sistema es una pantalla distinta (`contentKey`) con su propio `GamesViewModel`.

**Sistema de color y tipografía** (`ui/theme/`): toda la UI deriva sus colores de un matiz (`GinnyThemes.current`);
`ThemeMode` ofrece 4 matices fijos más `CICLO`, que anima el matiz (el reloj por fotograma solo corre en Ciclo). El tema se
guarda en `SettingsRepository` y en `ginny.cfg` (`themeMode`). Tipografía M PLUS Rounded 1c (OFL, pesos estáticos
Medium/Bold/ExtraBold/Black).

**Configuración como overlay** (`SettingsModal`): una capa más en el mismo árbol (no un `Dialog`), con la interfaz de atrás
desenfocada (`Modifier.blur`, API 31+; en 29–30 solo la cortina). Barra lateral de secciones (Interfaz, Carpetas,
Sistemas, Scrapper, Créditos) y panel de opciones. Es **navegable con cruceta**: `SettingsNav` (foco espacial sobre los
controles marcados con `settingsFocus`, cursor `SettingsCursorOverlay`, panel con desplazamiento y bordes que se
desvanecen). La sección Sistemas es maestro-detalle: lista de sistemas a la izquierda (panel secundario, `SettingsPane`) y
las opciones del elegido a la derecha. Los modales de scrapeo usan `rememberModalNav` / `ScrapModalScrim` con el mismo cursor.

**Botones y prioridad de «atrás»**: `MainActivity.dispatchKeyEvent` atiende primero Menú / Y / B por hardware (Y abre
Configuración en Sistemas y el modal de juego en Juegos). El resto lo resuelven `BackHandler`s en `GinnyApp`, con prioridad
por orden de registro (gana el último): modal del juego, scrapeo, credenciales, desplegable (`GinnyMenu`), Configuración,
volver de Juegos a Sistemas y, en Sistemas, «Cerrar» (B) → `ExitConfirmModal` → `finishAffinity()`.

**Desplegables propios** (`GinnyMenu`): se dibujan en la misma ventana (capa raíz, patrón *portal*), con cruceta y
sonidos, en lugar de `DropdownMenu` (ventana aparte que no recibe la cruceta de forma fiable).

**Favoritos**: `SettingsRepository.favoriteGameKeys` (claves `"${systemId}|${romFileName}"`) — deliberadamente **no** en
Room, porque `replaceAll`/`replaceForSystem` borran y reinsertan en cada escaneo. `SystemTileItem` agrega el tile
sintético «Favoritos» cuando hay alguno, y `GamesViewModel` generaliza con `GamesScope` (`Single(systemId)` o `Favorites`).
Se sincronizan con `ginny.cfg`.

**Primer arranque** (`WelcomeScreen`): si falta la Carpeta de Usuario o la de ROMs (o `welcomePending`), se muestra la
bienvenida con los botones Usuario / ROMs / Continuar; al continuar escanea y muestra los resultados.

**Pantalla secundaria** (`ui/display/`): en consolas de doble pantalla muestra el logo del sistema enfocado o la
portada del juego enfocado (`SecondaryScreen.focus`).

## Scrapper (agregado 2026-10-10)

Ginny Frontend obtiene por sí mismo los metadatos y el arte de cada juego (el Assets Manager se
actualizará después para hacer lo mismo). Plan completo, decisiones y hallazgos de las pruebas contra
las APIs reales: [plan-scrapper.md](plan-scrapper.md). Todo vive en `data/scrap/`.

- **Proveedores.** ScreenScraper (metadatos, wheel, caja frente/trasera/lomo, video; sistema
  `screenscraper/`) y SteamGridDB (ícono cuadrado; sistema `steamgriddb/`). Cada uno tiene su cliente,
  parser puro, selección y traducción de códigos HTTP.
- **Resultados tipados, sin excepciones** (`ScrapResult`): `Ok`, `NotFound`, `AuthFailed`,
  `QuotaExhausted`, `RateLimited`, `Unavailable`, `StorageFailed`, `NetworkBlocked`.
- **Red.** `ScrapHttp` (OkHttp, sin log: las URLs de ScreenScraper llevan credenciales; cancelable
  también a mitad de una lectura), `ScrapRateLimiter` (serializa por proveedor; la cuenta de ScreenScraper
  permite 1 hilo; reintento con espera ante 429), `ScrapNetwork` ("Solo con Wi-Fi"), `ScrapRedactor`
  (quita credenciales de cualquier texto).
- **Credenciales.** Las del usuario (cuenta de ScreenScraper, clave de SteamGridDB) están en un DataStore
  propio (`ScrapperSettingsRepository`), **fuera de `ginny.cfg` por defecto** (texto plano en la Carpeta de Usuario,
  que se sincroniza). **Opt-in (2026-10-13)**: Configuración > Scrapper > "Guardar credenciales en la Carpeta de Usuario"
  (desactivado por defecto; al activarlo, un modal avisa del texto plano y del riesgo de compartir la carpeta) las escribe
  en `ginny.cfg` (`saveScrapperCredentials` + `scrapperCredentials{screenScraperUser, screenScraperPassword,
  steamGridDbApiKey}`) para compartirlas con Ginny Frontend Desktop; apagarlo las borra del archivo. El DataStore sigue
  excluido de las copias de seguridad (`res/xml/backup_rules.xml`,
  `data_extraction_rules.xml`). Las de **desarrollador** de ScreenScraper van incrustadas en el APK
  (`BuildConfig`, desde `scrapper.properties`, ignorado por git; ver `ScrapperDevCredentials` y el README).
- **Almacenamiento** (`ScrapStorage` / `SystemAssets`, SAF). Escribe en `Assets/<sistema>/`; ver el
  contrato abajo. **Nunca sobrescribe** imágenes, escribe en `.part` y renombra (un corte no deja
  archivos truncados), lista cada carpeta una sola vez y convierte cualquier excepción en
  `StorageFailed`. El ícono se reduce a 512 px y se guarda como PNG (`IconProcessor`), nunca se agranda.
- **Orquestación** (`ScrapRepository.run` → `Flow<ScrapProgress>`; `ScrapRunner` lo ejecuta en el scope de
  la aplicación). Secuencial, reanudable y cancelable. La decisión de qué pedir es código puro y probado
  (`ScrapPlanner`): no se repite lo guardado ni lo que el proveedor dijo que no tiene; "no encontrado"
  dura 30 días; forzar ignora esas cachés pero no sobrescribe archivos. Un proveedor con credenciales
  rechazadas o cupo agotado se deja de usar y el lote sigue con el otro.
- **Contrato de `Assets/<sistema>/`** (compartido con el Assets Manager). Cada archivo se llama
  `<romFileName>.<extensión>`, con `romFileName` = nombre del archivo de la ROM **con su extensión** (o de
  la carpeta, en Switch): `icons/` (PNG cuadrado, el de siempre), `wheel/`, `box-front/`, `box-back/`,
  `box-spine/` (PNG/JPG/WebP en su formato original), `video/` (MP4) y `metadata/` (JSON, `GameMetadata`:
  nombre estándar, sinopsis, fecha de primera publicación y por región, desarrollador, editor, géneros,
  jugadores, nota, región de cada imagen, `status` found / not_found / pending y `missingMedia`).
  Las carpetas se crean al primer uso, no al elegir la Carpeta de Usuario.
- **Pruebas unitarias en JVM** (`app/src/test`, JUnit + `org.json`): la lógica pura (parsers, selección,
  planificador, normalizador de nombres, hash, redactor, metadatos). La capa SAF, `IconProcessor` y los
  clientes por red no tienen pruebas automáticas: usan APIs de Android o la red.

## Limitaciones conocidas / seguidas para v2

- Mapeo de botones en Settings no es D-Pad-navegable todavía (usa foco por defecto de Compose,
  funciona por toque siempre; por teclado/D-Pad depende del focus traversal por defecto).
- Save states: solo RetroArch en v1, tal como acota el prompt. Dolphin/PPSSPP/AetherSX2 quedan para
  una fase 2 si se decide investigar sus formatos propios.
- Los logos de sistema por defecto son generados en runtime (mosaico de color + sigla) salvo que se
  reemplacen los PNGs en `app/src/main/assets/system-logos/` antes de compilar.

> **Nintendo 64** (2026-12-20): core Mupen64Plus-Next GLES3 (`mupen64plus_next_gles3`, ~6 MB, descargable) como emulador por
> defecto de N64. Sin BIOS; los ROMs (`.z64`, `.n64`, `.v64`, `.zip`) se cargan como los de cartucho. Es el primer core con
> **render por GPU** (`InternalCore.hardwareRendered`): LibretroDroid dibuja dentro de `retro_run`, así que `frameSpeed = 0`
> no repinta y el último buffer queda indefinido. Para pausar, `EmulationActivity` pone la vista en `RENDERMODE_WHEN_DIRTY`
> (el compositor conserva el último frame y `PixelCopy` lo lee) y la devuelve a `CONTINUOUSLY` al reanudar. Consecuencia: en
> N64 la vista previa de shaders del menú no se actualiza hasta reanudar. Controles: A = B del RetroPad, B = Y, Z = L2,
> L, R, Start; los botones C van al stick derecho (no reasignable). Sin probar en dispositivo.

> **PICO-8** (2026-12-20): core Retro8 (`retro8`, ~0,7 MB, descargable, GPL-3.0) como emulador por defecto. Los carts son
> `.p8` y `.p8.png` y se cargan como los de cartucho. Botones (leídos de las descripciones de entrada del core): O = A del
> RetroPad, X = B, cruceta y Start (menú de pausa del cart); en Controles se dibujan ○ y ✕. Sin probar en dispositivo.

> **Dreamcast, Naomi y Atomiswave** (2026-12-20): core Flycast (`flycast`, ~17 MB, descargable, GPL-2.0, render por GPU).
> Naomi y Atomiswave usan Ginny por defecto; en Dreamcast sigue Redream por defecto y Ginny es una alternativa. Los tres se
> abren por ruta real (zip de romset o `.gdi`/`.cdi`/`.chd`) y piden «Acceso a todos los archivos». Dreamcast arranca con BIOS
> emulada; Naomi exige `naomi.zip` y Atomiswave `awbios.zip` en `BIOS/` de la Carpeta de Usuario (`missingCdBios`). Antes de
> abrir, la BIOS se copia también a `bios/dc/`, donde Flycast la busca. Las memorias VMU se guardan en `saves/<sistema>/`
> como archivos aparte y **no** se reflejan en la Carpeta de Usuario (el espejo solo copia la SRAM). Botones: A, B, X, Y por
> posición, gatillos L2/R2, Start y stick izquierdo; sin probar en dispositivo.

> **Controles: sticks configurables, botones C y «Definir botones» con el mando** (2026-12-26):
> - **Íconos:** los 51 vectores (`ic_*`, `ic_pad_*`, `ic_layout_*`) se regeneraron desde `arte/Iconos del sistema/` con
>   `scratchpad`-script propio (los SVG nuevos traen un rect blanco de fondo y transformaciones anidadas, que `tools/svg2vd.js`
>   no entiende). Nuevos: `ic_pad_l`/`ic_pad_r` (hombros L y R), `ic_pad_cu/cd/cl/cr` (botones C), `ic_internet`, `ic_trash`.
> - **Dibujo:** `arte/controles.svg` ahora mide 550 × 330 e incluye las cuatro direcciones de cada stick. El dibujo y su lista de
>   zonas viven en `ui/components/ControllerDiagram.kt` (lo usan Configuración > Controles y el menú de pausa del juego).
> - **Sticks:** cada dirección es un `PhysicalControl` (`LS_*`, `RS_*`) con un código «virtual» (`STICK_KEY_BASE` + n) que se guarda
>   igual que las teclas. Su valor por defecto es el botón virtual `ANALOG` (el movimiento pasa al core tal cual). Si el usuario asigna
>   un botón a alguna dirección, ese stick deja de ser analógico y sus direcciones pulsan botones (umbral 0,5).
> - **Botones C del N64:** `C_UP/DOWN/LEFT/RIGHT` son virtuales: se envían como el stick derecho empujado a fondo (el core lo lee como
>   los C). De fábrica: C arriba en el botón de arriba y C abajo en el de la derecha; R2 queda libre.
> - **Entrada (`EmulationActivity`):** cada botón del RetroPad lo mantienen varias «fuentes» (teclas o direcciones de stick); se suelta en el
>   core cuando ya no queda ninguna.
> - **Definir botones en el juego:** muestra el mismo dibujo con lo asignado. La cruceta mueve el cursor, A (o tocar) abre la lista de
>   botones del sistema (más «Analógico» en un stick y «Ninguno») y «Restablecer» queda debajo del dibujo. Se quitó la asignación «pulsa
>   la tecla» con cuenta regresiva.
> - Sin compilar ni probar en el dispositivo.

> **Íconos de stick en Controles (2026-12-27):** las direcciones de los sticks usan la familia `ic_left_stick_*` / `ic_right_stick_*` (anillo con «L» o «R» y un punto en la dirección), convertida a `ic_pad_ls_*` / `ic_pad_rs_*`. La cruceta sigue con `ic_play` girado. Gris si el stick no se usa en el sistema; blanco si activa su dirección.

> **Etiquetas de Controles (2026-12-27):** en Dreamcast, Naomi y Atomiswave los gatillos se llaman L y R (el core los recibe como L2 y R2 del RetroPad), así que el mando y el selector muestran los íconos L y R. En el selector de un stick, la opción que deja el movimiento analógico se llama «Stick izquierdo» o «Stick derecho» (`RetroPadMapping.pickerLabel`) en vez de «Analógico».

> **Layouts propios de Naomi y Atomiswave (2026-12-27):** leí el `libretro.cpp` de Flycast (`dc_joymap`, `nao_joymap`, `aw_joymap` y `set_input_descriptors`) y ya no comparten lista con Dreamcast. **Dreamcast:** A, B, X, Y, gatillos L y R (L2/R2), Start y stick izquierdo; sin Select. **Naomi:** botones 1 a 8 (B, A, Y, X, R, L, R2, L2 del RetroPad), Coin (Select) y Start. **Atomiswave:** botones 1 a 5 (B, A, Y, X, R), Coin y Start; sin gatillos. En los sistemas arcade (Neo Geo, FBNeo, MAME, Naomi y Atomiswave) Select se llama «Coin». Test y Service (L3/R3 en Flycast) no se exponen.

> **Modal del juego sin saltos (2026-12-27):** el salto venía de que el modal se dibujaba vacío («Leyendo la información…», sin caja) y, al llegar lo guardado (lectura por SAF, lenta), crecía de golpe. Ahora lo guardado se lee **antes** de abrirlo: `GamesViewModel` guarda en memoria lo último leído de cada juego (`cachedAssets`) y `preloadAssets` lo relee; `GamesScreen` lo llama al activar un juego (espera como máximo 700 ms y abre igual) y también en segundo plano cuando el cursor se queda 250 ms sobre un juego, así que al abrirlo casi siempre ya está listo. `GameModal` parte de esa lectura y dibuja el contenido completo en el primer cuadro; la pista de «este juego tenía caja» queda como respaldo cuando no hay lectura. La caja en 3D, cuyas texturas se decodifican aparte, aparece con un fundido de 350 ms en el espacio ya reservado.

> **Modal del juego: el origen real de la lentitud (2026-12-27):** `readGameAssets` buscaba los archivos de un juego listando con `DocumentFile.listFiles()` las seis carpetas de `Assets/<sistema>` en cada apertura; ahí cada `name` o `isFile` es otra consulta al proveedor SAF, así que con miles de archivos eran miles de llamadas por juego. Ahora `ScrapStorage` guarda en memoria un **índice por sistema** (carpeta → nombre → URI), construido con `FastSaf.listChildren` (una consulta por carpeta, ver `data/scrap/FastSaf.kt`) en cuanto se entra al sistema (`GamesViewModel.init` → `warmUp`), y leer un juego pasa a ser mirar un mapa más un archivo JSON. El índice se descarta al escribir o borrar (`SystemAssets.onChanged`) y caduca a los 5 minutos. Es el equivalente a lo que ESDE hace al cargar el gamelist de cada sistema en memoria. La espera máxima antes de abrir el modal bajó de 700 a 150 ms.

> **Íconos en el menú de pausa (2026-12-27):** cada opción lleva su ícono antes del texto (`PauseRow(icon = …)`, del color del texto): Continuar `ic_play`, Definir botones `ic_gamepad`, Shaders `ic_pencil`, Guardar `ic_save`, Cargar `ic_load` y Salir `ic_back`. `ic_pencil`, `ic_save` e `ic_load` se convirtieron desde `arte/Iconos del sistema`.
