package com.dsh.manhua

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/** 简单的异步图片加载：内存缓存 + 磁盘缓存 + 网络（Kotlin 重构） */
class ImageLoader private constructor(private val dir: File, private val ua: String?) {

    private val mem: LruCache<String, Bitmap>
    private val pool = Executors.newFixedThreadPool(4)
    private val ui = Handler(Looper.getMainLooper())
    @JvmField
    var bookKey: String = ""

    init {
        val max = (Runtime.getRuntime().maxMemory() / 8).toInt()
        mem = object : LruCache<String, Bitmap>(max) {
            override fun sizeOf(key: String?, value: Bitmap): Int = value.byteCount
        }
    }

    fun clear() { mem.evictAll() }

    /** 加载图片到 ImageView（占位可传 0） */
    fun load(url: String?, referer: String?, iv: ImageView, placeHolder: Int) {
        if (url == null || url.isEmpty()) return
        val key = url
        iv.tag = key
        val b = mem.get(key)
        if (b != null) { iv.setImageBitmap(b); return }
        if (placeHolder != 0) iv.setImageResource(placeHolder) else iv.setImageDrawable(null)
        pool.execute {
            var bmp: Bitmap? = null
            try {
                val f = cacheFile(key)
                if (f.exists() && f.length() > 0) bmp = BitmapFactory.decodeFile(f.absolutePath)
                if (bmp == null) {
                    bmp = download(url, referer)
                    if (bmp != null) {
                        val fo = FileOutputStream(f)
                        bmp.compress(Bitmap.CompressFormat.JPEG, 88, fo)
                        fo.close()
                    }
                }
            } catch (e: Exception) { }
            val fb = bmp
            if (fb != null) mem.put(key, fb)
            ui.post { if (key == iv.tag && fb != null) iv.setImageBitmap(fb) }
        }
    }

    /** 同步下载（阅读器用），带磁盘缓存 */
    fun fetchSync(url: String, referer: String?): Bitmap? {
        try {
            val f = cacheFile(url)
            if (f.exists() && f.length() > 0) {
                val b = BitmapFactory.decodeFile(f.absolutePath)
                if (b != null) return b
            }
            val b = download(url, referer)
            if (b != null) {
                val fo = FileOutputStream(f)
                b.compress(Bitmap.CompressFormat.JPEG, 88, fo)
                fo.close()
            }
            return b
        } catch (e: Exception) { return null }
    }

    /** 指定缓存子目录加载（不改共享的 bookKey，线程安全） */
    fun loadIn(key: String, url: String?, referer: String?, iv: ImageView, placeHolder: Int) {
        if (url == null || url.isEmpty()) return
        val ck = "$key|$url"
        iv.tag = ck
        val b = mem.get(ck)
        if (b != null) { iv.setImageBitmap(b); return }
        if (placeHolder != 0) iv.setImageResource(placeHolder) else iv.setImageDrawable(null)
        pool.execute {
            var bmp: Bitmap? = null
            try {
                val f = cacheFileIn(key, url)
                if (f.exists() && f.length() > 0) bmp = BitmapFactory.decodeFile(f.absolutePath)
                if (bmp == null) {
                    bmp = download(url, referer)
                    if (bmp != null) {
                        val fo = FileOutputStream(f)
                        bmp.compress(Bitmap.CompressFormat.JPEG, 88, fo)
                        fo.close()
                    }
                }
            } catch (e: Exception) { }
            val fb = bmp
            if (fb != null) mem.put(ck, fb)
            ui.post { if (ck == iv.tag && fb != null) iv.setImageBitmap(fb) }
        }
    }

    /** 指定缓存子目录同步下载（下载线程用，线程安全） */
    fun fetchSyncIn(key: String, url: String, referer: String?): Bitmap? {
        try {
            val f = cacheFileIn(key, url)
            if (f.exists() && f.length() > 0) {
                val b = BitmapFactory.decodeFile(f.absolutePath)
                if (b != null) return b
            }
            val b = download(url, referer)
            if (b != null) {
                val fo = FileOutputStream(f)
                b.compress(Bitmap.CompressFormat.JPEG, 88, fo)
                fo.close()
            }
            return b
        } catch (e: Exception) { return null }
    }

    private fun cacheFileIn(key: String, url: String): File {
        val base = File(dir, key)
        base.mkdirs()
        return File(base, Store.md5(url) + ".bin")
    }

    private fun cacheFile(url: String): File {
        val base = if (bookKey.isEmpty()) dir else File(dir, bookKey)
        base.mkdirs()
        return File(base, Store.md5(url) + ".bin")
    }

    private fun download(url: String, referer: String?): Bitmap? {
        var c: HttpURLConnection? = null
        try {
            c = URL(AppUtils.fixImageUrl(url)).openConnection() as HttpURLConnection
            c.connectTimeout = 12000
            c.readTimeout = 25000
            c.setRequestProperty("User-Agent", ua ?: "Mozilla/5.0 (Linux; Android 14)")
            if (!referer.isNullOrEmpty()) c.setRequestProperty("Referer", referer)
            if (c.responseCode != 200) return null
            val ins = c.inputStream
            val bo = ByteArrayOutputStream()
            val buf = ByteArray(16384)
            var n: Int
            while (ins.read(buf).also { n = it } > 0) bo.write(buf, 0, n)
            ins.close()
            val data = bo.toByteArray()
            val o = BitmapFactory.Options()
            o.inJustDecodeBounds = true
            BitmapFactory.decodeByteArray(data, 0, data.size, o)
            var sample = 1
            while (o.outWidth / (sample * 2) > 1200 || o.outHeight / (sample * 2) > 1800) sample *= 2
            val o2 = BitmapFactory.Options()
            o2.inSampleSize = sample
            return BitmapFactory.decodeByteArray(data, 0, data.size, o2)
        } catch (e: Exception) {
            return null
        } finally {
            c?.disconnect()
        }
    }

    fun shutdown() { pool.shutdownNow() }

    companion object {
        private var instance: ImageLoader? = null

        @JvmStatic
        @Synchronized
        fun get(dir: File, ua: String?): ImageLoader {
            if (instance == null) instance = ImageLoader(dir, ua)
            return instance!!
        }
    }
}
