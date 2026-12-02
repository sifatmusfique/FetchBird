package org.fetchbird.android.storage

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.fetchbird.android.domain.util.FormatUtils
import org.fetchbird.android.storage.saf.SafManager
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.util.Locale
import java.util.zip.ZipInputStream

data class ArchiveEntryInfo(
    val name: String,
    val sizeBytes: Long,
    val compressedBytes: Long,
    val isDirectory: Boolean
)

data class ArchiveExtractResult(
    val extractedCount: Int,
    val totalBytes: Long,
    val targetFolderLabel: String
)

object ArchiveInspector {

    private const val MAX_LISTED_ENTRIES = 2000

    fun isInspectableArchive(filename: String?): Boolean {
        val lower = filename?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return lower.endsWith(".zip") || lower.endsWith(".apk") || lower.endsWith(".jar")
    }

    fun resolveSafeExtractPath(destDir: File, entryName: String): File? {
        val raw = entryName.trim()
        if (raw.isEmpty() || raw.startsWith("/") || raw.startsWith("\\") || raw.contains(':')) {
            return null
        }
        val normalized = raw.replace('\\', '/')
        val segments = normalized.split('/')
        if (segments.any { it == ".." }) {
            return null
        }
        val rootCanonical = destDir.canonicalFile
        val candidate = File(rootCanonical, normalized).canonicalFile
        val rootPath = rootCanonical.path
        val prefix = if (rootPath.endsWith(File.separator)) rootPath else "$rootPath${File.separator}"
        return if (candidate.path.startsWith(prefix)) candidate else null
    }

    suspend fun inspectZip(context: Context, uriString: String?): Result<List<ArchiveEntryInfo>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val stream = openInputStream(context, uriString)
                    ?: throw IllegalStateException("Archive file is unavailable or moved")
                val entries = ArrayList<ArchiveEntryInfo>()
                stream.use { raw ->
                    ZipInputStream(BufferedInputStream(raw)).use { zis ->
                        while (entries.size < MAX_LISTED_ENTRIES) {
                            val entry = zis.nextEntry ?: break
                            entries.add(
                                ArchiveEntryInfo(
                                    name = entry.name,
                                    sizeBytes = entry.size.coerceAtLeast(0L),
                                    compressedBytes = entry.compressedSize.coerceAtLeast(0L),
                                    isDirectory = entry.isDirectory
                                )
                            )
                            zis.closeEntry()
                        }
                    }
                }
                entries
            }
        }

    suspend fun extractZipToDownloads(
        context: Context,
        uriString: String?,
        archiveDisplayName: String,
        safTreeUri: String?
    ): Result<ArchiveExtractResult> = withContext(Dispatchers.IO) {
        runCatching {
            val stream = openInputStream(context, uriString)
                ?: throw IllegalStateException("Archive file is unavailable or moved")
            val archiveStem = FormatUtils.sanitizeFilename(
                archiveDisplayName.substringBeforeLast('.').ifBlank { "archive" }
            )
            val virtualRoot = File(context.cacheDir, "zip_virtual_root")
            val parsedTreeUri = safTreeUri?.let { runCatching { Uri.parse(it) }.getOrNull() }
                ?.takeIf { SafManager.isPermissionGranted(context, it) }

            var extractedCount = 0
            var totalBytes = 0L
            val buffer = ByteArray(64 * 1024)

            stream.use { raw ->
                ZipInputStream(BufferedInputStream(raw)).use { zis ->
                    while (true) {
                        val entry = zis.nextEntry ?: break
                        if (entry.isDirectory) {
                            zis.closeEntry()
                            continue
                        }
                        if (resolveSafeExtractPath(virtualRoot, entry.name) == null) {
                            zis.closeEntry()
                            continue
                        }
                        val rel = entry.name.replace('\\', '/').trimStart('/')
                        val rawParent = rel.substringBeforeLast('/', "")
                        val cleanParent = SafManager.sanitizeRelativeSubfolder(rawParent)
                        val leafName = FormatUtils.sanitizeFilename(rel.substringAfterLast('/'))
                        val subfolder = if (cleanParent == null) archiveStem else "$archiveStem/$cleanParent"
                        val mime = SafManager.resolveMimeType(leafName, null)

                        val outUri: Uri? = if (parsedTreeUri != null) {
                            val safeName = FormatUtils.nextAutoRenameFilename(
                                leafName,
                                SafManager.listExistingNames(context, parsedTreeUri, subfolder)
                            )
                            SafManager.createTargetFile(context, parsedTreeUri, safeName, mime, subfolder)
                        } else {
                            SafManager.ensurePublicFetchBirdDirectory(context, subfolder)
                            SafManager.createPublicDownloadEntry(context, leafName, mime, subfolder)
                        }

                        if (outUri != null) {
                            try {
                                val out = context.contentResolver.openOutputStream(outUri, "w")
                                    ?: throw IllegalStateException("Failed to open output for $leafName")
                                out.use { os ->
                                    var entryBytes = 0L
                                    while (true) {
                                        val read = zis.read(buffer)
                                        if (read == -1) break
                                        os.write(buffer, 0, read)
                                        entryBytes += read
                                    }
                                    os.flush()
                                    totalBytes += entryBytes
                                }
                                if (parsedTreeUri == null) {
                                    SafManager.finalizePublicDownloadEntry(context, outUri)
                                }
                                extractedCount++
                            } catch (t: Throwable) {
                                SafManager.deleteDocument(context, outUri)
                                throw t
                            }
                        }
                        zis.closeEntry()
                    }
                }
            }

            if (extractedCount == 0) {
                throw IllegalStateException("No extractable files found inside archive")
            }

            val folderLabel = if (parsedTreeUri != null) {
                "${SafManager.describeTreeUri(parsedTreeUri)}/$archiveStem"
            } else {
                "${SafManager.DEFAULT_PUBLIC_DISPLAY_PATH}/$archiveStem"
            }
            ArchiveExtractResult(
                extractedCount = extractedCount,
                totalBytes = totalBytes,
                targetFolderLabel = folderLabel
            )
        }
    }

    private fun openInputStream(context: Context, uriString: String?): InputStream? {
        val raw = uriString?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val uri = Uri.parse(raw)
        return when (uri.scheme?.lowercase(Locale.ROOT)) {
            "content" -> runCatching { context.contentResolver.openInputStream(uri) }.getOrNull()
            "file" -> uri.path?.let { path ->
                val f = File(path)
                if (f.isFile && f.canRead()) FileInputStream(f) else null
            }
            else -> {
                val f = File(raw)
                if (f.isFile && f.canRead()) FileInputStream(f) else null
            }
        }
    }
}
