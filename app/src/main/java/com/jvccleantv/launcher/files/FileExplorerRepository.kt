package com.jvccleantv.launcher.files

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.jvccleantv.launcher.storage.FileFormatters
import com.jvccleantv.launcher.storage.FileItem
import com.jvccleantv.launcher.storage.FileSortOrder
import com.jvccleantv.launcher.storage.PathSafetyGuard
import java.io.File

/**
 * Repositorio de acceso a archivos para el Explorador de JVC Clean TV.
 * Soporta carpetas del almacenamiento compartido/USB (con PathSafetyGuard) y árboles SAF
 * usando una sola consulta de ContentResolver por directorio para máximo rendimiento en ARMv7.
 */
class FileExplorerRepository(private val context: Context) {

    data class FolderNode(
        val displayTitle: String,
        val breadcrumb: String,
        val directory: File? = null,
        val treeUri: Uri? = null,
        val documentId: String? = null
    ) {
        val isSaf: Boolean get() = treeUri != null && documentId != null
    }

    fun listFolder(node: FolderNode, sortOrder: FileSortOrder): List<FileItem> {
        val raw = if (node.isSaf) {
            listSafChildren(node.treeUri!!, node.documentId!!)
        } else {
            val dir = node.directory
            if (dir != null && PathSafetyGuard.isSafeUserDirectory(dir)) {
                listFileChildren(dir)
            } else {
                emptyList()
            }
        }
        return sortItems(raw, sortOrder)
    }

    fun sortItems(items: List<FileItem>, sortOrder: FileSortOrder): List<FileItem> {
        val comparator = when (sortOrder) {
            FileSortOrder.NAME_ASC -> compareBy<FileItem>({ !it.isDirectory })
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            FileSortOrder.SIZE_DESC -> compareBy<FileItem>({ !it.isDirectory })
                .thenByDescending { it.sizeBytes }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            FileSortOrder.DATE_DESC -> compareBy<FileItem>({ !it.isDirectory })
                .thenByDescending { it.lastModifiedMs }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        }
        return items.sortedWith(comparator)
    }

    fun createSubfolder(parent: FolderNode, folderName: String): Boolean {
        val cleanName = folderName.trim()
        if (!PathSafetyGuard.isValidFolderName(cleanName)) return false

        return if (parent.isSaf) {
            try {
                val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(
                    parent.treeUri!!,
                    parent.documentId!!
                )
                val created = DocumentsContract.createDocument(
                    context.contentResolver,
                    parentDocUri,
                    DocumentsContract.Document.MIME_TYPE_DIR,
                    cleanName
                )
                created != null
            } catch (_: Exception) {
                false
            }
        } else {
            val parentDir = parent.directory ?: return false
            if (!PathSafetyGuard.isSafeUserDirectory(parentDir)) return false
            val target = File(parentDir, cleanName)
            if (!PathSafetyGuard.isSafeUserDirectory(target)) return false
            if (target.exists()) return false
            try {
                target.mkdir()
            } catch (_: SecurityException) {
                false
            }
        }
    }

    fun deleteItem(item: FileItem): Boolean {
        return if (item.documentUri != null) {
            try {
                DocumentsContract.deleteDocument(context.contentResolver, item.documentUri)
            } catch (_: Exception) {
                false
            }
        } else {
            val target = item.file ?: return false
            if (!PathSafetyGuard.isSafeUserDirectory(target)) return false
            deleteFileRecursively(target)
        }
    }

    private fun listFileChildren(dir: File): List<FileItem> {
        val children = try {
            dir.listFiles()
        } catch (_: SecurityException) {
            null
        } ?: return emptyList()

        val result = ArrayList<FileItem>(children.size)
        for (child in children) {
            if (!PathSafetyGuard.isSafeUserDirectory(child)) continue
            val isDir = child.isDirectory
            val name = child.name
            val ext = if (isDir) "" else FileFormatters.extractExtension(name)
            val size = if (isDir) 0L else child.length().coerceAtLeast(0L)
            result.add(
                FileItem(
                    id = child.absolutePath,
                    name = name,
                    isDirectory = isDir,
                    extension = ext,
                    sizeBytes = size,
                    lastModifiedMs = child.lastModified(),
                    mimeType = FileFormatters.guessMimeType(name, isDir),
                    file = child,
                    canWrite = child.canWrite()
                )
            )
        }
        return result
    }

    private fun listSafChildren(treeUri: Uri, parentDocumentId: String): List<FileItem> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocumentId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_FLAGS
        )

        val result = mutableListOf<FileItem>()
        try {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                val flagsIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_FLAGS)

                while (cursor.moveToNext()) {
                    val docId = if (idIdx >= 0) cursor.getString(idIdx) else continue
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx) ?: docId else docId
                    val mime = if (mimeIdx >= 0) {
                        cursor.getString(mimeIdx) ?: "application/octet-stream"
                    } else {
                        "application/octet-stream"
                    }
                    val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                    val size = if (!isDir && sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        cursor.getLong(sizeIdx).coerceAtLeast(0L)
                    } else {
                        0L
                    }
                    val lastMod = if (modIdx >= 0 && !cursor.isNull(modIdx)) {
                        cursor.getLong(modIdx)
                    } else {
                        0L
                    }
                    val flags = if (flagsIdx >= 0 && !cursor.isNull(flagsIdx)) {
                        cursor.getInt(flagsIdx)
                    } else {
                        0
                    }
                    val canDelete = (flags and DocumentsContract.Document.FLAG_SUPPORTS_DELETE) != 0
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    val ext = if (isDir) "" else FileFormatters.extractExtension(name)

                    result.add(
                        FileItem(
                            id = docUri.toString(),
                            name = name,
                            isDirectory = isDir,
                            extension = ext,
                            sizeBytes = size,
                            lastModifiedMs = lastMod,
                            mimeType = if (mime == "application/octet-stream" && !isDir) {
                                FileFormatters.guessMimeType(name, false)
                            } else {
                                mime
                            },
                            documentUri = docUri,
                            documentId = docId,
                            parentTreeUri = treeUri,
                            canWrite = canDelete
                        )
                    )
                }
            }
        } catch (_: Exception) {
            return emptyList()
        }
        return result
    }

    private fun deleteFileRecursively(file: File): Boolean {
        if (!PathSafetyGuard.isSafeUserDirectory(file)) return false
        if (file.isDirectory) {
            val children = file.listFiles()
            if (children != null) {
                for (child in children) {
                    if (!deleteFileRecursively(child)) return false
                }
            }
        }
        return try {
            file.delete()
        } catch (_: SecurityException) {
            false
        }
    }
}
