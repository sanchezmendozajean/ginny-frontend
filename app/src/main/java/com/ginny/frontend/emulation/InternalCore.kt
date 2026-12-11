package com.ginny.frontend.emulation

import com.ginny.frontend.data.model.SystemId

/**
 * Core de libretro que viene dentro del APK (`app/src/main/jniLibs/arm64-v8a/`). [soFileName] es el
 * nombre exacto del archivo del buildbot de libretro; en tiempo de ejecución está en
 * `applicationInfo.nativeLibraryDir` (por eso `useLegacyPackaging = true`).
 */
data class InternalCore(
    val id: String,
    val displayName: String,
    val soFileName: String,
    val systems: Set<SystemId>,
)

/** Catálogo de cores integrados. Por ahora solo mGBA (fase 1); el resto del MVP llega en la fase 4. */
object InternalCores {
    val all: List<InternalCore> = listOf(
        InternalCore("mgba", "mGBA", "mgba_libretro_android.so", setOf(SystemId.GBA)),
    )

    fun byId(id: String): InternalCore? = all.firstOrNull { it.id == id }

    /** Core por defecto de un sistema: el primero del catálogo que lo soporta. */
    fun defaultFor(systemId: SystemId): InternalCore? = all.firstOrNull { systemId in it.systems }
}
