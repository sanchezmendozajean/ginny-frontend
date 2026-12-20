package com.ginny.frontend.emulation

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONObject
import java.io.File

/** Una partida guardada: su id (nombre de archivo), miniatura (puede faltar) y de qué core y cuándo es. */
class SavedGame(
    val id: String,
    val thumbnail: Bitmap?,
    val savedAtMillis: Long,
    val coreId: String,
    val coreSha: String,
)

/** Lo que pasó al guardar: la partida nueva y las más antiguas que hubo que borrar para respetar [SaveStateRepository.MAX_SAVES]. */
class SaveResult(val id: String, val savedAtMillis: Long, val evictedIds: List<String>)

/**
 * Partidas guardadas de **un juego**, en `states/<sistema>/<juego>/` dentro del almacenamiento propio de la app. Por
 * partida: `<id>.state` (lo que devuelve `serializeState()`), `<id>.png` (miniatura) y `<id>.json` (fecha, core y SHA-256
 * del core que la creó). El id de una partida nueva es el instante en que se guardó, en milisegundos.
 *
 * No hay «slots»: cada vez que se guarda se añade una partida, y hay como máximo [MAX_SAVES]; al pasarse, se borra la
 * más antigua. [list] las devuelve de la más reciente a la más antigua. Las de la versión anterior (`auto` y `1`..`6`)
 * se leen igual, como una partida más.
 *
 * Todo bloquea: llamar desde un hilo de fondo.
 */
class SaveStateRepository(private val dir: File) {

    fun list(): List<SavedGame> = dir.listFiles { f -> f.isFile && f.name.endsWith(".json") }
        .orEmpty()
        .mapNotNull { read(it.name.removeSuffix(".json")) }
        .sortedByDescending { it.savedAtMillis }

    private fun read(id: String): SavedGame? {
        val state = File(dir, "$id.state")
        val meta = File(dir, "$id.json")
        if (!state.isFile || !meta.isFile) return null
        return runCatching {
            val json = JSONObject(meta.readText())
            SavedGame(
                id = id,
                thumbnail = File(dir, "$id.png").takeIf { it.isFile }?.let { BitmapFactory.decodeFile(it.path) },
                savedAtMillis = json.optLong("savedAt", state.lastModified()),
                coreId = json.optString("coreId"),
                coreSha = json.optString("coreSha"),
            )
        }.getOrNull()
    }

    fun readState(id: String): ByteArray? =
        File(dir, "$id.state").takeIf { it.isFile }?.readBytes()

    /** Guarda una partida nueva y borra las más antiguas que sobren (ver [SaveResult.evictedIds]). */
    fun write(state: ByteArray, thumbnail: Bitmap?, coreId: String, coreSha: String): SaveResult {
        dir.mkdirs()
        var savedAt = System.currentTimeMillis()
        while (File(dir, "$savedAt.json").exists()) savedAt++ // dos guardados en el mismo milisegundo: no se pisan
        val id = savedAt.toString()
        // Primero la miniatura y los metadatos, y al final el estado: una partida solo cuenta si están el .state y el
        // .json, así un corte a medias no deja una partida rota a la vista.
        if (thumbnail != null) {
            writeAtomically(File(dir, "$id.png")) { out -> thumbnail.compress(Bitmap.CompressFormat.PNG, 100, out) }
        }
        val meta = JSONObject()
            .put("savedAt", savedAt)
            .put("coreId", coreId)
            .put("coreSha", coreSha)
        writeAtomically(File(dir, "$id.state")) { out -> out.write(state) }
        writeAtomically(File(dir, "$id.json")) { out -> out.write(meta.toString().toByteArray()) }

        val evicted = list().drop(MAX_SAVES).map { it.id }
        evicted.forEach { delete(it) }
        return SaveResult(id, savedAt, evicted)
    }

    fun delete(id: String) {
        listOf("state", "png", "json").forEach { File(dir, "$id.$it").delete() }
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
        /** Máximo de partidas guardadas por juego. */
        const val MAX_SAVES = 10
    }
}
