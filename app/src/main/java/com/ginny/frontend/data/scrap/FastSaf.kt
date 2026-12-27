package com.ginny.frontend.data.scrap

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document

/**
 * Listado rápido de una carpeta SAF: **una sola consulta** por carpeta (id, nombre y tipo de todos sus hijos).
 * `DocumentFile.listFiles()` devuelve solo las URIs, y luego cada `name` o `isFile` es otra consulta al proveedor: con miles
 * de archivos en una carpeta de cajas eso son miles de llamadas por cada vez que se lee.
 */
internal object FastSaf {
    class Child(val name: String, val uri: Uri, val isDirectory: Boolean)

    /** Los hijos de la carpeta [dir] (una URI de documento dentro de un árbol), o una lista vacía si no se pudo leer. */
    fun listChildren(context: Context, dir: Uri): List<Child> = try {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(dir, DocumentsContract.getDocumentId(dir))
        val out = ArrayList<Child>()
        context.contentResolver.query(
            childrenUri,
            arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE),
            null, null, null,
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val name = cursor.getString(1) ?: continue
                out += Child(
                    name = name,
                    uri = DocumentsContract.buildDocumentUriUsingTree(dir, cursor.getString(0)),
                    isDirectory = cursor.getString(2) == Document.MIME_TYPE_DIR,
                )
            }
        }
        out
    } catch (e: Exception) {
        emptyList()
    }

    /** La carpeta hija llamada [name] (sin distinguir mayúsculas) de [dir], o null. */
    fun findDirectory(context: Context, dir: Uri, name: String): Uri? =
        listChildren(context, dir).firstOrNull { it.isDirectory && it.name.equals(name, ignoreCase = true) }?.uri
}
