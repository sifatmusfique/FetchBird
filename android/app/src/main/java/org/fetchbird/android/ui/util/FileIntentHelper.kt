package org.fetchbird.android.ui.util

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import org.fetchbird.android.storage.saf.SafManager
import java.io.File
import java.util.Locale

object FileIntentHelper {

    fun resolveShareableUri(context: Context, uriString: String?): Uri? {
        val raw = uriString?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val parsed = Uri.parse(raw)
        return when (parsed.scheme?.lowercase(Locale.ROOT)) {
            "content" -> parsed
            "file" -> parsed.path?.let { p ->
                val f = File(p)
                runCatching {
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
                }.getOrElse { parsed }
            }
            else -> runCatching {
                val f = File(raw)
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
            }.getOrNull()
        }
    }

    fun buildOpenIntent(
        context: Context,
        uriString: String?,
        displayName: String,
        contentType: String?
    ): Intent? {
        val uri = resolveShareableUri(context, uriString) ?: return null
        val mime = SafManager.resolveMimeType(displayName, contentType)
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildShareIntent(
        context: Context,
        uriString: String?,
        displayName: String,
        contentType: String?
    ): Intent? {
        val uri = resolveShareableUri(context, uriString) ?: return null
        val mime = SafManager.resolveMimeType(displayName, contentType)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, displayName)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, "Share $displayName").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun openDownloadedFile(
        context: Context,
        uriString: String?,
        displayName: String,
        contentType: String?
    ) {
        val intent = buildOpenIntent(context, uriString, displayName, contentType)
        if (intent == null) {
            Toast.makeText(context, "File location is unavailable", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "No app installed to open this file type", Toast.LENGTH_SHORT).show()
        } catch (_: SecurityException) {
            Toast.makeText(context, "File permission unavailable", Toast.LENGTH_SHORT).show()
        }
    }

    fun shareDownloadedFile(
        context: Context,
        uriString: String?,
        displayName: String,
        contentType: String?
    ) {
        val intent = buildShareIntent(context, uriString, displayName, contentType)
        if (intent == null) {
            Toast.makeText(context, "File location is unavailable", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(context, "Unable to share this file", Toast.LENGTH_SHORT).show()
        }
    }
}
