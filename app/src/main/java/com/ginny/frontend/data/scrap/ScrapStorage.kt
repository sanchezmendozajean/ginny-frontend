package com.ginny.frontend.data.scrap

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.ginny.frontend.data.SettingsRepository
import com.ginny.frontend.data.model.SystemId
import com.ginny.frontend.util.SafUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.OutputStream

private const val ASSETS_DIR_NAME = "Assets"

/** Carpeta de los íconos alternativos de cada juego: `icons-alt/<romFileName>/1.png, 2.png...`. */
private const val ICON_ALT_DIR_NAME = "icons-alt"
private const val PART_SUFFIX = ".part"

/** Cuánto vale un índice en memoria antes de volver a listar (por si se cambió la carpeta desde fuera de Ginny). */
private const val INDEX_TTL_MS = 5 * 60 * 1000L

/** Las carpetas que el modal del juego necesita para mostrarlo. */
private val INDEXED_FOLDERS = listOf(
    AssetFolder.METADATA, AssetFolder.BOX_FRONT, AssetFolder.BOX_BACK, AssetFolder.BOX_SPINE, AssetFolder.WHEEL, AssetFolder.VIDEO,
)
// "application/octet-stream" y no la del contenido: los proveedores SAF añaden la extensión canónica
// de la mime al nombre (ver GinnyConfigRepository), y este nombre ya lleva la suya.
private const val PART_MIME_TYPE = "application/octet-stream"

/**
 * Escribe lo que descarga el scrapper en `Assets/<sistema>/...` de la Carpeta de Usuario (ver
 * [AssetFolder] para las carpetas y el formato de los nombres).
 */
class ScrapStorage(
    private val context: Context,
    private val settings: SettingsRepository,
) {
    /**
     * Abre (y crea si falta) `Assets/<sistema>/`. Falla con un [ScrapResult.StorageFailed] **fatal** si
     * no hay Carpeta de Usuario o ya no se puede abrir: sin ella no hay dónde guardar nada.
     */
    suspend fun openSystem(systemId: SystemId): ScrapResult<SystemAssets> = guarded {
        withContext(Dispatchers.IO) {
            val userUri = settings.userFolderUri.first()?.let(Uri::parse)
                ?: return@withContext fatal("no hay Carpeta de Usuario; elígela en Configuración > Carpetas")
            val root = SafUtils.treeDocument(context, userUri)
                ?: return@withContext fatal("no se pudo abrir la Carpeta de Usuario")
            val assets = SafUtils.getOrCreateDirectory(root, ASSETS_DIR_NAME)
                ?: return@withContext fatal("no se pudo abrir la carpeta Assets")
            val systemDir = SafUtils.getOrCreateDirectory(assets, systemId.folderName)
                ?: return@withContext fatal("no se pudo abrir la carpeta de ${systemId.folderName}")
            ScrapResult.Ok(SystemAssets(context, systemDir) { invalidate(systemId) })
        }
    }

    /**
     * Borra todo lo que el scrapper (o el Assets Manager) guardó de un juego en cualquier carpeta:
     * ícono, wheel, cajas, video y metadatos. Lo usa "Eliminar juego". Devuelve cuántos archivos borró.
     */
    suspend fun deleteGameAssets(systemId: SystemId, romFileName: String): Int {
        val system = (openSystem(systemId) as? ScrapResult.Ok)?.value ?: return 0
        return system.deleteGame(romFileName)
    }

    /**
     * Lee lo que ya hay guardado de un juego para **mostrarlo**: sus metadatos y las imágenes de la
     * caja y el wheel. Es solo lectura: no crea carpetas (a diferencia de [openSystem]). Si falta la
     * Carpeta de Usuario, la carpeta del sistema o el juego no se scrapeó, devuelve [GameAssets.EMPTY].
     */
    suspend fun readGameAssets(systemId: SystemId, romFileName: String): GameAssets = try {
        withContext(Dispatchers.IO) {
            val index = indexFor(systemId) ?: return@withContext GameAssets.EMPTY
            val key = romFileName.lowercase()
            fun uriOf(folder: AssetFolder): Uri? {
                val files = index.folders[folder] ?: return null
                return folder.extensions.firstNotNullOfOrNull { ext -> files["$key.$ext"] }
            }
            GameAssets(
                metadata = uriOf(AssetFolder.METADATA)?.let { uri ->
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { it.reader(Charsets.UTF_8).readText() }
                    }.getOrNull()?.let { GameMetadata.fromJson(it) }
                },
                boxFront = uriOf(AssetFolder.BOX_FRONT),
                boxBack = uriOf(AssetFolder.BOX_BACK),
                boxSpine = uriOf(AssetFolder.BOX_SPINE),
                wheel = uriOf(AssetFolder.WHEEL),
                video = uriOf(AssetFolder.VIDEO),
            )
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        GameAssets.EMPTY // permiso perdido o proveedor SAF caído: se muestra como "sin datos"
    }

    // ── Índice de lo guardado, en memoria ─────────────────────────────────────────────────────────
    // Lo que ESDE resuelve cargando una vez el gamelist de cada sistema: aquí, al entrar a un sistema se lista **una vez** cada
    // carpeta de Assets (nombre → URI) y después buscar lo de un juego es una consulta a un mapa, sin tocar el proveedor SAF.

    private class SystemIndex(val folders: Map<AssetFolder, Map<String, Uri>>, val builtAt: Long)

    private val indexes = java.util.concurrent.ConcurrentHashMap<SystemId, SystemIndex>()
    private val indexLocks = java.util.concurrent.ConcurrentHashMap<SystemId, kotlinx.coroutines.sync.Mutex>()

    /** Lista de antemano lo guardado de [systemId] (para que leer un juego no espere al proveedor SAF). */
    suspend fun warmUp(systemId: SystemId) {
        runCatching { indexFor(systemId) }
    }

    /** Descarta el índice de [systemId]: se vuelve a listar la próxima vez (lo llama quien escribe o borra archivos). */
    internal fun invalidate(systemId: SystemId) {
        indexes.remove(systemId)
    }

    private suspend fun indexFor(systemId: SystemId): SystemIndex? {
        indexes[systemId]?.takeIf { System.currentTimeMillis() - it.builtAt < INDEX_TTL_MS }?.let { return it }
        val lock = indexLocks.getOrPut(systemId) { kotlinx.coroutines.sync.Mutex() }
        return lock.withLock {
            indexes[systemId]?.takeIf { System.currentTimeMillis() - it.builtAt < INDEX_TTL_MS }?.let { return@withLock it }
            withContext(Dispatchers.IO) { buildIndex(systemId) }?.also { indexes[systemId] = it }
        }
    }

    private suspend fun buildIndex(systemId: SystemId): SystemIndex? {
        val userUri = settings.userFolderUri.first()?.let(Uri::parse) ?: return null
        val root = SafUtils.treeDocument(context, userUri)?.uri ?: return null
        val assetsDir = FastSaf.findDirectory(context, root, ASSETS_DIR_NAME) ?: return null
        val systemDir = FastSaf.findDirectory(context, assetsDir, systemId.folderName) ?: return null
        val children = FastSaf.listChildren(context, systemDir).filter { it.isDirectory }
        val folders = HashMap<AssetFolder, Map<String, Uri>>()
        for (folder in INDEXED_FOLDERS) {
            val dir = children.firstOrNull { it.name.equals(folder.dirName, ignoreCase = true) } ?: continue
            folders[folder] = FastSaf.listChildren(context, dir.uri)
                .filter { !it.isDirectory && !it.name.endsWith(PART_SUFFIX, ignoreCase = true) }
                .associate { it.name.lowercase() to it.uri }
        }
        return SystemIndex(folders, System.currentTimeMillis())
    }

    private fun fatal(detail: String) = ScrapResult.StorageFailed(detail, fatal = true)
}

/**
 * Las carpetas de un sistema abiertas para escribir. Lista cada carpeta **una sola vez** (cada
 * consulta por SAF es lenta) y mantiene esa lista al día con lo que escribe. No es seguro usarla desde
 * varias corrutinas a la vez: el orquestador la usa de a un juego.
 */
class SystemAssets internal constructor(
    private val context: Context,
    private val systemDir: DocumentFile,
    /** Avisa de que se escribió o borró algo (el índice en memoria de [ScrapStorage] ya no vale). */
    private val onChanged: () -> Unit = {},
) {
    private class FolderState(val dir: DocumentFile, val files: MutableMap<String, DocumentFile>)

    private val folders = HashMap<AssetFolder, FolderState>()

    /** El archivo ya guardado de [romFileName] en [folder] (con cualquiera de sus extensiones), o null. */
    suspend fun find(folder: AssetFolder, romFileName: String): DocumentFile? = withContext(Dispatchers.IO) {
        val state = state(folder, create = false) ?: return@withContext null
        folder.extensions.firstNotNullOfOrNull { ext -> state.files["${romFileName.lowercase()}.$ext"] }
    }

    suspend fun has(folder: AssetFolder, romFileName: String): Boolean = find(folder, romFileName) != null

    /**
     * Guarda en `<carpeta>/<romFileName>.<extension>` lo que escriba [produce]. **Por defecto no
     * sobrescribe**: si ya hay un archivo de ese juego en la carpeta, no llama a [produce] y devuelve el
     * existente. Con [overwrite] lo reemplaza, pero solo cuando lo nuevo ya se descargó completo: si la
     * descarga falla, el archivo anterior queda intacto.
     *
     * Escribe primero en un `.part` y recién al terminar bien lo renombra, así un corte a mitad (cierre
     * de la app, cancelación, error de red) no deja un archivo truncado que luego se tome por bueno; los
     * `.part` sueltos se borran la siguiente vez que se abre la carpeta.
     */
    suspend fun write(
        folder: AssetFolder,
        romFileName: String,
        extension: String,
        overwrite: Boolean = false,
        produce: suspend (OutputStream) -> ScrapResult<Long>,
    ): ScrapResult<Uri> = guarded {
        withContext(Dispatchers.IO) {
            val state = state(folder, create = true)
                ?: return@withContext ScrapResult.StorageFailed("no se pudo crear la carpeta ${folder.dirName}")
            val ext = extension.lowercase().trimStart('.')
            if (!overwrite) {
                folder.extensions.firstNotNullOfOrNull { state.files["${romFileName.lowercase()}.$it"] }
                    ?.let { return@withContext ScrapResult.Ok(it.uri) }
            }

            val finalName = "$romFileName.$ext"
            val part = state.dir.createFile(PART_MIME_TYPE, finalName + PART_SUFFIX)
                ?: return@withContext ScrapResult.StorageFailed("no se pudo crear $finalName")

            var finished = false
            try {
                val out = context.contentResolver.openOutputStream(part.uri, "w")
                    ?: return@withContext ScrapResult.StorageFailed("no se pudo abrir $finalName para escribir")
                val result = out.use { produce(it) }
                if (result is ScrapResult.Failure) return@withContext result
                if (overwrite) {
                    // Recién ahora, con lo nuevo completo, se retira lo anterior (con cualquier extensión).
                    for (old in folder.extensions) {
                        state.files.remove("${romFileName.lowercase()}.$old")?.let { runCatching { it.delete() } }
                    }
                }
                if (!part.renameTo(finalName)) {
                    return@withContext ScrapResult.StorageFailed("no se pudo renombrar $finalName")
                }
                state.files[finalName.lowercase()] = part
                finished = true
                onChanged()
                ScrapResult.Ok(part.uri)
            } finally {
                // También al cancelarse: nunca queda un .part a medias.
                if (!finished) runCatching { part.delete() }
            }
        }
    }

    /** Lee los metadatos guardados de un juego; null si no hay o el archivo no es válido (p. ej. truncado). */
    suspend fun readMetadata(romFileName: String): GameMetadata? = withContext(Dispatchers.IO) {
        val file = find(AssetFolder.METADATA, romFileName) ?: return@withContext null
        val text = runCatching {
            context.contentResolver.openInputStream(file.uri)?.use { it.reader(Charsets.UTF_8).readText() }
        }.getOrNull() ?: return@withContext null
        GameMetadata.fromJson(text)
    }

    /**
     * Guarda los metadatos de un juego, **reemplazando** los anteriores si los hay (a diferencia de las
     * imágenes: el JSON es del scrapper, no del usuario).
     */
    suspend fun writeMetadata(romFileName: String, metadata: GameMetadata): ScrapResult<Uri> = guarded {
        val bytes = metadata.toJson().toByteArray(Charsets.UTF_8)
        val existing = find(AssetFolder.METADATA, romFileName)
        if (existing == null) {
            write(AssetFolder.METADATA, romFileName, "json") { out ->
                out.write(bytes)
                ScrapResult.Ok(bytes.size.toLong())
            }
        } else {
            withContext(Dispatchers.IO) {
                val out = context.contentResolver.openOutputStream(existing.uri, "wt")
                    ?: return@withContext ScrapResult.StorageFailed("no se pudo abrir los metadatos para escribir")
                out.use { it.write(bytes) }
                ScrapResult.Ok(existing.uri)
            }
        }
    }

    // ── Íconos alternativos: icons-alt/<romFileName>/<n>.png ──────────────────────────────────────
    // El ícono que se muestra sigue siendo icons/<romFileName>.png (el de siempre); aquí van las opciones
    // entre las que el usuario puede elegir. Ver IconChooser.

    private fun alternativesDir(romFileName: String, create: Boolean): DocumentFile? {
        val root = if (create) {
            SafUtils.getOrCreateDirectory(systemDir, ICON_ALT_DIR_NAME)
        } else {
            SafUtils.findChild(systemDir, ICON_ALT_DIR_NAME)?.takeIf { it.isDirectory }
        } ?: return null
        return if (create) {
            SafUtils.getOrCreateDirectory(root, romFileName)
        } else {
            SafUtils.findChild(root, romFileName)?.takeIf { it.isDirectory }
        }
    }

    /** Los íconos alternativos guardados de [romFileName], por número. */
    suspend fun listIconAlternatives(romFileName: String): List<IconAlternativeFile> = withContext(Dispatchers.IO) {
        val dir = alternativesDir(romFileName, create = false) ?: return@withContext emptyList()
        dir.listFiles().mapNotNull { file ->
            val name = file.name ?: return@mapNotNull null
            if (!file.isFile || !name.endsWith(".png", ignoreCase = true)) return@mapNotNull null
            val index = name.dropLast(4).toIntOrNull() ?: return@mapNotNull null
            IconAlternativeFile(index, file.uri, file.lastModified())
        }.sortedBy { it.index }
    }

    /** Guarda [png] como `icons-alt/<romFileName>/<index>.png`, reemplazando el que hubiera con ese número. */
    suspend fun writeIconAlternative(romFileName: String, index: Int, png: ByteArray): ScrapResult<Uri> = guarded {
        withContext(Dispatchers.IO) {
            val dir = alternativesDir(romFileName, create = true)
                ?: return@withContext ScrapResult.StorageFailed("no se pudo crear la carpeta $ICON_ALT_DIR_NAME")
            val name = "$index.png"
            val part = dir.createFile(PART_MIME_TYPE, name + PART_SUFFIX)
                ?: return@withContext ScrapResult.StorageFailed("no se pudo crear $name")
            var finished = false
            try {
                val out = context.contentResolver.openOutputStream(part.uri, "w")
                    ?: return@withContext ScrapResult.StorageFailed("no se pudo abrir $name para escribir")
                out.use { it.write(png) }
                // Con lo nuevo ya completo, se retira el anterior de ese número.
                SafUtils.findChild(dir, name)?.let { runCatching { it.delete() } }
                if (!part.renameTo(name)) return@withContext ScrapResult.StorageFailed("no se pudo renombrar $name")
                finished = true
                ScrapResult.Ok(part.uri)
            } finally {
                if (!finished) runCatching { part.delete() }
            }
        }
    }

    /** Borra todo lo guardado de [romFileName] en todas las carpetas. Devuelve cuántos archivos borró. */
    suspend fun deleteGame(romFileName: String): Int = withContext(Dispatchers.IO) {
        var deleted = 0
        for (folder in AssetFolder.entries) {
            val state = state(folder, create = false) ?: continue
            for (ext in folder.extensions) {
                val key = "${romFileName.lowercase()}.$ext"
                val file = state.files[key] ?: continue
                if (runCatching { file.delete() }.getOrDefault(false)) {
                    state.files.remove(key)
                    deleted++
                }
            }
        }
        if (deleted > 0) onChanged()
        // Y sus íconos alternativos (la carpeta entera).
        alternativesDir(romFileName, create = false)?.let { if (runCatching { it.delete() }.getOrDefault(false)) deleted++ }
        deleted
    }

    /** Estado de una carpeta (su lista de archivos); null si no existe y no se pidió crearla. */
    private fun state(folder: AssetFolder, create: Boolean): FolderState? {
        folders[folder]?.let { return it }
        val dir = if (create) {
            SafUtils.getOrCreateDirectory(systemDir, folder.dirName)
        } else {
            SafUtils.findChild(systemDir, folder.dirName)?.takeIf { it.isDirectory }
        } ?: return null

        val files = HashMap<String, DocumentFile>()
        for (file in dir.listFiles()) {
            val name = file.name ?: continue
            if (name.endsWith(PART_SUFFIX, ignoreCase = true)) {
                runCatching { file.delete() } // resto de una escritura que no terminó
            } else if (file.isFile) {
                files[name.lowercase()] = file
            }
        }
        return FolderState(dir, files).also { folders[folder] = it }
    }
}

/**
 * Ejecuta [block] convirtiendo cualquier excepción de almacenamiento (permiso perdido, archivo que
 * desapareció, proveedor SAF que falla) en un [ScrapResult.StorageFailed]. La cancelación pasa de largo.
 */
private suspend inline fun <T> guarded(block: () -> ScrapResult<T>): ScrapResult<T> =
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: SecurityException) {
        ScrapResult.StorageFailed("se perdió el permiso sobre la Carpeta de Usuario", fatal = true)
    } catch (e: Exception) {
        ScrapResult.StorageFailed(ScrapRedactor.redact(e.message ?: e.javaClass.simpleName))
    }

/** Lo guardado de un juego que la interfaz puede mostrar (ver [ScrapStorage.readGameAssets]). */
data class GameAssets(
    val metadata: GameMetadata?,
    val boxFront: Uri?,
    val boxBack: Uri?,
    val boxSpine: Uri?,
    val wheel: Uri?,
    val video: Uri? = null,
) {
    /** Si hay al menos una cara de la caja para armarla en 3D. */
    val hasBox: Boolean get() = boxFront != null || boxBack != null || boxSpine != null

    companion object {
        val EMPTY = GameAssets(null, null, null, null, null)
    }
}
