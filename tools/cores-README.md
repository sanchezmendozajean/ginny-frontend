# Cores de libretro de la emulación integrada

Los cores **no van en el APK**: Ginny los descarga (Configuración → Cores → Descargar, o «Descargar y jugar» al abrir un
juego) o se importan desde una carpeta, y quedan en `filesDir/cores/` del dispositivo (solo arm64-v8a). Salen del buildbot
de libretro, que los publica comprimidos como `<core>.so.zip`:

`https://buildbot.libretro.com/nightly/android/latest/arm64-v8a/<archivo>.so.zip`

El nombre del archivo debe ser tal cual el `soFileName` de `emulation/InternalCore.kt`.

| Core | Archivo | Sistemas | Fase |
|---|---|---|---|
| mGBA | `mgba_libretro_android.so.zip` | GBA (también GB y GBC) | 1 |
| FCEUmm | `fceumm_libretro_android.so.zip` | NES | 4 |
| Snes9x | `snes9x_libretro_android.so.zip` | SNES | 4 |
| Gambatte | `gambatte_libretro_android.so.zip` | GB, GBC | 4 |
| Genesis Plus GX | `genesis_plus_gx_libretro_android.so.zip` | Mega Drive / Genesis, Master System, Game Gear | 4 |
| Beetle PCE Fast | `mednafen_pce_fast_libretro_android.so.zip` | PC Engine / TurboGrafx-16 | 6 |
| Beetle NeoPop | `mednafen_ngp_libretro_android.so.zip` | Neo Geo Pocket, Neo Geo Pocket Color | 6 |
| PCSX ReARMed | `pcsx_rearmed_libretro_android.so.zip` | PlayStation | 8 |
| Flycast | `flycast_libretro_android.so.zip` | Dreamcast, Naomi, Atomiswave | 5 |
| Retro8 | `retro8_libretro_android.so.zip` | PICO-8 | 1 |
| Mupen64Plus-Next | `mupen64plus_next_gles3_libretro_android.so.zip` | Nintendo 64 | 2 |
| FinalBurn Neo | `fbneo_libretro_android.so.zip` | Neo Geo, FinalBurn Neo (arcade) | 7 |
| MAME 2010 | `mame2010_libretro_android.so.zip` | MAME (arcade) | 7 |

Al agregar un core, agrega también su texto de licencia en `licenses/` y su fila en Configuración → Créditos
(Snes9x, Genesis Plus GX, FinalBurn Neo y MAME 2010 son de uso no comercial: dilo en la fila).

Juegos de CD (PC Engine CD): la BIOS `syscard3.pce` va en la carpeta `BIOS/` de la Carpeta de Usuario, y Ginny pide el
permiso «Acceso a todos los archivos» la primera vez que se abre un juego de CD.
