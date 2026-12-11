package com.ginny.frontend.emulation

import android.content.Context
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.ZipInputStream

/**
 * Convierte la URI SAF (`content://`) de un ROM en los bytes que le pasamos al core
 * ([com.swordfish.libretrodroid.GLRetroViewData.gameFileBytes]). Los ROMs de cartucho pesan pocos MB, así que se
 * leen enteros a memoria; no hace falta copiarlos a `cacheDir`. Un `.zip` se descomprime en memoria y se usa su
 * primer archivo cuya extensión sea de ROM.
 */
object RomLoader {

    class LoadedRom(val bytes: ByteArray, val fileName: String)

    /** Tope de seguridad para no agotar la memoria con un archivo que no es un ROM de cartucho. */
    private const val MAX_ROM_BYTES = 128L * 1024 * 1024

    /** Bloquea: llamar desde un hilo de fondo. */
    fun load(context: Context, uri: Uri, romFileName: String, romExtensions: Set<String>): LoadedRom {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IOException("No se pudo abrir el ROM ($uri)")
        input.use { stream ->
            if (!romFileName.endsWith(".zip", ignoreCase = true)) {
                return LoadedRom(readLimited(stream), romFileName)
            }
            val romOnlyExtensions = romExtensions - "zip"
            ZipInputStream(stream).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.isDirectory) continue
                    if (entry.name.substringAfterLast('.', "").lowercase() in romOnlyExtensions) {
                        return LoadedRom(readLimited(zip), entry.name.substringAfterLast('/'))
                    }
                }
            }
            throw IOException("El .zip no contiene un ROM (${romOnlyExtensions.joinToString()})")
        }
    }

    private fun readLimited(stream: java.io.InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val read = stream.read(buffer)
            if (read < 0) break
            total += read
            if (total > MAX_ROM_BYTES) throw IOException("El ROM es demasiado grande")
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }
}
