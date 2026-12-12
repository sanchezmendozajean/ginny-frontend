package com.ginny.frontend.emulation

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/** De dónde viene el `.so` que se usa para un core. */
sealed interface CoreOrigin {
    data object Bundled : CoreOrigin
    data class Imported(val sourceName: String, val importedAtMillis: Long, val sizeBytes: Long, val sha256: String) : CoreOrigin
}

/** Un archivo de la carpeta elegida que sí es un core compatible: ya validado y copiado a `cacheDir`. */
class CoreCandidate(val core: InternalCore, val sourceName: String, val file: File, val sha256: String, val replacesImported: Boolean)

/** Un archivo de la carpeta que no se importa, con el motivo. */
class IgnoredFile(val name: String, val reason: String)

class CoreScanResult(val found: List<CoreCandidate>, val ignored: List<IgnoredFile>)

/**
 * Dónde está el `.so` de cada core integrado y cómo actualizarlo (plan 5.3.1).
 *
 * Resolución: si hay uno **importado** en `filesDir/cores/<soFileName>`, se usa ese; si no, el incluido en el APK
 * (`applicationInfo.nativeLibraryDir`). Importar **copia** el archivo: Android no permite `dlopen` desde el
 * almacenamiento compartido ni desde URIs de SAF, pero sí desde el almacenamiento interno privado. Después de importar,
 * la carpeta de origen no se vuelve a leer.
 *
 * Metadatos de lo importado en `filesDir/cores/cores.json` (archivo de origen, fecha, tamaño y SHA-256).
 *
 * Todo bloquea: llamar desde un hilo de fondo (salvo [resolve] y [origin], que son rápidas).
 */
class CoreRepository(private val context: Context) {

    private val coresDir get() = File(context.filesDir, "cores")
    private val metaFile get() = File(coresDir, "cores.json")
    private val importCache get() = File(context.cacheDir, "cores-import")

    /** El `.so` que hay que cargar para [core]. */
    fun resolve(core: InternalCore): File {
        val imported = File(coresDir, core.soFileName)
        return if (imported.isFile) imported else File(context.applicationInfo.nativeLibraryDir, core.soFileName)
    }

    fun isImported(core: InternalCore): Boolean = File(coresDir, core.soFileName).isFile

    fun origin(core: InternalCore): CoreOrigin {
        if (!isImported(core)) return CoreOrigin.Bundled
        val file = File(coresDir, core.soFileName)
        val meta = readMeta().optJSONObject(core.soFileName)
        return CoreOrigin.Imported(
            sourceName = meta?.optString("source").orEmpty().ifEmpty { core.soFileName },
            importedAtMillis = meta?.optLong("importedAt", file.lastModified()) ?: file.lastModified(),
            sizeBytes = file.length(),
            sha256 = meta?.optString("sha256").orEmpty().ifEmpty { sha256(file) },
        )
    }

    /** Borra la copia importada: vuelve a usarse el core incluido en el APK. */
    fun revertToBundled(core: InternalCore) {
        File(coresDir, core.soFileName).delete()
        val meta = readMeta()
        meta.remove(core.soFileName)
        writeMeta(meta)
    }

    // --- Importar desde una carpeta -------------------------------------------------------------------------------

    /**
     * Revisa la carpeta (sin entrar en subcarpetas) y separa lo que es un core compatible de lo que se ignora. Los
     * candidatos válidos quedan en `cacheDir/cores-import/`: confirma con [import] o descarta con [discard].
     */
    fun scan(context: Context, treeUri: Uri): CoreScanResult {
        discard()
        importCache.mkdirs()
        val root = DocumentFile.fromTreeUri(context, treeUri)
            ?: return CoreScanResult(emptyList(), listOf(IgnoredFile(treeUri.toString(), "no se pudo abrir la carpeta")))
        val found = mutableListOf<CoreCandidate>()
        val ignored = mutableListOf<IgnoredFile>()
        for (doc in root.listFiles().sortedBy { it.name.orEmpty().lowercase() }) {
            val name = doc.name ?: continue
            if (doc.isDirectory) continue
            val isZip = name.endsWith(".so.zip", ignoreCase = true)
            val soName = if (isZip) name.dropLast(".zip".length) else name
            val core = InternalCores.all.firstOrNull { it.soFileName.equals(soName, ignoreCase = true) }
            if (core == null) { ignored += IgnoredFile(name, "nombre desconocido (no es un core de Ginny)"); continue }
            if (doc.length() > MAX_CORE_BYTES) { ignored += IgnoredFile(name, "archivo demasiado grande"); continue }
            val bytes = runCatching {
                context.contentResolver.openInputStream(doc.uri)?.use { input ->
                    if (isZip) unzipSingle(input, core.soFileName) else input.readBytes()
                }
            }.getOrNull()
            if (bytes == null) { ignored += IgnoredFile(name, if (isZip) "el .zip no contiene ${core.soFileName}" else "no se pudo leer"); continue }
            when (val problem = elfProblem(bytes)) {
                null -> {
                    val staged = File(importCache, core.soFileName)
                    staged.writeBytes(bytes)
                    found += CoreCandidate(core, name, staged, sha256(bytes), replacesImported = isImported(core))
                }
                else -> ignored += IgnoredFile(name, problem)
            }
        }
        return CoreScanResult(found, ignored)
    }

    /** Copia los candidatos a `filesDir/cores/` (a un temporal y luego renombra: nunca queda un core a medias). */
    fun import(candidates: List<CoreCandidate>) {
        coresDir.mkdirs()
        val meta = readMeta()
        for (candidate in candidates) {
            val target = File(coresDir, candidate.core.soFileName)
            val tmp = File(coresDir, candidate.core.soFileName + ".tmp")
            candidate.file.copyTo(tmp, overwrite = true)
            if (!tmp.renameTo(target)) { target.delete(); tmp.renameTo(target) }
            meta.put(
                candidate.core.soFileName,
                JSONObject()
                    .put("source", candidate.sourceName)
                    .put("importedAt", System.currentTimeMillis())
                    .put("size", target.length())
                    .put("sha256", candidate.sha256),
            )
        }
        writeMeta(meta)
        discard()
    }

    /** Descarta lo que dejó [scan] en la caché. */
    fun discard() {
        importCache.deleteRecursively()
    }

    // --- Utilidades -----------------------------------------------------------------------------------------------

    /** SHA-256 del `.so` que se usaría ahora para [core]. */
    fun sha256(core: InternalCore): String = sha256(resolve(core))

    private fun readMeta(): JSONObject = runCatching { JSONObject(metaFile.readText()) }.getOrDefault(JSONObject())

    private fun writeMeta(json: JSONObject) {
        coresDir.mkdirs()
        val tmp = File(coresDir, "cores.json.tmp")
        tmp.writeText(json.toString())
        if (!tmp.renameTo(metaFile)) { metaFile.delete(); tmp.renameTo(metaFile) }
    }

    private fun unzipSingle(input: InputStream, soFileName: String): ByteArray? {
        ZipInputStream(input).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: return null
                if (!entry.isDirectory && entry.name.substringAfterLast('/').equals(soFileName, ignoreCase = true)) {
                    val out = ByteArrayOutputStream()
                    zip.copyTo(out)
                    return out.toByteArray()
                }
            }
        }
    }

    companion object {
        private const val MAX_CORE_BYTES = 128L * 1024 * 1024

        /**
         * Por qué estos bytes no sirven como core de Android arm64, o null si sirven: cabecera `\x7FELF`, clase de 64 bits
         * y `e_machine == 0xB7` (AArch64). Así se descartan cores de 32 bits o de PC con el mismo nombre.
         */
        fun elfProblem(bytes: ByteArray): String? {
            if (bytes.size < 20 || bytes[0] != 0x7F.toByte() || bytes[1] != 'E'.code.toByte() ||
                bytes[2] != 'L'.code.toByte() || bytes[3] != 'F'.code.toByte()
            ) return "no es un archivo ELF (¿es un core de Android?)"
            if (bytes[4].toInt() != 2) return "es de 32 bits (Ginny necesita arm64)"
            val machine = (bytes[18].toInt() and 0xFF) or ((bytes[19].toInt() and 0xFF) shl 8)
            if (machine != 0xB7) return "arquitectura distinta de arm64 (e_machine 0x${machine.toString(16)})"
            return null
        }

        fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
