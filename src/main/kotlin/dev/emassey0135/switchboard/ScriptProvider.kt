package dev.emassey0135.switchboard

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException

/**
 * Serves the step aside scripts to Backtalk and SandFly, which ask the person before installing one. Not exported:
 * Switchboard grants the screen reader the one it opens. Named as they install (SandFly needs a .lua name).
 */
class ScriptProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val reader = find(uri) ?: throw FileNotFoundException(uri.toString())
        val ctx = context ?: throw FileNotFoundException(uri.toString())
        val name = reader.script ?: throw FileNotFoundException(uri.toString())
        val file = File(ctx.cacheDir, name)
        ctx.assets.open(name).use { input -> file.outputStream().use { input.copyTo(it) } }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?,
        order: String?): Cursor = MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME)).apply {
        find(uri)?.script?.let { addRow(arrayOf<Any>(it)) }
    }

    override fun getType(uri: Uri): String? = find(uri)?.scriptType

    private fun find(uri: Uri): Reader? = Reader.entries.firstOrNull { it.script != null && it.script == uri.lastPathSegment }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?): Int = 0

    companion object {
        internal fun uri(reader: Reader): Uri = Uri.parse("content://${BuildConfig.APPLICATION_ID}.scripts/${reader.script}")
    }
}
