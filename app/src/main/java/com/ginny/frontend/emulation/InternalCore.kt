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
    )

    /**
     * Formatos de juegos de CD: varios archivos (`.cue` + `.bin`) o cientos de MB (`.chd`). No se cargan en memoria ni se
     * copian: el core los lee por su ruta real, lo que exige el permiso «Acceso a todos los archivos».
     */
    val cdRomExtensions: Set<String> = setOf("cue", "ccd", "chd", "m3u")

    /** Archivos de BIOS que un sistema de CD necesita en el directorio de sistema del core (nombre → patrón). */
    private val cdBios: Map<SystemId, Pair<String, Regex>> = mapOf(
        SystemId.PCENGINE to ("syscard3.pce" to Regex("(?i)syscard.*\\.pce")),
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
