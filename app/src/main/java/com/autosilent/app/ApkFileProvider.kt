package com.autosilent.app

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException

/**
 * Minimal framework-only, read-only APK content provider.
 * Exposes only cache/updates/update.apk through the app's .fileprovider authority.
 */
class ApkFileProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    private fun apkFile(): File {
        val ctx: Context = context ?: throw FileNotFoundException("Provider is not attached")
        val root = File(ctx.cacheDir, "updates").canonicalFile
        val file = File(root, "update.apk").canonicalFile
        if (file.parentFile != root || !file.isFile) throw FileNotFoundException("Update APK not found")
        return file
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r" || uri.path != "/updates/update.apk" ||
            uri.authority != "${context?.packageName}.fileprovider") {
            throw FileNotFoundException("Unsupported content URI")
        }
        return ParcelFileDescriptor.open(apkFile(), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    private fun validateUri(uri: Uri) {
        if (uri.path != "/updates/update.apk" ||
            uri.authority != "${context?.packageName}.fileprovider") {
            throw FileNotFoundException("Unsupported content URI")
        }
    }

    override fun getType(uri: Uri): String {
        validateUri(uri)
        return "application/vnd.android.package-archive"
    }
    override fun query(
        uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?
    ): Cursor {
        validateUri(uri)
        val file = apkFile()
        val columns = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val cursor = MatrixCursor(columns)
        cursor.addRow(columns.map { column ->
            when (column) {
                OpenableColumns.DISPLAY_NAME -> file.name
                OpenableColumns.SIZE -> file.length()
                else -> null
            }
        })
        return cursor
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()
    override fun update(
        uri: Uri, values: ContentValues?, selection: String?,
        selectionArgs: Array<out String>?
    ): Int = throw UnsupportedOperationException()
}
