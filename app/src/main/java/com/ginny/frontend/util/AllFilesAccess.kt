package com.ginny.frontend.util

import android.os.Build
import android.os.Environment

/** «Acceso a todos los archivos» (`MANAGE_EXTERNAL_STORAGE`): lo necesitan los juegos de CD del emulador integrado. */
object AllFilesAccess {
    /** Existe desde Android 11 (API 30); antes no hay forma de leer por ruta, así que cuenta como no concedido. */
    fun granted(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()
}
