package org.fetchbird.android.storage.saf

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile

object SafManager {

    fun persistUriPermission(context: Context, uri: Uri): Boolean {
        val takeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        return try {
            context.contentResolver.takePersistableUriPermission(uri, takeFlags)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    fun isPermissionGranted(context: Context, uri: Uri): Boolean {
        return try {
            context.contentResolver.persistedUriPermissions.any { permission ->
                permission.uri == uri && permission.isWritePermission
            }
        } catch (_: Exception) {
            false
        }
    }

    fun findExistingFile(context: Context, treeUri: Uri, displayName: String): DocumentFile? {
        return try {
            val root = DocumentFile.fromTreeUri(context, treeUri) ?: return null
            root.findFile(displayName)
        } catch (_: Exception) {
            null
        }
    }

    fun listExistingNames(context: Context, treeUri: Uri): Set<String> {
        return try {
            val root = DocumentFile.fromTreeUri(context, treeUri) ?: return emptySet()
            root.listFiles().mapNotNull { it.name }.toSet()
        } catch (_: Exception) {
            emptySet()
        }
    }

    fun createTargetFile(
        context: Context,
        treeUri: Uri,
        displayName: String,
        mimeType: String = "application/octet-stream"
    ): Uri? {
        return try {
            val root = DocumentFile.fromTreeUri(context, treeUri) ?: return null
            root.createFile(mimeType, displayName)?.uri
        } catch (_: Exception) {
            null
        }
    }

    fun deleteDocument(context: Context, uri: Uri): Boolean {
        return try {
            val doc = DocumentFile.fromSingleUri(context, uri)
            doc?.delete() ?: false
        } catch (_: Exception) {
            try {
                DocumentsContract.deleteDocument(context.contentResolver, uri)
            } catch (_: Exception) {
                false
            }
        }
    }

    fun getDocumentSize(context: Context, uri: Uri): Long {
        return try {
            DocumentFile.fromSingleUri(context, uri)?.length() ?: -1L
        } catch (_: Exception) {
            -1L
        }
    }

    fun describeTreeUri(uri: Uri?): String {
        if (uri == null) return "/storage/emulated/0/Download/Fetchbird"
        val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
        if (!docId.isNullOrBlank()) {
            return if (docId.startsWith("primary:")) {
                "/storage/emulated/0/${docId.removePrefix("primary:")}"
            } else {
                "SAF://$docId"
            }
        }
        return uri.toString()
    }

    fun getStorageStats(context: Context): Pair<Long, Long> {
        return try {
            val path = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
            val stat = StatFs(path.absolutePath)
            val total = stat.totalBytes
            val free = stat.availableBytes
            free to total
        } catch (_: Exception) {
            10L * 1024 * 1024 * 1024 to 64L * 1024 * 1024 * 1024
        }
    }
}
