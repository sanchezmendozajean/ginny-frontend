# Plan — Emulación integrada (reemplazo de RetroArch para sistemas de cartucho)

> **Estado (2026-12-19): hecho y fusionado en `main` (`6c93840`), versión 0.3.0.** Las fases 0 a 5 se cerraron y se fue más
> allá del plan. Lo que cambió respecto a este texto: los cores **ya no van en el APK** (se descargan o se importan, y
> se actualizan solos de la app); el juego corre en su propio proceso `:emu`; las partidas se espejan en la Carpeta de
> Usuario y son una lista por fecha (máximo 10) en vez de slots; hay una pantalla Configuración › Controles; y se
> sumaron Master System, Game Gear, PC Engine (con CD y mando de 6 botones), Neo Geo Pocket, Neo Geo, FBNeo, MAME y PS1. El
> estado real está en `docs/architecture.md` («Emulación integrada»). Lo que sigue es el plan original, como historial.

> Instructivo para Claude Code. Escrito el 2026-12-10. Léelo completo antes de empezar y trabaja **fase por fase**:
> al cerrar cada fase, compila (`debug.bat` / `gradlew assembleDebug`), prueba en el dispositivo y espera el visto
> bueno de Pols antes de seguir con la siguiente.

## 1. Objetivo

Que Ginny pueda **emular por sí mismo** los sistemas de cartucho ligeros, sin depender de RetroArch: instalar el APK y
jugar. Lo que se busca:

- Cores de libretro **incluidos en el APK** (sin descargas).
- Shaders sencillos ya integrados (CRT, LCD, sharp…).
- Un **menú de pausa propio con el estilo visual de Ginny** (Continuar, Definir botones, Shaders, Guardar, Cargar,
  Salir).

RetroArch, Dolphin, PPSSPP, Eden, etc. **siguen funcionando igual**. El emulador integrado es una opción más por
sistema; RetroArch queda como alternativa.

Sistemas del MVP: **NES, SNES, GB, GBC, GBA, Genesis/Mega Drive**. Después, si todo va bien: Master System, Game Gear,
PC Engine, Neo Geo Pocket.

## 2. Cambio de licencia (fase 0) — decidido

> **Decisión de Pols (2026-12-10): el proyecto cambia de MIT a GPL-3.0**, para que sea compatible con LibretroDroid
> y con los cores de libretro. Ginny es y seguirá siendo gratuito, un proyecto de amor al gaming retro.

Motivo: el proyecto hoy está bajo **MIT** (`LICENSE`). LibretroDroid es **GPL-3.0**, y varios cores también son GPL.
Al integrarlos, el APK distribuido es una obra derivada y tiene que distribuirse bajo GPL-3.0. El código MIT existente
puede incluirse en una obra GPL sin problema.

Además, Snes9x y Genesis Plus GX tienen licencias **no comerciales**. Como Ginny es gratuito se pueden usar, pero hay
que respetar sus avisos.

Tareas de la fase 0 (hazlas antes de la fase 1):
- Reemplazar `LICENSE` por el texto completo de la **GNU GPL-3.0**, con el aviso de copyright de Pols
  (`Copyright (c) 2026 sanchezmendozajean`).
- Actualizar las menciones a la licencia en `README.md`, en la pantalla de Créditos y en `site/` si las hay.
- Agregar los textos de licencia de LibretroDroid y de cada core integrado en `licenses/` y en Créditos.
- Anotar el cambio en `docs/architecture.md` (una nota fechada al inicio, como las existentes).
- El repositorio desktop (`Ginny Frontend Desktop/`) y Ginny Assets Manager **no** cambian de licencia por este
  plan; solo el proyecto Android. Si alguno comparte código con el Android, avisa a Pols.

## 3. Contexto del proyecto (léelo primero)

- `docs/architecture.md`: estructura de paquetes, DI manual (`di/AppContainer.kt`, sin Hilt), estado con
  ViewModel + StateFlow, DataStore en `SettingsRepository`.
- `launch/`: patrón Strategy. `LauncherStrategy` (interfaz), `LauncherFactory` (mapa `EmulatorTarget` → estrategia),
  `GameLauncher` (caso de uso que resuelve emulador y core y lanza). El comentario de `LauncherStrategy` dice que la
  app nunca emula; habrá que actualizarlo.
- `data/model/EmulatorTarget.kt`, `SystemDefinition.kt`, `SystemCatalog.kt`, `RetroArchCore.kt`.
- `data/ButtonMapping.kt`: `LogicalButton` y `ButtonMapping`. Esto es **navegación de la UI de Ginny**, no
  controles del juego. No los mezcles (ver sección 7).
- UI reutilizable: `ui/theme/` (`GinnyThemes`, `GinnyFont`, `adjust`), `ui/components/Container.kt` (vidrio),
  `GinnyMenu.kt`, `ButtonLegend.kt` (`ButtonLegend`, `FaceButtonIcon`), `ui/screens/exit/ExitConfirmModal.kt` como
  referencia de modal de confirmación, `audio/SoundManager.kt` (`playFocusSound`, `playActivateSound`,
  `playOpenModalSound`…).
- Las ROMs y la Carpeta de Usuario se leen **vía SAF** (`DocumentFile`, URIs `content://`), no con rutas de
  archivo. Esto importa (ver sección 5).

## 4. Dependencia: LibretroDroid

- Repositorio: https://github.com/Swordfish90/LibretroDroid (es la base de Lemuroid).
- Se distribuye por **JitPack**. En `settings.gradle.kts`, dentro de `dependencyResolutionManagement.repositories`,
  agrega `maven("https://jitpack.io")`. En `app/build.gradle.kts`:
  `implementation("com.github.swordfish90:libretrodroid:<versión>")`. Usa la última versión publicada en JitPack.
- **Importante:** este plan menciona nombres de API (`GLRetroView`, `GLRetroViewData`, `ShaderConfig`,
  `serializeState`, `unserializeState`, `sendKeyEvent`, `sendMotionEvent`…) que se escribieron de memoria.
  **Verifícalos en el código fuente de la versión que uses** (y en Lemuroid como ejemplo de uso real) antes de
  escribir el código, y ajusta el plan si algo no coincide. Si falta algo (por ejemplo, pausar), busca cómo lo resuelve
  Lemuroid.
- Lemuroid (https://github.com/Swordfish90/Lemuroid) sirve de referencia para: mapeo de gamepad, vistas previas de
  save states, menú de pausa, manejo del ciclo de vida.

## 5. Arquitectura propuesta

### 5.1 Integración con los lanzadores

- Nuevo valor en `EmulatorTarget`: `GINNY("Ginny (integrado)", BuildConfig.APPLICATION_ID)` o el paquete propio de
  la app.
- Nuevo `launch/InternalLauncher.kt` que implementa `LauncherStrategy`:
  - `isInstalled` → siempre `true`.
  - `storeUrl()` → `null`.
  - `buildIntent` → `Intent` explícito a `EmulationActivity` con extras: URI del ROM, `SystemId`, id del core.
  - Mantiene la transición sin animación que ya usan los otros lanzadores.
- Registrarlo en `LauncherFactory`.
- `GameLauncher`: si el emulador es `GINNY`, resuelve el core integrado (sección 5.3) en vez del de RetroArch.
- En `SystemCatalog`, agrega `EmulatorTarget.GINNY` a `availableEmulators` de los sistemas del MVP. **No cambies
  todavía el emulador por defecto**: eso es la fase 5.

### 5.2 Nuevo paquete `emulation/`

```
app/src/main/java/com/ginny/frontend/emulation/
├── EmulationActivity.kt     # Activity inmersiva: GLRetroView + overlay de Compose (menú de pausa)
├── EmulationViewModel.kt    # Estado: Running | Pausing | Paused(menu/submenú) | Resuming; slots; shader
├── InternalCore.kt          # Catálogo de cores integrados (id, nombre, .so, sistemas)
├── CoreRepository.kt        # Resuelve la ruta del core (importado > incluido), importa desde carpeta y valida (5.3.1)
├── RomLoader.kt             # Resuelve la URI SAF del ROM a algo que el core pueda abrir
├── SaveStateRepository.kt   # Slots: estado + miniatura + metadatos
├── RetroPadMapping.kt       # Mapeo keycode físico -> botón RetroPad, por sistema (y opcional por juego)
├── PauseHotkey.kt           # Detección de la hotkey de pausa
└── ui/
    ├── PauseOverlay.kt      # Fundido + menú principal
    ├── ButtonMappingScreen.kt
    ├── ShaderPicker.kt
    ├── LoadStateModal.kt
    └── ExitGameModal.kt
```

`EmulationActivity` debe declararse en el manifiesto con orientación horizontal, pantalla completa y
`configChanges` amplio, para no recrearse si cambia algo.

### 5.3 Cores dentro del APK

- `.so` de **arm64-v8a** del buildbot de libretro (`https://buildbot.libretro.com/nightly/android/latest/arm64-v8a/`),
  en `app/src/main/jniLibs/arm64-v8a/`. Pols los descarga a mano si el entorno no tiene acceso; deja en
  `tools/` un script o un README con la lista exacta de archivos y la URL.
- Cores del MVP: `fceumm_libretro_android.so` (NES), `snes9x_libretro_android.so` (SNES),
  `gambatte_libretro_android.so` (GB/GBC), `mgba_libretro_android.so` (GBA, también GB/GBC),
  `genesis_plus_gx_libretro_android.so` (Genesis).
- En `app/build.gradle.kts`: `packaging { jniLibs { useLegacyPackaging = true } }`, para que Android extraiga las
  `.so` a disco. La ruta del core es entonces `applicationInfo.nativeLibraryDir + "/" + soFileName`.
- `abiFilters` solo `arm64-v8a` para el emulador integrado. Si eso afecta al resto de la app, coméntalo con Pols
  antes de cambiarlo.
- `InternalCore.kt`: lista estática con id, nombre visible, `soFileName` y `SystemId`s que soporta, más el core por
  defecto de cada sistema. Siguiendo el estilo de `SystemCatalog`, puede ir en `SystemDefinition` como
  `internalCores` + `defaultInternalCoreId`.
- En Configuración > Sistemas, cuando el emulador elegido es Ginny, se muestra el selector de core integrado (igual que
  hoy con los cores de RetroArch).

### 5.3.1 Importar cores desde una carpeta (actualizar cores)

Pedido de Pols: que el usuario pueda **actualizar sus cores** sin esperar una versión nueva del APK.

**Flujo:**
- Nueva sección **Configuración > Cores**, con el estilo de las otras secciones de `SettingsModal`.
- Botón **«Importar cores desde carpeta…»**: abre el selector de carpeta de SAF (`ACTION_OPEN_DOCUMENT_TREE`), igual
  que la Carpeta de ROMs.
- La app escanea la carpeta (no hace falta que sea recursivo) buscando cores compatibles con los sistemas del catálogo
  y muestra el resultado: «Encontrados: mGBA (nuevo), Snes9x (nuevo); ignorados: 3 archivos».
- Al confirmar, **copia** los cores encontrados a la carpeta privada de la app y desde entonces los usa siempre desde
  ahí. La carpeta de origen no se vuelve a leer: puede borrarse o desconectarse sin que pase nada.

**Por qué copiar (no es opcional):** Android no permite cargar código nativo (`dlopen`) desde el almacenamiento
compartido ni desde URIs de SAF, porque esos volúmenes se montan sin permiso de ejecución. Sí se permite desde el
almacenamiento interno privado de la app. Por eso hay que copiar a `filesDir/cores/` (no a `getExternalFilesDir`).
Es lo mismo que hace RetroArch con los cores que descarga.

**Qué cuenta como core compatible:**
1. El nombre del archivo coincide con un `soFileName` del catálogo de cores integrados (`InternalCore` /
   `internalCores`), por ejemplo `mgba_libretro_android.so`. Acepta también el `.so.zip` del buildbot de libretro:
   descomprímelo en memoria o en `cacheDir` y valida el `.so` de dentro.
2. Es un ELF de 64 bits para ARM64: cabecera `\x7FELF`, clase 64 bits, `e_machine == 0xB7` (AArch64). Así se
   descartan cores de 32 bits o de PC con el mismo nombre.
3. Cualquier otro archivo se ignora y se lista como «ignorado», con el motivo (nombre desconocido, arquitectura
   distinta…).

**Dónde y cómo se guarda:**
- `filesDir/cores/<soFileName>`. Copia a un archivo temporal y luego renombra, para no dejar un core a medias si
  algo falla.
- Metadatos en `filesDir/cores/cores.json` (o en DataStore): por core, nombre del archivo de origen, fecha de
  importación, tamaño y SHA-256.

**Qué core se usa (resolución):**
- Si hay uno importado en `filesDir/cores/`, se usa ese; si no, el incluido en el APK (`nativeLibraryDir`).
- La sección Cores muestra cada core del catálogo con su origen («Incluido en Ginny» / «Importado el 10/12/2026») y
  la opción **«Volver al incluido»** (borra la copia importada).
- Si la versión del core se puede leer (`retro_get_system_info`, si LibretroDroid lo expone), muéstrala. Si no, el
  SHA-256 corto basta para distinguir versiones.

**Seguridad ante un core roto:**
- Un core importado puede fallar al cargar o cerrar el proceso. Si `EmulationActivity` no llega a arrancar el juego
  con un core importado, al volver a Ginny se ofrece «Este core importado falló. ¿Volver al incluido?».
  Una forma simple: marcar en DataStore «arrancando con core importado X» antes de cargar y borrarlo cuando el primer
  frame se dibuja; si al abrir Ginny la marca sigue ahí, hubo un fallo.
- Un save state se guarda con el SHA-256 del core que lo creó (en `slotN.json`). Al cargarlo con otro core, se avisa
  antes (un estado de otra versión puede no cargar).

**Más adelante (no ahora):** que la sección Cores también permita importar cores de sistemas nuevos sin tocar el
código. Hoy solo se aceptan los del catálogo.

### 5.4 Archivos: ROM, saves, estados

- **ROM:** los cores necesitan un archivo o los bytes. Opción A: si LibretroDroid acepta los bytes del juego en
  memoria, léelos de la URI SAF con `contentResolver.openInputStream` (los ROMs de cartucho pesan como mucho unos
  32 MB). Opción B: copia el ROM a `cacheDir` y pasa la ruta. Elige la que permita la API y documéntalo. Los `.zip`:
  revisa si el core los abre; si no, descomprime a `cacheDir`.
- **SRAM (partidas del juego) y save states:** LibretroDroid necesita rutas reales, no SAF. Usa el almacenamiento
  propio de la app (`getExternalFilesDir`): `saves/<sistema>/` y `states/<sistema>/<juego>/`. No lo mezcles con la
  Carpeta de Usuario por ahora; un espejo hacia ella, o carpetas compatibles con RetroArch, queda como mejora futura
  (anótalo en «Pendientes»).
- **BIOS:** opcionales para GB/GBC/GBA (`systemDirectory` = `bios/` en el almacenamiento propio).

## 6. Pantalla de juego y menú de pausa

### 6.1 Estructura

`EmulationActivity` con `setContent { Box { AndroidView(GLRetroView); PauseOverlay(...) } }`, dentro de
`GinnyTheme` para que respete el tema activo (incluido el Ciclo animado).

- La `GLRetroView` se enlaza al ciclo de vida (`lifecycle.addObserver`).
- `onPause`/`onStop` de la Activity: pausar la emulación y **guardar la SRAM**. Si la app pasa a segundo plano con el
  juego en marcha, al volver se muestra el menú de pausa.
- Teclas: `dispatchKeyEvent` y `dispatchGenericMotionEvent` en la Activity. Si el menú está cerrado, todo va al core
  según `RetroPadMapping`, salvo la hotkey. Si el menú está abierto, nada va al core; navega la UI con el
  `ButtonMapping` de Ginny.

### 6.2 Hotkey de pausa

- Por defecto: **Select + Start a la vez**, y también `KEYCODE_BUTTON_MODE` si el dispositivo lo envía.
- Configurable en Configuración (nueva fila en Sistemas o una sección «Emulación integrada»). Algunos dispositivos se
  reservan teclas como Home: no la tomes por defecto.
- Al detectar la combinación, las teclas que la forman **no** se envían al core (o se manda «soltar» enseguida), para
  que el juego no reciba un Start fantasma.

### 6.3 Animación (acordado con Pols)

**Al pausar:**
1. En el mismo instante de la pulsación: pausar la emulación, silenciar el audio y **tomar la captura del frame**
   (sección 6.5). Así la miniatura del save state refleja ese momento exacto.
2. Fundido del juego hacia negro: **unos 200 ms**, hasta una opacidad de **0.82** (constante
   `PAUSE_DIM_ALPHA`, para probar valores entre 0.8 y 1.0 en el dispositivo).
3. El menú aparece con fade, **unos 150 ms**, empezando cuando el fundido va por la mitad (no al terminar).
4. Total: menos de unos 350 ms.

**Al continuar:** lo mismo al revés y más rápido. El menú desaparece en unos 100 ms, el juego se aclara en unos 150 ms,
y **la emulación se reanuda cuando el juego ya está visible**.

Notas:
- El fundido es una capa de Compose negra semitransparente sobre la `GLRetroView`; eso funciona. **El blur en vivo no
  funciona** (ni Haze ni `Modifier.blur` pueden leer una superficie OpenGL). Si más adelante se quiere blur o
  desaturado, se aplica a la **captura** como fondo estático (mejora futura, anótalo en «Pendientes»).
- Constantes de tiempo en un solo lugar (`PauseAnimation` o similar).
- Sonidos: `playOpenModalSound` al abrir, `playFocusSound` al moverse, `playActivateSound` al confirmar.
  La música de fondo de Ginny **no** debe sonar durante el juego (`pauseMusic`/`resumeMusic` al entrar y salir de
  `EmulationActivity`).

### 6.4 Menú principal

Mismo estilo que el resto de Ginny: `Container` de vidrio, `GinnyFont`, colores de `GinnyThemes`, cursor y foco como
en `GinnyMenu`/Configuración, leyenda de botones al pie con `ButtonLegend` (A Elegir · B Volver). Opciones:

| Opción | Acción |
|---|---|
| **Continuar** | Cierra el menú con la animación inversa. B en el menú principal hace lo mismo. |
| **Definir botones** | Abre `ButtonMappingScreen` (sección 7). |
| **Shaders** | Abre `ShaderPicker`: lista (Ninguno, CRT, LCD, Sharp… lo que ofrezca la librería). **Vista previa en vivo**: al mover el foco, el shader se aplica al fondo del juego. A confirma y guarda, B restaura el anterior. Se guarda por sistema en DataStore (opcional por juego, ver «Pendientes»). |
| **Guardar** | Guarda en el siguiente slot libre, o pide elegir slot si hay varios. Escribe estado + miniatura + metadatos y muestra una confirmación breve («Guardado en slot 3»). |
| **Cargar** | Abre `LoadStateModal`. |
| **Salir** | Abre `ExitGameModal`. |

### 6.5 Save states y miniaturas

- Captura: `PixelCopy.request(surfaceView, bitmap, …)` sobre la superficie de la `GLRetroView` (API 24+). Si
  LibretroDroid ofrece un método de captura, úsalo. Revisa cómo genera Lemuroid sus vistas previas.
- Por slot, en `states/<sistema>/<juego>/`: `slotN.state` (`serializeState()`), `slotN.png` (miniatura, por ejemplo a
  la mitad de la resolución nativa), `slotN.json` (fecha, core, versión del core). Al cargar, si el core del slot no
  coincide con el actual, avisa antes de intentarlo.
- Número de slots: 6 por juego en el MVP, más un slot automático de salida (sección 6.7).

### 6.6 Modal Cargar

- Cuadrícula de slots: miniatura, número de slot, fecha y hora. Slot vacío = hueco con el estilo de
  `Element(empty = true)`.
- Navegación con la cruceta. A carga y vuelve al juego con la animación de continuar. B vuelve al menú.
- Opcional: X borra un slot, con confirmación.

### 6.7 Modal Salir

«¿Guardar el estado antes de salir?» con tres botones: **Sí**, **No**, **Cancelar**. Estilo de referencia:
`ExitConfirmModal`.
- **Sí:** guarda en el slot automático de salida (`auto.state`, con miniatura), guarda la SRAM y cierra.
- **No:** guarda solo la SRAM (las partidas del propio juego **siempre** se guardan) y cierra.
- **Cancelar** o B: vuelve al menú.
- Al cerrar, `finish()` sin animación de transición, y Ginny vuelve donde estaba.
- Mejora futura (a «Pendientes»): al abrir un juego con `auto.state`, ofrecer «Continuar donde lo dejaste».

## 7. Definir botones (controles del juego)

- Es un mapeo **distinto** de `ButtonMapping`/`LogicalButton` (que es para navegar la UI de Ginny). Nuevo
  `RetroPadMapping`: botón RetroPad (B, A, Y, X, L, R, L2, R2, Select, Start, cruceta, sticks) → keycode físico.
- Valor por defecto razonable para gamepads de Android (`KEYCODE_BUTTON_A` → RetroPad A, etc.). Ojo con
  `ButtonLayout` (YX/BA vs XY/AB): por defecto, la posición física del botón debe coincidir con la del mando original.
  Coméntalo con Pols si hay dudas.
- Guardado por sistema en DataStore (por juego, a «Pendientes»).
- Pantalla: lista de botones del sistema actual. Al elegir uno, «Presiona el botón para A…» con cuenta regresiva de
  unos 5 s; lo siguiente que se pulse se asigna. Opción «Restablecer valores por defecto». Las teclas que forman la
  hotkey de pausa no se pueden asignar sin aviso.
- Sticks analógicos: `dispatchGenericMotionEvent` → `sendMotionEvent` (para la cruceta vía hat/stick izquierdo en
  dispositivos que la envían como eje).

## 8. Fases

Cada fase termina con: compila, se probó en el dispositivo (Odin 2 Portal), y se actualizó `docs/architecture.md`.

**Fase 0: cambio de licencia a GPL-3.0.** Sección 2 (ya decidido por Pols).

**Fase 1: juego mínimo.**
- Dependencia LibretroDroid + JitPack; core mGBA en `jniLibs`; `useLegacyPackaging`.
- `EmulatorTarget.GINNY`, `InternalLauncher`, `EmulationActivity` con `GLRetroView`.
- Cargar un ROM de GBA desde la URI SAF y jugar con gamepad (mapeo fijo por ahora). Sonido funcionando.
- SRAM guardada al salir (B largo o botón Atrás del sistema → `finish()`, provisional).
- **Aceptación:** desde Ginny, un juego de GBA configurado con «Ginny (integrado)» abre y se juega con audio, y la
  partida del juego persiste entre sesiones.

**Fase 2: menú de pausa.**
- Hotkey, animación (sección 6.3), menú principal con estilo Ginny, Continuar, Guardar, Cargar (modal con
  miniaturas), Salir (modal), slot automático de salida.
- **Aceptación:** la secuencia completa (pausar → guardar → seguir jugando → pausar → cargar → salir con guardado) se
  ve y se siente como el resto de Ginny, y las miniaturas muestran el instante exacto de la pausa.

**Fase 3: shaders y botones.**
- `ShaderPicker` con vista previa en vivo y guardado por sistema.
- `ButtonMappingScreen` + `RetroPadMapping` persistente; la hotkey configurable en Configuración.
- **Aceptación:** cambiar shader y mapeo desde el menú de pausa, salir, volver a entrar y que se conserven.

**Fase 4: resto de cores del MVP.**
- FCEUmm, Snes9x, Gambatte, Genesis Plus GX. `internalCores` en `SystemCatalog`, selector en Configuración >
  Sistemas, `.zip` (sección 5.4).
- Configuración > Cores: importar desde carpeta, resolución importado > incluido, «Volver al incluido», detección
  de core roto (sección 5.3.1).
- **Aceptación:** un juego de cada sistema del MVP abre, se juega, guarda y carga estado. Importar desde una carpeta
  un core más nuevo del buildbot (y un `.so` de 32 bits como prueba negativa, que debe ignorarse) funciona, y «Volver
  al incluido» deja todo como estaba.

**Fase 5: «instalar y jugar».**
- Que «Ginny (integrado)» sea el emulador por defecto de los sistemas del MVP (los usuarios que ya eligieron otro lo
  conservan).
- Si el emulador elegido es RetroArch y no está instalado, ofrecer cambiar al integrado en el diálogo de «emulador no
  instalado».
- Créditos y licencias revisados (que estén todos los cores incluidos).

## 9. Pendientes / mejoras futuras (no en el MVP)

- Blur o desaturado de la captura como fondo del menú.
- Shader y mapeo por juego (además de por sistema).
- Carpetas de saves y estados compatibles con RetroArch / espejo en la Carpeta de Usuario (para Syncthing).
- «Continuar donde lo dejaste» al abrir un juego con `auto.state`.
- Avance rápido y rebobinado (estados en memoria cada N frames).
- Menú de pausa o información del juego en la **pantalla secundaria** (`ui/display/`) en consolas de doble pantalla.
- **Cores fuera del APK** (decidido 2026-12-12): instalarlos después por descarga o importación en vez de incluirlos
  (el APK pesa ~22 MB más y los cores se actualizan a otro ritmo). Ver `docs/architecture.md`.
- Más sistemas: Master System, Game Gear (Gearsystem o Genesis Plus GX), PC Engine (Beetle PCE Fast), Neo Geo Pocket.
- Shaders de RetroArch (`.slangp`) con librashader, si los incluidos se quedan cortos.

## 10. Reglas para la implementación

- Responde y documenta en español (ver `CLAUDE.md`).
- Sigue los patrones existentes: DI manual en `AppContainer`, ViewModel + StateFlow, DataStore en
  `SettingsRepository`, componentes de `ui/components/` antes que crear otros nuevos.
- No toques el comportamiento de los lanzadores externos.
- Si una suposición de este plan no se cumple (API de LibretroDroid, captura, bytes del ROM…), detente, explica qué
  encontraste y propone el ajuste antes de improvisar.
