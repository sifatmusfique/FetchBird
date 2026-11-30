package org.fetchbird.android.storage.saf

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

sealed interface SafCommitResult {
    data class Success(val bytesCommitted: Long) : SafCommitResult
    data object Cancelled : SafCommitResult
    data class PermissionRevoked(val uri: String) : SafCommitResult
    data class SourceMissing(val path: String) : SafCommitResult
    data class SizeMismatch(val expected: Long, val actual: Long) : SafCommitResult
    data class IoError(val message: String, val cause: Throwable? = null) : SafCommitResult
}

object SafCommitAdapter {
    private const val BUFFER_SIZE = 512 * 1024

    fun commitStagedFile(
        context: Context,
        stagingFile: File,
        targetUri: Uri?,
        expectedSize: Long,
        onProgress: ((bytesWritten: Long, totalBytes: Long) -> Unit)? = null,
        cancellationSignal: AtomicBoolean? = null
    ): SafCommitResult {
        if (!stagingFile.exists() || !stagingFile.canRead()) {
            return SafCommitResult.SourceMissing(stagingFile.absolutePath)
        }
        val actualSize = stagingFile.length()
        if (expectedSize > 0 && actualSize != expectedSize) {
            return SafCommitResult.SizeMismatch(expected = expectedSize, actual = actualSize)
        }
        if (targetUri == null) {
            return SafCommitResult.IoError("Target URI is null")
        }

        var pfd: ParcelFileDescriptor? = null
        var inputStream: FileInputStream? = null
        var outputStream: FileOutputStream? = null
        var bytesWritten = 0L

        return try {
            pfd = try {
                context.contentResolver.openFileDescriptor(targetUri, "w")
            } catch (_: SecurityException) {
                return SafCommitResult.PermissionRevoked(targetUri.toString())
            }

            val outStream = if (pfd != null) {
                FileOutputStream(pfd.fileDescriptor)
            } else {
                context.contentResolver.openOutputStream(targetUri, "w")
                    ?: return SafCommitResult.IoError("Failed to open output stream for $targetUri")
            }
            outputStream = if (outStream is FileOutputStream) outStream else null
            inputStream = FileInputStream(stagingFile)
            val buffer = ByteArray(BUFFER_SIZE)

            while (true) {
                if (cancellationSignal?.get() == true) {
                    SafManager.deleteDocument(context, targetUri)
                    return SafCommitResult.Cancelled
                }
                val read = inputStream.read(buffer)
                if (read == -1) break
                outStream.write(buffer, 0, read)
                bytesWritten += read
                onProgress?.invoke(bytesWritten, actualSize)
            }

            outStream.flush()
            try {
                pfd?.fileDescriptor?.sync()
            } catch (_: Exception) {}

            if (expectedSize > 0 && bytesWritten != expectedSize) {
                SafManager.deleteDocument(context, targetUri)
                SafCommitResult.SizeMismatch(expected = expectedSize, actual = bytesWritten)
            } else {
                SafCommitResult.Success(bytesWritten)
            }
        } catch (_: SecurityException) {
            SafCommitResult.PermissionRevoked(targetUri.toString())
        } catch (e: IOException) {
            SafManager.deleteDocument(context, targetUri)
            SafCommitResult.IoError("I/O error during SAF commit: ${e.message}", e)
        } finally {
            try { inputStream?.close() } catch (_: Exception) {}
            try { outputStream?.close() } catch (_: Exception) {}
            try { pfd?.close() } catch (_: Exception) {}
        }
    }
}
