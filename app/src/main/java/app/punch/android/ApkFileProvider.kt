package app.punch.android

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException

/**
 * Minimal read-only file provider for the downloaded update APK, so Punch
 * needs no AndroidX FileProvider dependency.
 *
 * Only serves `*.apk` files from Punch's own Downloads/files folders, and
 * only to callers holding a URI grant (the system installer).
 */
class ApkFileProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String = "application/vnd.android.package-archive"

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val ctx = context ?: throw FileNotFoundException("No context")
        val name = uri.lastPathSegment ?: throw FileNotFoundException("No file name")
        if (!name.endsWith(".apk", ignoreCase = true) || name.contains("/") ||
            name.contains("\\") || name.contains("..")
        ) {
            throw FileNotFoundException("Not an APK: $name")
        }
        val candidates = listOfNotNull(
            ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),
            ctx.filesDir,
        )
        for (dir in candidates) {
            val file = File(dir, name)
            // Canonical-path check: never serve anything outside our folders.
            if (file.canonicalPath.startsWith(dir.canonicalPath + File.separator) &&
                file.isFile
            ) {
                return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            }
        }
        throw FileNotFoundException("APK not found: $name")
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0
}
