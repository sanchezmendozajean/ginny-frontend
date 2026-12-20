package com.ginny.frontend.emulation

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Datos de un core instalado en el dispositivo: de dónde salió el `.so`, cuándo y su huella. */
data class CoreOrigin(val sourceName: String, val importedAtMillis: Long, val sizeBytes: Long, val sha256: String)

/** Un archivo de la carpeta elegida que sí es un core compatible: ya validado y copiado a `cacheDir`. */
class CoreCandidate(val core: InternalCore, val sourceName: String, val file: File, val sha256: String, val replacesImported: Boolean)

/** Un archivo de la carpeta que no se importa, con el motivo. */
class IgnoredFile(val name: String, val reason: String)

class CoreScanResult(val found: List<CoreCandidate>, val ignored: List<IgnoredFile>)

/**
 * Dónde está el `.so` de cada core integrado y cómo instalarlo o actualizarlo.
 *
 * Los cores **no vienen en el APK**: se instalan después (descarga del buildbot de libretro o importación desde una
 * carpeta) en `filesDir/cores/<soFileName>`. Ahí es donde Android permite `dlopen` (no desde el almacenamiento
 * compartido ni desde URIs de SAF). Así se pueden actualizar sin esperar una versión nueva de la app.
 *
 * Metadatos en `filesDir/cores/cores.json` (archivo de origen, fecha, tamaño y SHA-256).
 *
 * Todo bloquea: llamar desde un hilo de fondo (salvo [resolve], [isInstalled] y [origin], que son rápidas).
 */
class CoreRepository(private val context: Context) {

    private val coresDir get() = File(context.filesDir, "cores")
    private val metaFile get() = File(coresDir, "cores.json")
    private val importCache get() = File(context.cacheDir, "cores-import")

    /** El `.so` de [core] (puede no existir: ver [isInstalled]). */
    fun resolve(core: InternalCore): File = File(coresDir, core.soFileName)

    /** true si el `.so` de [core] está en el dispositivo y se puede jugar con él. */
    fun isInstalled(core: InternalCore): Boolean = resolve(core).isFile

    /** Datos del core instalado, o null si no está. */
    fun origin(core: InternalCore): CoreOrigin? {
        if (!isInstalled(core)) return null
        val file = resolve(core)
        val meta = readMeta().optJSONObject(core.soFileName)
        return CoreOrigin(
            sourceName = meta?.optString("source").orEmpty().ifEmpty { core.soFileName },
            importedAtMillis = meta?.optLong("importedAt", file.lastModified()) ?: file.lastModified(),
            sizeBytes = file.length(),
            sha256 = meta?.optString("sha256").orEmpty().ifEmpty { sha256(file) },
        )
    }

    /** Borra el core instalado (se puede volver a descargar o importar). */
    fun remove(core: InternalCore) {
        resolve(core).delete()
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
            // Un .zip que no es «<core>.so.zip» es un paquete con varios cores (lo que crea «Exportar»).
            if (name.endsWith(".zip", ignoreCase = true) && !name.endsWith(".so.zip", ignoreCase = true)) {
                scanArchive(context, doc, name, found, ignored)
                continue
            }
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
            stage(core, name, bytes, found, ignored)
        }
        return CoreScanResult(found, ignored)
    }

    /** Valida [bytes] como core de Android arm64 y, si sirve, lo deja en la caché como candidato. */
    private fun stage(core: InternalCore, sourceName: String, bytes: ByteArray, found: MutableList<CoreCandidate>, ignored: MutableList<IgnoredFile>) {
        val problem = elfProblem(bytes)
        if (problem != null) { ignored += IgnoredFile(sourceName, problem); return }
        importCache.mkdirs()
        val staged = File(importCache, core.soFileName)
        staged.writeBytes(bytes)
        found.removeAll { it.core == core }
        found += CoreCandidate(core, sourceName, staged, sha256(bytes), replacesImported = isInstalled(core))
    }

    /** Recorre un .zip con varios cores dentro (sin subcarpetas anidadas de importancia: se mira el nombre del archivo). */
    private fun scanArchive(context: Context, doc: DocumentFile, name: String, found: MutableList<CoreCandidate>, ignored: MutableList<IgnoredFile>) {
        var matched = 0
        val ok = runCatching {
            context.contentResolver.openInputStream(doc.uri)?.use { input ->
                ZipInputStream(input).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        if (entry.isDirectory) continue
                        val entryName = entry.name.substringAfterLast('/')
                        val core = InternalCores.all.firstOrNull { it.soFileName.equals(entryName, ignoreCase = true) } ?: continue
                        val out = ByteArrayOutputStream()
                        val buffer = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            val read = zip.read(buffer)
                            if (read < 0) break
                            total += read
                            if (total > MAX_CORE_BYTES) break
                            out.write(buffer, 0, read)
                        }
                        matched++
                        if (total > MAX_CORE_BYTES) { ignored += IgnoredFile("$name › $entryName", "archivo demasiado grande"); continue }
                        stage(core, "$name › $entryName", out.toByteArray(), found, ignored)
                    }
                }
            } != null
        }.getOrDefault(false)
        if (!ok) ignored += IgnoredFile(name, "no se pudo leer el .zip")
        else if (matched == 0) ignored += IgnoredFile(name, "el .zip no contiene cores de Ginny")
    }

    // --- Exportar ---------------------------------------------------------------------------------------------------

    /**
     * Guarda en [treeUri] un .zip con los cores que hay ahora en el sistema (los incluidos y los importados, tal como
     * se usarían). Devuelve el nombre del archivo creado y cuántos cores lleva, o null si no se pudo escribir.
     */
    fun export(context: Context, treeUri: Uri): Pair<String, Int>? {
        val root = DocumentFile.fromTreeUri(context, treeUri)?.takeIf { it.canWrite() } ?: return null
        val cores = InternalCores.all.filter { isInstalled(it) }.distinctBy { it.soFileName }
        if (cores.isEmpty()) return null
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US).format(java.util.Date())
        val baseName = "ginny-cores-$stamp"
        // createFile no pisa: si ya existe, el proveedor le agrega un número. El tipo MIME evita que le ponga otra extensión.
        val target = root.createFile("application/zip", "$baseName.zip") ?: return null
        val written = runCatching {
            context.contentResolver.openOutputStream(target.uri, "w")?.use { raw ->
                ZipOutputStream(raw.buffered()).use { zip ->
                    for (core in cores) {
                        zip.putNextEntry(ZipEntry(core.soFileName))
                        resolve(core).inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                    }
                }
            } != null
        }.getOrDefault(false)
        if (!written) { target.delete(); return null }
        return (target.name ?: "$baseName.zip") to cores.size
    }

    // --- Descargar --------------------------------------------------------------------------------------------------

    /** Baja el `.so` de [core] del buildbot de libretro (Android arm64) o devuelve null si no se pudo. */
    private fun fetchFromBuildbot(core: InternalCore): ByteArray? = runCatching {
        val request = okhttp3.Request.Builder().url("$BUILDBOT_URL/${core.soFileName}.zip").build()
        com.ginny.frontend.data.scrap.ScrapHttp.client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use null
            val body = response.body ?: return@use null
            if (body.contentLength() > MAX_CORE_BYTES) return@use null
            unzipSingle(body.byteStream(), core.soFileName)
        }
    }.getOrNull()

    /**
     * Baja la última versión de cada core del buildbot de libretro y la valida igual que [scan]. Los candidatos válidos
     * quedan en la caché: confirma con [import] o descarta con [discard]. [onProgress] recibe el core que se está
     * bajando y cuántos van ya.
     */
    fun download(onProgress: (core: InternalCore, done: Int, total: Int) -> Unit): CoreScanResult {
        discard()
        importCache.mkdirs()
        val found = mutableListOf<CoreCandidate>()
        val ignored = mutableListOf<IgnoredFile>()
        val cores = InternalCores.all
        cores.forEachIndexed { index, core ->
            onProgress(core, index, cores.size)
            val bytes = fetchFromBuildbot(core)
            if (bytes == null) ignored += IgnoredFile("${core.soFileName}.zip", "no se pudo descargar")
            else stage(core, "buildbot de libretro", bytes, found, ignored)
        }
        onProgress(cores.last(), cores.size, cores.size)
        return CoreScanResult(found, ignored)
    }

    /**
     * Descarga e instala **un** core sin pedir confirmación (lo pide el usuario al querer jugar o con «Descargar»).
     * Devuelve null si quedó instalado, o el motivo del fallo para mostrarlo.
     */
    fun installFromBuildbot(core: InternalCore): String? {
        val found = mutableListOf<CoreCandidate>()
        val ignored = mutableListOf<IgnoredFile>()
        val bytes = fetchFromBuildbot(core) ?: return "No se pudo descargar. Revisa la conexión a internet."
        stage(core, "buildbot de libretro", bytes, found, ignored)
        if (found.isEmpty()) return ignored.firstOrNull()?.reason ?: "El archivo descargado no es un core válido."
        import(found)
        return null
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

        /** Compilaciones nocturnas oficiales de libretro para Android arm64 (HTTPS). */
        private const val BUILDBOT_URL = "https://buildbot.libretro.com/nightly/android/latest/arm64-v8a"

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
