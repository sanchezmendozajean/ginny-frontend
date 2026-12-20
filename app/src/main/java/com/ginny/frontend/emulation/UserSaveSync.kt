package com.ginny.frontend.emulation

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import com.ginny.frontend.data.SettingsRepository
import com.ginny.frontend.data.model.SystemId
import com.ginny.frontend.util.SafUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Espejo de las partidas del emulador integrado en la Carpeta de Usuario, para que viajen con ella (Syncthing, copias).
 *
 * ```
 * <Carpeta de Usuario>/Saves/<sistema>/<juego>.srm
 * <Carpeta de Usuario>/States/<sistema>/<juego>/<partida>.state | .png | .json
 * ```
 *
 * La copia de trabajo sigue siendo la local (`getExternalFilesDir`): el core y [SaveStateRepository] necesitan archivos
 * reales y rápidos, y el juego sigue funcionando si la Carpeta de Usuario no está elegida o no se puede abrir. Esta clase
 * solo sincroniza:
 *  - [pull], al abrir un juego: copia a local lo que en la Carpeta de Usuario sea más nuevo (o falte en local).
 *  - [pushSram] / [pushStateSlot], tras guardar: copia a la Carpeta de Usuario, en segundo plano y en orden.
 *
 * Todo es "mejor esfuerzo": un fallo se anota en el log y nunca detiene el juego.
 */
class UserSaveSync(
    private val context: Context,
    private val settings: SettingsRepository,
) {
    /** Trae de la Carpeta de Usuario las partidas de este juego que sean más nuevas que las locales. Bloquea. */
    suspend fun pull(system: SystemId, gameBase: String, localSaves: File, localStates: File) = withContext(Dispatchers.IO) {
        runCatching {
            val root = root() ?: return@runCatching
            findDir(root, SAVES_DIR, system.folderName)
                ?.let { SafUtils.findChild(it, "$gameBase$SRAM_EXT") }
                ?.takeIf { it.isFile }
                ?.let { pullFile(it, File(localSaves, "$gameBase$SRAM_EXT")) }
            findDir(root, STATES_DIR, system.folderName, gameBase)
                ?.listFiles()
                ?.filter { it.isFile && !it.name.orEmpty().endsWith(".tmp") }
                ?.forEach { doc -> doc.name?.let { pullFile(doc, File(localStates, it)) } }
        }.onFailure { Log.w(TAG, "No se pudieron traer las partidas de la Carpeta de Usuario", it) }
    }

    /**
     * Sube a la Carpeta de Usuario lo local que falte allá o sea más nuevo (partidas hechas antes del espejo, o con la
     * carpeta no disponible en su momento). Se llama justo después de [pull], que ya trajo lo que era más nuevo en la
     * carpeta, así que los dos sentidos no se pisan. En segundo plano.
     */
    fun pushNewer(system: SystemId, gameBase: String, localSaves: File, localStates: File) {
        enqueue { root ->
            val saves = listOf(SAVES_DIR, system.folderName)
            val states = listOf(STATES_DIR, system.folderName, gameBase)
            val sram = File(localSaves, "$gameBase$SRAM_EXT")
            if (sram.isFile) pushIfNewer(root, saves, sram)
            // El .state el último, como al guardar: una partida solo cuenta si están el .state y el .json.
            localStates.listFiles()
                ?.filter { it.isFile && !it.name.endsWith(".tmp") }
                ?.sortedBy { it.name.endsWith(".state") }
                ?.forEach { pushIfNewer(root, states, it) }
        }
    }

    private fun pushIfNewer(root: DocumentFile, sub: List<String>, local: File) {
        val remote = findDir(root, *sub.toTypedArray())?.let { SafUtils.findChild(it, local.name) }?.takeIf { it.isFile }
        val needs = remote == null || (remote.lastModified() > 0 && local.lastModified() > remote.lastModified() + TOLERANCE_MS)
        if (needs) pushFile(root, sub, local)
    }

    /**
     * Copia a [localBios] lo que haya en `BIOS/` de la Carpeta de Usuario y falte o sea más nuevo en local. Los juegos de CD
     * necesitan su BIOS (p. ej. `syscard3.pce`) en el directorio de sistema del core. Bloquea.
     */
    suspend fun pullBios(localBios: File) = withContext(Dispatchers.IO) {
        runCatching {
            val dir = findDir(root() ?: return@runCatching, BIOS_DIR) ?: return@runCatching
            dir.listFiles().filter { it.isFile }.forEach { doc -> doc.name?.let { pullFile(doc, File(localBios, it)) } }
        }.onFailure { Log.w(TAG, "No se pudo traer la BIOS de la Carpeta de Usuario", it) }
    }

    /** Copia la SRAM local `<juego>.srm` a `Saves/<sistema>/` de la Carpeta de Usuario. */
    fun pushSram(system: SystemId, file: File) {
        enqueue { root -> pushFile(root, listOf(SAVES_DIR, system.folderName), file) }
    }

    /**
     * Copia a `States/<sistema>/<juego>/` los tres archivos de una partida. El `.state` va el último, igual que al escribir en
     * local, y si falta la miniatura local se borra la remota para que no quede la de un guardado anterior.
     */
    fun pushStateSlot(system: SystemId, gameBase: String, localDir: File, slotId: String) {
        enqueue { root ->
            val sub = listOf(STATES_DIR, system.folderName, gameBase)
            for (ext in listOf(".png", ".json", ".state")) {
                val local = File(localDir, slotId + ext)
                if (local.isFile) pushFile(root, sub, local)
                else findDir(root, *sub.toTypedArray())?.let { dir -> SafUtils.findChild(dir, local.name)?.delete() }
            }
        }
    }

    /** Borra de `States/<sistema>/<juego>/` los archivos de una partida (la más antigua, al pasarse del máximo). */
    fun deleteStateSlot(system: SystemId, gameBase: String, slotId: String) {
        enqueue { root ->
            val dir = findDir(root, STATES_DIR, system.folderName, gameBase) ?: return@enqueue
            for (ext in listOf(".state", ".json", ".png")) SafUtils.findChild(dir, slotId + ext)?.delete()
        }
    }

    /** Espera a que terminen las copias ya encoladas (el proceso de la emulación se cierra después de esto). */
    suspend fun flush() {
        val done = kotlinx.coroutines.CompletableDeferred<Unit>()
        scope.launch { done.complete(Unit) }
        done.await()
    }

    private fun enqueue(block: (DocumentFile) -> Unit) {
        scope.launch {
            runCatching {
                val root = root() ?: return@runCatching
                block(root)
            }.onFailure { Log.w(TAG, "No se pudo copiar a la Carpeta de Usuario", it) }
        }
    }

    private suspend fun root(): DocumentFile? {
        val uri = settings.userFolderUri.first()?.let(Uri::parse) ?: return null
        return SafUtils.treeDocument(context, uri)?.takeIf { it.canWrite() }
    }

    private fun findDir(root: DocumentFile, vararg names: String): DocumentFile? {
        var dir = root
        for (name in names) dir = SafUtils.findChild(dir, name)?.takeIf { it.isDirectory } ?: return null
        return dir
    }

    private fun pullFile(doc: DocumentFile, local: File) {
        val remoteTime = doc.lastModified()
        val needs = !local.isFile || (remoteTime > 0 && remoteTime > local.lastModified() + TOLERANCE_MS)
        if (!needs) return
        local.parentFile?.mkdirs()
        val tmp = File(local.parentFile, local.name + ".tmp")
        context.contentResolver.openInputStream(doc.uri)?.use { input -> tmp.outputStream().use { input.copyTo(it) } } ?: return
        if (!tmp.renameTo(local)) { local.delete(); tmp.renameTo(local) }
        if (remoteTime > 0) local.setLastModified(remoteTime)
    }

    private fun pushFile(root: DocumentFile, sub: List<String>, local: File) {
        var dir = root
        for (name in sub) dir = SafUtils.getOrCreateDirectory(dir, name) ?: return
        val target = SafUtils.findChild(dir, local.name)?.takeIf { it.isFile } ?: dir.createFile(MIME, local.name) ?: return
        // "wt" trunca: sin eso, un archivo nuevo más corto que el anterior quedaría con cola vieja.
        context.contentResolver.openOutputStream(target.uri, "wt")?.use { out -> local.inputStream().use { it.copyTo(out) } } ?: return
        // La copia local toma la hora de la remota, para que el próximo pull no crea que la remota es más nueva.
        target.lastModified().takeIf { it > 0 }?.let { local.setLastModified(it) }
    }

    companion object {
        private const val TAG = "UserSaveSync"
        private const val SAVES_DIR = "Saves"
        private const val STATES_DIR = "States"
        private const val BIOS_DIR = "BIOS"
        private const val SRAM_EXT = ".srm"
        private const val TOLERANCE_MS = 2_000L
        // Como en ScrapStorage: otra mime haría que el proveedor SAF añada su extensión al nombre.
        private const val MIME = "application/octet-stream"

        /** Un solo hilo y a nivel de proceso: las copias salen en orden y terminan aunque se cierre la Activity. */
        @OptIn(ExperimentalCoroutinesApi::class)
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    }
}
