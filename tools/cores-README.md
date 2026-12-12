# Cores de libretro de la emulación integrada

Los cores van dentro del APK, en `app/src/main/jniLibs/arm64-v8a/` (solo arm64-v8a). Se descargan del buildbot de
libretro, que los publica comprimidos como `<core>.so.zip`:

`https://buildbot.libretro.com/nightly/android/latest/arm64-v8a/<archivo>.so.zip`

Descomprime el `.so` dentro de `app/src/main/jniLibs/arm64-v8a/` (el nombre del archivo debe quedar tal cual; es el
`soFileName` de `emulation/InternalCore.kt`).

| Core | Archivo | Sistemas | Fase |
|---|---|---|---|
| mGBA | `mgba_libretro_android.so.zip` | GBA (también GB y GBC) | 1 (incluido) |
| FCEUmm | `fceumm_libretro_android.so.zip` | NES | 4 (incluido) |
| Snes9x | `snes9x_libretro_android.so.zip` | SNES | 4 (incluido) |
| Gambatte | `gambatte_libretro_android.so.zip` | GB, GBC | 4 (incluido) |
| Genesis Plus GX | `genesis_plus_gx_libretro_android.so.zip` | Mega Drive / Genesis | 4 (incluido) |

Al agregar un core, agrega también su texto de licencia en `licenses/` y su fila en Configuración → Créditos
(Snes9x y Genesis Plus GX son de uso no comercial: dilo en la fila).
