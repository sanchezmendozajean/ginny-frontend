package com.ginny.frontend.emulation

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONObject
import java.io.File

/** Un slot de estado guardado: miniatura (puede faltar) y de qué core y cuándo es. */
class SaveSlot(
    val thumbnail: Bitmap?,
    val savedAtMillis: Long,
    val coreId: String,
    val coreSha: String,
)

/**
 * Slots de estados guardados de **un juego**, en `states/<sistema>/<juego>/` dentro del almacenamiento propio de la
 * app. Por slot: `<id>.state` (lo que devuelve `serializeState()`), `<id>.png` (miniatura) y `<id>.json` (fecha, core
 * y SHA-256 del core que lo creó). Los índices de la interfaz son: 0 = slot automático de salida, 1..[SLOT_COUNT] =
 * slots normales.
 *
 * Todo bloquea: llamar desde un hilo de fondo.
 */
class SaveStateRepository(private val dir: File) {

    fun idFor(index: Int): String = if (index == AUTO_INDEX) "auto" else index.toString()

    fun list(): List<SaveSlot?> = (0..SLOT_COUNT).map { read(it) }

    private fun read(index: Int): SaveSlot? {
        val id = idFor(index)
        val state = File(dir, "$id.state")
        val meta = File(dir, "$id.json")
        if (!state.isFile || !meta.isFile) return null
        return runCatching {
            val json = JSONObject(meta.readText())
            SaveSlot(
                thumbnail = File(dir, "$id.png").takeIf { it.isFile }?.let { BitmapFactory.decodeFile(it.path) },
                savedAtMillis = json.optLong("savedAt", state.lastModified()),
                coreId = json.optString("coreId"),
                coreSha = json.optString("coreSha"),
            )
        }.getOrNull()
    }

    fun readState(index: Int): ByteArray? =
        File(dir, "${idFor(index)}.state").takeIf { it.isFile }?.readBytes()

    fun write(index: Int, state: ByteArray, thumbnail: Bitmap?, coreId: String, coreSha: String) {
        dir.mkdirs()
        val id = idFor(index)
        // Primero la miniatura y los metadatos, y al final el estado: un slot solo cuenta si están el .state y el
        // .json, así un corte a medias no deja un slot roto a la vista.
        if (thumbnail != null) {
            writeAtomically(File(dir, "$id.png")) { out -> thumbnail.compress(Bitmap.CompressFormat.PNG, 100, out) }
        } else {
            File(dir, "$id.png").delete()
        }
        val meta = JSONObject()
            .put("savedAt", System.currentTimeMillis())
            .put("coreId", coreId)
            .put("coreSha", coreSha)
        writeAtomically(File(dir, "$id.state")) { out -> out.write(state) }
        writeAtomically(File(dir, "$id.json")) { out -> out.write(meta.toString().toByteArray()) }
    }

    private fun writeAtomically(target: File, writer: (java.io.OutputStream) -> Unit) {
        val tmp = File(dir, target.name + ".tmp")
        tmp.outputStream().use(writer)
        if (!tmp.renameTo(target)) {
            target.delete()
            tmp.renameTo(target)
        }
    }

    companion object {
        const val SLOT_COUNT = 6
        const val AUTO_INDEX = 0
    }
}
