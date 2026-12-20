package com.ginny.frontend.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.ginny.frontend.data.model.SystemCatalog
import com.ginny.frontend.data.model.SystemId
import com.ginny.frontend.util.SafUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

private const val ASSETS_DIR_NAME = "Assets"
private const val ICONS_DIR_NAME = "icons"
private const val SYSTEM_LOGO_FILE_NAME = "system.png"
private const val PROJECT_LOGOS_ASSET_DIR = "system-logos"
private const val INTERFACE_DIR_NAME = "Interface"
private const val BACKGROUND_MUSIC_DIR_NAME = "Background Music"
private const val BIOS_DIR_NAME = "BIOS"
private const val BIOS_README_NAME = "LEEME.txt"
private const val MAX_README_BYTES = 64 * 1024L

/**
 * Huellas (SHA-256, 16 primeros dígitos hex del texto sin saltos de línea de Windows y recortado) de las versiones
 * anteriores del instructivo. Si el `LEEME.txt` de la carpeta es exactamente una de ellas, el usuario no lo editó y se
 * reemplaza por la versión actual; si es otra cosa, no se toca. **Al cambiar [BIOS_README], agrega aquí la huella de la
 * versión que se reemplaza** (se calcula con [readmeHash]).
 */
private val OLD_README_HASHES = setOf(
    "39f654ca5f4ac4cb", // solo PC Engine CD
    "4996c4ab9f329b59", // + arcade
    "efbfff1429331c14", // + PlayStation
)

private fun readmeHash(text: String): String {
    val normalized = text.replace("\r\n", "\n").trim()
    return java.security.MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }.take(16)
}

/** Instructivo que se deja en `BIOS/`. Al sumar un sistema con BIOS (ver `InternalCores.cdBios`), agrégalo aquí. */
private val BIOS_README = """
CARPETA BIOS
============

Aquí van los archivos de BIOS que necesitan algunos sistemas del emulador integrado de Ginny.
Ginny no los incluye ni los descarga: usa los de tu propia consola.

Los nombres deben coincidir exactamente (en minúsculas), tal como aparecen abajo.
Al abrir un juego, Ginny copia lo que haya en esta carpeta a la carpeta de sistema del emulador.


PC ENGINE CD / TURBOGRAFX-CD   (core Beetle PCE Fast)
------------------------------------------------------
  syscard3.pce     Super System Card 3.0 (la más común; sirve para casi todos los juegos de CD)
  syscard3u.pce    Super System Card 3.0 (versión de EE. UU.)
  syscard2.pce     System Card 2.0
  syscard2u.pce    System Card 2.0 (versión de EE. UU.)
  syscard1.pce     System Card 1.0

Con una sola basta, normalmente syscard3.pce.
Sin ella, los juegos de CD (.cue, .chd) no abren. Los cartuchos (.pce) no necesitan BIOS.

Los juegos de CD, además, piden dar a Ginny el permiso «Acceso a todos los archivos»
(Ginny te lleva a los ajustes de Android la primera vez que abres uno).


PLAYSTATION   (core PCSX ReARMed)
---------------------------------
La BIOS es OPCIONAL: sin ella Ginny emula la BIOS y casi todos los juegos funcionan, pero con una BIOS real
mejora la compatibilidad (y se ve el arranque de la consola). Nombres reconocidos:
  scph5501.bin     Norteamérica (la más usada)
  scph5500.bin     Japón
  scph5502.bin     Europa
  scph7001.bin     Norteamérica (versión 4.1)
  scph1001.bin     Norteamérica (versión 2.0)
  scph101.bin      PS one
  psxonpsp660.bin  BIOS de PSP para PS1 (alternativa)
Los juegos (.cue+.bin, .chd, .iso, .pbp, .m3u) van en tu carpeta de ROMs. Para los de varios discos, usa un .m3u.
Piden el permiso «Acceso a todos los archivos».


NEO GEO, FINALBURN NEO Y MAME (arcade)
--------------------------------------
Aquí NO va nada: la BIOS (neogeo.zip) y los romsets padre se dejan en la misma carpeta de ROMs que los juegos.
Ginny lee los juegos directamente de su carpeta, así que los encuentra ahí. Los juegos de cada sistema deben
corresponder a la versión del romset del core (FinalBurn Neo actual; MAME 2010, romset ~0.139).
También piden el permiso «Acceso a todos los archivos».


DREAMCAST, NAOMI Y ATOMISWAVE   (core Flycast)
----------------------------------------------
Dreamcast: la BIOS es OPCIONAL (sin ella Ginny emula la BIOS). Si la tienes, nombres reconocidos:
  dc_boot.bin      BIOS de Dreamcast
  dc_flash.bin     Memoria flash de Dreamcast
Naomi y Atomiswave SÍ necesitan su BIOS, como archivo .zip (sin descomprimir):
  naomi.zip        BIOS de Naomi
  awbios.zip       BIOS de Atomiswave
Los juegos (.gdi, .cdi, .chd en Dreamcast; .zip en Naomi y Atomiswave) van en tu carpeta de ROMs y deben coincidir con
la versión del core. Piden el permiso «Acceso a todos los archivos».

Esta carpeta y este archivo los crea Ginny. Puedes editarlo: no se vuelve a sobrescribir.
""".trimIndent()

/**
 * Creates the `Assets/<system>/{icons/, system.png}` and `Interface/Background Music/` structure
 * inside the user-chosen "Carpeta de Usuario" the first time it's selected (or fills in whatever
 * is missing on re-selection), without ever touching an existing `icons/` folder or any custom
 * music the user already dropped in.
 *
 * Default `system.png` logos are sourced from `app/src/main/assets/system-logos/<folder>.png` when
 * present in the project (drop real artwork there and rebuild); otherwise a simple generated
 * placeholder tile is written so the app is never left without a logo.
 */
class StorageBootstrapper(private val context: Context) {

    suspend fun ensureUserFolderStructure(userTreeUri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val root = SafUtils.treeDocument(context, userTreeUri)
                ?: throw IOException("No se pudo abrir la carpeta de Usuario seleccionada")
            val assetsDir = SafUtils.getOrCreateDirectory(root, ASSETS_DIR_NAME)
                ?: throw IOException("No se pudo crear la carpeta Assets")

            for (system in SystemCatalog.all) {
                val systemDir = SafUtils.getOrCreateDirectory(assetsDir, system.id.folderName) ?: continue
                SafUtils.getOrCreateDirectory(systemDir, ICONS_DIR_NAME)
                if (SafUtils.findChildFileIgnoreCase(systemDir, SYSTEM_LOGO_FILE_NAME) == null) {
                    writeDefaultLogo(systemDir, system.id)
                }
            }

            val interfaceDir = SafUtils.getOrCreateDirectory(root, INTERFACE_DIR_NAME)
                ?: throw IOException("No se pudo crear la carpeta Interface")
            SafUtils.getOrCreateDirectory(interfaceDir, BACKGROUND_MUSIC_DIR_NAME)
            ensureBiosFolder(root)
            Unit
        }
    }

    /**
     * Crea `BIOS/` con su `LEEME.txt` si faltan, sin tocar nada de lo que el usuario ya haya puesto o editado. También se
     * llama al abrir la app, para que las Carpetas de Usuario que ya existían reciban la carpeta.
     */
    suspend fun ensureBiosFolder(userTreeUri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val root = SafUtils.treeDocument(context, userTreeUri) ?: throw IOException("No se pudo abrir la carpeta de Usuario")
            ensureBiosFolder(root)
        }
    }

    private fun ensureBiosFolder(root: DocumentFile) {
        val biosDir = SafUtils.getOrCreateDirectory(root, BIOS_DIR_NAME) ?: return
        val existing = SafUtils.findChildFileIgnoreCase(biosDir, BIOS_README_NAME)
        if (existing != null) {
            refreshReadmeIfOutdated(existing)
            return
        }
        val file = biosDir.createFile("text/plain", BIOS_README_NAME) ?: return
        context.contentResolver.openOutputStream(file.uri)?.use { it.write(BIOS_README.toByteArray(Charsets.UTF_8)) }
    }

    /** Pone la versión actual del instructivo si el que hay es una versión anterior sin editar. */
    private fun refreshReadmeIfOutdated(file: DocumentFile) {
        runCatching {
            if (file.length() > MAX_README_BYTES) return
            val text = context.contentResolver.openInputStream(file.uri)?.use { String(it.readBytes(), Charsets.UTF_8) } ?: return
            if (readmeHash(text) !in OLD_README_HASHES) return
            // "wt" trunca: la versión nueva es más larga, pero así no queda cola vieja si algún día es más corta.
            context.contentResolver.openOutputStream(file.uri, "wt")?.use { it.write(BIOS_README.toByteArray(Charsets.UTF_8)) }
        }
    }

    private fun writeDefaultLogo(systemDir: DocumentFile, systemId: SystemId) {
        val bytes = readBundledLogo(systemId) ?: renderPlaceholderLogo(systemId)
        val file = systemDir.createFile("image/png", SYSTEM_LOGO_FILE_NAME) ?: return
        context.contentResolver.openOutputStream(file.uri)?.use { out ->
            out.write(bytes)
        }
    }

    private fun readBundledLogo(systemId: SystemId): ByteArray? = runCatching {
        context.assets.open("$PROJECT_LOGOS_ASSET_DIR/${systemId.folderName}.png").use { it.readBytes() }
    }.getOrNull()

    private fun renderPlaceholderLogo(systemId: SystemId): ByteArray {
        val size = 256
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val hue = (systemId.ordinal * 47) % 360
        val background = Color.HSVToColor(floatArrayOf(hue.toFloat(), 0.45f, 0.92f))
        val foreground = Color.HSVToColor(floatArrayOf(hue.toFloat(), 0.55f, 0.55f))

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = background }
        canvas.drawRoundRect(RectF(0f, 0f, size.toFloat(), size.toFloat()), 48f, 48f, bgPaint)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = foreground
            textAlign = Paint.Align.CENTER
            textSize = size * 0.34f
            isFakeBoldText = true
        }
        val label = systemId.folderName.take(4).uppercase()
        val textY = size / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(label, size / 2f, textY, textPaint)

        val stream = java.io.ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
        bitmap.recycle()
        return stream.toByteArray()
    }
}
