package org.fetchbird.android.storage.saf

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.documentfile.provider.DocumentFile
import java.io.File

object SafManager {

    const val DEFAULT_PUBLIC_FOLDER_NAME = "FetchBird"
    const val DEFAULT_PUBLIC_DISPLAY_PATH = "/storage/emulated/0/Download/FetchBird"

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
        if (uri.authority == MediaStore.AUTHORITY) {
            return try {
                context.contentResolver.delete(uri, null, null) > 0
            } catch (_: Exception) {
                false
            }
        }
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
        if (uri == null) return DEFAULT_PUBLIC_DISPLAY_PATH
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

    fun ensurePublicFetchBirdDirectory(context: Context): Boolean {
        val publicDir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            DEFAULT_PUBLIC_FOLDER_NAME
        )
        if ((publicDir.exists() && publicDir.isDirectory) || publicDir.mkdirs()) {
            return true
        }
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, ".fetchbird_folder_init")
            put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
            put(
                MediaStore.Downloads.RELATIVE_PATH,
                "${Environment.DIRECTORY_DOWNLOADS}/$DEFAULT_PUBLIC_FOLDER_NAME"
            )
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val tempUri = runCatching {
            resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        }.getOrNull() ?: return false
        return try {
            resolver.openOutputStream(tempUri)?.close()
            true
        } catch (_: Exception) {
            false
        } finally {
            runCatching { resolver.delete(tempUri, null, null) }
        }
    }

    fun resolveMimeType(displayName: String, declaredMime: String?): String {
        val cleaned = declaredMime?.substringBefore(';')?.trim()?.lowercase()
        if (!cleaned.isNullOrBlank() && cleaned != "application/octet-stream") {
            return cleaned
        }
        val ext = displayName.substringAfterLast('.', "").lowercase()
        if (ext.isNotBlank()) {
            val fromMap = runCatching {
                MimeTypeMap.getSingleton()?.getMimeTypeFromExtension(ext)
            }.getOrNull()?.takeIf { it.isNotBlank() }
            if (fromMap != null) return fromMap
            when (ext) {
                "mp4" -> return "video/mp4"
                "mkv" -> return "video/x-matroska"
                "webm" -> return "video/webm"
                "mp3" -> return "audio/mpeg"
                "m4a" -> return "audio/mp4"
                "apk" -> return "application/vnd.android.package-archive"
                "zip" -> return "application/zip"
                "pdf" -> return "application/pdf"
            }
        }
        return "application/octet-stream"
    }

    fun createPublicDownloadEntry(
        context: Context,
        displayName: String,
        mimeType: String = "application/octet-stream"
    ): Uri? {
        return runCatching {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(
                    MediaStore.Downloads.RELATIVE_PATH,
                    "${Environment.DIRECTORY_DOWNLOADS}/$DEFAULT_PUBLIC_FOLDER_NAME"
                )
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        }.getOrNull()
    }

    fun finalizePublicDownloadEntry(context: Context, uri: Uri): String? {
        val resolver = context.contentResolver
        runCatching {
            val updateValues = ContentValues().apply {
                put(MediaStore.Downloads.IS_PENDING, 0)
            }
            resolver.update(uri, updateValues, null, null)
        }
        return runCatching {
            resolver.query(
                uri,
                arrayOf(MediaStore.Downloads.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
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
