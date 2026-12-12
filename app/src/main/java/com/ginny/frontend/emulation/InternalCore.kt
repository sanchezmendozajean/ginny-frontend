package com.ginny.frontend.emulation

import com.ginny.frontend.data.model.SystemId

/**
 * Core de libretro que viene dentro del APK (`app/src/main/jniLibs/arm64-v8a/`). [soFileName] es el
 * nombre exacto del archivo del buildbot de libretro; en tiempo de ejecución está en
 * `applicationInfo.nativeLibraryDir` (por eso `useLegacyPackaging = true`), salvo que el usuario haya importado
 * uno más nuevo (ver [CoreRepository]).
 */
data class InternalCore(
    val id: String,
    val displayName: String,
    val soFileName: String,
    val systems: Set<SystemId>,
)

/** Catálogo de cores integrados y el core por defecto de cada sistema. */
object InternalCores {
    val all: List<InternalCore> = listOf(
        InternalCore("fceumm", "FCEUmm", "fceumm_libretro_android.so", setOf(SystemId.NES)),
        InternalCore("snes9x", "Snes9x", "snes9x_libretro_android.so", setOf(SystemId.SNES)),
        InternalCore("gambatte", "Gambatte", "gambatte_libretro_android.so", setOf(SystemId.GB, SystemId.GBC)),
        InternalCore("mgba", "mGBA", "mgba_libretro_android.so", setOf(SystemId.GBA, SystemId.GB, SystemId.GBC)),
        InternalCore("genesis_plus_gx", "Genesis Plus GX", "genesis_plus_gx_libretro_android.so",
            setOf(SystemId.GENESIS, SystemId.MASTERSYSTEM, SystemId.GAMEGEAR)),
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
    )

    fun byId(id: String): InternalCore? = all.firstOrNull { it.id == id }

    fun forSystem(systemId: SystemId): List<InternalCore> = all.filter { systemId in it.systems }

    fun defaultFor(systemId: SystemId): InternalCore? = defaultIds[systemId]?.let(::byId) ?: forSystem(systemId).firstOrNull()
}
