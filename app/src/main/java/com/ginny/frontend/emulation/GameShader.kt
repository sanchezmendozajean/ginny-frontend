package com.ginny.frontend.emulation

import com.swordfish.libretrodroid.ShaderConfig

/** Shaders que ofrece LibretroDroid 0.14.0 (`ShaderConfig`), con su nombre para el menú y el id que se guarda. */
enum class GameShader(val id: String, val label: String, val config: ShaderConfig) {
    NONE("none", "Ninguno", ShaderConfig.Default),
    CRT("crt", "CRT", ShaderConfig.CRT),
    LCD("lcd", "LCD", ShaderConfig.LCD),
    SHARP("sharp", "Nítido", ShaderConfig.Sharp),
    CUT("cut", "Suavizado CUT", ShaderConfig.CUT()),
    CUT2("cut2", "Suavizado CUT 2", ShaderConfig.CUT2()),
    CUT3("cut3", "Suavizado CUT 3", ShaderConfig.CUT3());

    companion object {
        fun byId(id: String?): GameShader = entries.firstOrNull { it.id == id } ?: NONE
    }
}
