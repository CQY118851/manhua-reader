package com.dsh.manhua

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/**
 * 公共 Download 目录读写。
 * Android 10（API 29）起启用分区存储，直接 File 写 Download 会被拒绝；
 * 这里在 API 29+ 统一走 MediaStore.Downloads，低版本仍用 File。
 */
object DownloadStore {
    const val MIME_TXT = "text/plain"
    const val MIME_ZIP = "application/zip"

    class BackupItem(@JvmField val name: String, @JvmField val uri: Uri, @JvmField val modified: Long)

    @JvmStatic
    @Throws(Exception::class)
    fun writeBytes(ctx: Context, name: String, mime: String, data: ByteArray): String =
        writeStream(ctx, name, mime) { out -> out.write(data) }

    /** 写入 Download；返回实际显示的文件名（MediaStore 遇到重名可能自动改名） */
    @JvmStatic
    @Throws(Exception::class)
    fun writeStream(ctx: Context, name: String, mime: String, writer: (OutputStream) -> Unit): String {
        if (Build.VERSION.SDK_INT >= 29) {
            val resolver = ctx.contentResolver
            val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val cv = ContentValues()
            cv.put(MediaStore.Downloads.DISPLAY_NAME, name)
            cv.put(MediaStore.Downloads.MIME_TYPE, mime)
            cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            cv.put(MediaStore.Downloads.IS_PENDING, 1)
            val uri: Uri = resolver.insert(collection, cv)
                ?: throw java.io.IOException("无法在 Download 创建文件")
            try {
                val out = resolver.openOutputStream(uri)
                if (out == null) throw java.io.IOException("无法打开下载文件")
                out.use { writer(it) }
                cv.clear()
                cv.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, cv, null, null)
            } catch (e: Exception) {
                try { resolver.delete(uri, null, null) } catch (_: Exception) { }
                throw e
            }
            try {
                resolver.query(uri, arrayOf(MediaStore.Downloads.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) return c.getString(0) ?: name
                }
            } catch (_: Exception) { }
            return name
        }
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        if (!dir.exists()) dir.mkdirs()
        File(dir, name).outputStream().use { writer(it) }
        return name
    }

    @JvmStatic
    fun listBackups(ctx: Context): List<BackupItem> {
        val out = ArrayList<BackupItem>()
        if (Build.VERSION.SDK_INT >= 29) {
            val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val cols = arrayOf(
                MediaStore.Downloads._ID,
                MediaStore.Downloads.DISPLAY_NAME,
                MediaStore.Downloads.DATE_MODIFIED
            )
            val sel = MediaStore.Downloads.DISPLAY_NAME + " LIKE ?"
            try {
                ctx.contentResolver.query(
                    collection, cols, sel, arrayOf("manhua-backup-%.zip"),
                    MediaStore.Downloads.DATE_MODIFIED + " DESC"
                )?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getLong(0)
                        val nm = c.getString(1) ?: continue
                        if (!nm.startsWith("manhua-backup-") || !nm.endsWith(".zip")) continue
                        out.add(BackupItem(nm, ContentUris.withAppendedId(collection, id), c.getLong(2) * 1000L))
                    }
                }
            } catch (_: Exception) { }
            return out
        }
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val zips = dir.listFiles { _, n -> n.startsWith("manhua-backup-") && n.endsWith(".zip") }
        if (zips != null) {
            val list = zips.toMutableList()
            list.sortWith(Comparator { x: File, y: File -> java.lang.Long.compare(y.lastModified(), x.lastModified()) })
            for (f in list) out.add(BackupItem(f.name, Uri.fromFile(f), f.lastModified()))
        }
        return out
    }

    @JvmStatic
    fun open(ctx: Context, item: BackupItem): InputStream? =
        try { ctx.contentResolver.openInputStream(item.uri) } catch (_: Exception) { null }
}
