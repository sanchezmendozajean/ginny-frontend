package com.ginny.frontend.emulation

import com.ginny.frontend.data.model.SystemId

/**
 * Core de libretro de la emulación integrada. No viene en el APK: se descarga o se importa (ver [CoreRepository]).
 * [soFileName] es el nombre exacto del archivo del buildbot de libretro; [approxSizeMb] solo sirve para avisar del
 * tamaño de la descarga.
 */
data class InternalCore(
    val id: String,
    val displayName: String,
    val soFileName: String,
    val systems: Set<SystemId>,
    val approxSizeMb: Int,
    /** Renderiza con la GPU (OpenGL ES) dentro de `retro_run`: la pausa no puede basarse en `frameSpeed = 0`. */
    val hardwareRendered: Boolean = false,
)

/** Catálogo de cores integrados y el core por defecto de cada sistema. */
object InternalCores {
    val all: List<InternalCore> = listOf(
        InternalCore("fceumm", "FCEUmm", "fceumm_libretro_android.so", setOf(SystemId.NES), 3),
        InternalCore("snes9x", "Snes9x", "snes9x_libretro_android.so", setOf(SystemId.SNES), 3),
        InternalCore("gambatte", "Gambatte", "gambatte_libretro_android.so", setOf(SystemId.GB, SystemId.GBC), 3),
        InternalCore("mgba", "mGBA", "mgba_libretro_android.so", setOf(SystemId.GBA, SystemId.GB, SystemId.GBC), 3),
        InternalCore("genesis_plus_gx", "Genesis Plus GX", "genesis_plus_gx_libretro_android.so",
            setOf(SystemId.GENESIS, SystemId.MASTERSYSTEM, SystemId.GAMEGEAR), 11),
        InternalCore("mednafen_pce_fast", "Beetle PCE Fast", "mednafen_pce_fast_libretro_android.so", setOf(SystemId.PCENGINE), 1),
        InternalCore("mednafen_ngp", "Beetle NeoPop", "mednafen_ngp_libretro_android.so", setOf(SystemId.NGP, SystemId.NGPC), 1),
        // PlayStation: PCSX ReARMed es el rápido para consolas portátiles (render por software, dinarec ARM64). Su BIOS es
        // opcional: sin ella emula la BIOS (menos compatible).
        InternalCore("pcsx_rearmed", "PCSX ReARMed", "pcsx_rearmed_libretro_android.so", setOf(SystemId.PS1), 1),
        // Arcade: el ROM es un .zip que depende de su romset padre y de BIOS (neogeo.zip) en la misma carpeta, y del
        // romset exacto de la versión del core (los nightly cambian). Pesan ~18 MB cada uno.
        InternalCore("fbneo", "FinalBurn Neo", "fbneo_libretro_android.so", setOf(SystemId.NEOGEO, SystemId.FBNEO), 18),
        InternalCore("mame2010", "MAME 2010 (romset ~0.139)", "mame2010_libretro_android.so", setOf(SystemId.MAME), 17),
        // PICO-8: Retro8, reimplementación libre (render por software, ~0,7 MB). Los carts son .p8 o .p8.png.
        InternalCore("retro8", "Retro8", "retro8_libretro_android.so", setOf(SystemId.PICO8), 1),
        // Sega Dreamcast, Naomi y Atomiswave: Flycast (render por GPU, ~17 MB). Dreamcast arranca sin BIOS (BIOS emulada);
        // Naomi y Atomiswave exigen su BIOS (naomi.zip / awbios.zip) y un romset zip del mismo conjunto que el core.
        InternalCore("flycast", "Flycast", "flycast_libretro_android.so",
            setOf(SystemId.DREAMCAST, SystemId.NAOMI, SystemId.ATOMISWAVE), 17, hardwareRendered = true),
        // Nintendo 64: Mupen64Plus-Next en su variante GLES3 (render por GPU). No necesita BIOS.
        InternalCore("mupen64plus_next_gles3", "Mupen64Plus-Next", "mupen64plus_next_gles3_libretro_android.so",
            setOf(SystemId.N64), 6, hardwareRendered = true),
    )

    /** Core por defecto de cada sistema (el que se usa si el usuario no eligió otro). */
    private val defaultIds: Map<SystemId, String> = mapOf(
        SystemId.NES to "fceumm",
        SystemId.SNES to "snes9x",
        SystemId.GB to "gambatte",
        SystemId.GBC to "gambatte",
        SystemId.GBA to "mgba",
        SystemId.GENESIS to "genesis_plus_gx",
        SystemId.MASTERSYSTEM to "genesis_plus_gx",
        SystemId.GAMEGEAR to "genesis_plus_gx",
        SystemId.PCENGINE to "mednafen_pce_fast",
        SystemId.NGP to "mednafen_ngp",
        SystemId.NGPC to "mednafen_ngp",
        SystemId.NEOGEO to "fbneo",
        SystemId.FBNEO to "fbneo",
        SystemId.MAME to "mame2010",
        SystemId.PS1 to "pcsx_rearmed",
        SystemId.N64 to "mupen64plus_next_gles3",
        SystemId.PICO8 to "retro8",
        SystemId.DREAMCAST to "flycast",
        SystemId.NAOMI to "flycast",
        SystemId.ATOMISWAVE to "flycast",
    )

    /**
     * Formatos de juegos de CD: varios archivos (`.cue` + `.bin`) o cientos de MB (`.chd`). No se cargan en memoria ni se
     * copian: el core los lee por su ruta real, lo que exige el permiso «Acceso a todos los archivos».
     */
    val cdRomExtensions: Set<String> = setOf("cue", "ccd", "chd", "m3u")

    /**
     * Sistemas cuyos juegos se leen siempre por su ruta real: los arcade (sus ROMs son .zip que necesitan a su lado el
     * romset padre y la BIOS `neogeo.zip`) y PlayStation (imágenes de disco de cientos de MB, en varios formatos).
     */
    private val realPathSystems: Set<SystemId> = setOf(
        SystemId.NEOGEO, SystemId.FBNEO, SystemId.MAME, SystemId.PS1,
        SystemId.DREAMCAST, SystemId.NAOMI, SystemId.ATOMISWAVE,
    )

    /**
     * ¿Hay que darle al core la ruta real del juego (sin copiarlo)? Sí en los juegos de CD (varios archivos o cientos de
     * MB), en PlayStation y en los arcade (el core busca el romset padre y la BIOS en la misma carpeta). Exige «Acceso a todos los archivos».
     */
    fun needsRealPath(systemId: SystemId, romFileName: String): Boolean =
        systemId in realPathSystems || romFileName.substringAfterLast('.', "").lowercase() in cdRomExtensions

    /** Archivos de BIOS que un sistema de CD necesita en el directorio de sistema del core (nombre → patrón). */
    private val cdBios: Map<SystemId, Pair<String, Regex>> = mapOf(
        SystemId.PCENGINE to ("syscard3.pce" to Regex("(?i)syscard.*\\.pce")),
        SystemId.NAOMI to ("naomi.zip" to Regex("(?i)naomi\\.zip")),
        SystemId.ATOMISWAVE to ("awbios.zip" to Regex("(?i)awbios\\.zip")),
    )

    /** Mensaje si falta la BIOS de CD de [systemId] en [biosDir]; null si está o el sistema no la necesita. */
    fun missingCdBios(systemId: SystemId, biosDir: java.io.File): String? {
        val (name, pattern) = cdBios[systemId] ?: return null
        val present = biosDir.listFiles()?.any { it.isFile && pattern.matches(it.name) } == true
        return if (present) null else "Falta la BIOS $name. Ponla en la carpeta BIOS de tu Carpeta de Usuario"
    }

    fun byId(id: String): InternalCore? = all.firstOrNull { it.id == id }

    fun forSystem(systemId: SystemId): List<InternalCore> = all.filter { systemId in it.systems }

    fun defaultFor(systemId: SystemId): InternalCore? = defaultIds[systemId]?.let(::byId) ?: forSystem(systemId).firstOrNull()
}
