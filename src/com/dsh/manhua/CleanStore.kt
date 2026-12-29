package com.dsh.manhua

import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 每章“多源对齐/本地大模型”的持久化结果，并把最终页面写回原离线缓存。
 * 对齐过的章节不重复查源；已复核的章节不重复跑模型。
 */
object CleanStore {
    private const val TAG = "ManhuaCleanStore"
    private const val CACHE_MARK = ".clean-cache-v1"
    private val migrationStarted = AtomicBoolean(false)
    @Volatile
    private var migrating = false

    private fun root(a: MainActivity): File = File(a.store.dataDir, "clean")

    private fun dir(a: MainActivity, bookUrl: String): File =
        File(root(a), Store.bookHash(bookUrl)).apply { mkdirs() }

    private fun safeKey(chKey: String): String {
        val safe = chKey.filter { it.isLetterOrDigit() || it == '_' || it == '-' }
        return if (safe.isEmpty()) Store.bookHash(chKey) else safe
    }

    private fun file(a: MainActivity, bookUrl: String, chKey: String): File =
        File(dir(a, bookUrl), safeKey(chKey) + ".json")

    private fun backupDir(a: MainActivity, bookHash: String, chKey: String): File =
        File(File(a.store.dataDir, "clean-originals"), bookHash + "/" + safeKey(chKey))

    private fun log(a: MainActivity, msg: String) {
        try {
            File(a.filesDir, "clean-cache.log").appendText(
                (System.currentTimeMillis() / 1000).toString() + " " + msg + "\n"
            )
        } catch (e: Exception) { }
        Log.i(TAG, msg)
    }

    private fun pageFiles(chapterDir: File): ArrayList<File> {
        val out = ArrayList<File>()
        val fs = chapterDir.listFiles() ?: return out
        for (f in fs) {
            if (!f.isFile) continue
            val n = f.name.lowercase()
            if (n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") || n.endsWith(".webp")) out.add(f)
        }
        out.sortWith(Comparator { x, y -> Integer.compare(AppUtils.num(x.name), AppUtils.num(y.name)) })
        return out
    }

    /** 优先复用对齐/模型阶段已经落盘的图片缓存，没有再联网下载。 */
    private fun imageBytes(a: MainActivity, bookHash: String, url: String, ref: String): ByteArray? {
        try {
            if (url.startsWith("file://")) {
                val f = File(url.substring(7))
                if (f.isFile && f.length() > 512) return f.readBytes()
                return null
            }
            val cache = File(File(a.store.imgDir, bookHash), Store.md5(url) + ".bin")
            if (cache.isFile && cache.length() > 512) {
                try {
                    val b = cache.readBytes()
                    if (b.size > 512) return b
                } catch (e: Exception) { }
            }
            return AppUtils.fetchBytes(url, ref, 6000, 12000)
        } catch (e: Exception) { return null }
    }

    /**
     * 把结果页面写回离线章节目录，覆盖原图片。
     * preserveReview=true 时，只为会被覆盖且被模型候选页引用的原图保留一份临时副本。
     * @return 实际覆盖的页数
     */
    private fun applyToCache(
        a: MainActivity,
        bookHash: String,
        chKey: String,
        images: JSONArray,
        refs: JSONObject,
        review: JSONArray,
        preserveReview: Boolean
    ): Int {
        val chapterDir = File(File(AppUtils.offlineDir(a), bookHash), chKey)
        if (!chapterDir.isDirectory) return 0
        val pages = pageFiles(chapterDir)
        if (pages.isEmpty() || pages.size != images.length()) {
            log(a, "cache skip $bookHash/$chKey pages=${pages.size} images=${images.length()}")
            return 0
        }
        if (preserveReview) {
            val bdir = backupDir(a, bookHash, chKey)
            for (i in 0 until review.length()) {
                val c = review.optJSONObject(i) ?: continue
                val page = c.optInt("page", -1)
                if (page < 0 || page >= pages.size) continue
                var aUrl = c.optString("aUrl", "")
                if (!aUrl.startsWith("file://")) continue
                val aFile = File(aUrl.substring(7))
                val pageFile = pages[page]
                if (aFile.absolutePath != pageFile.absolutePath) continue
                val target = images.optString(page, "")
                val willWrite = if (target.startsWith("file://")) {
                    val tf = File(target.substring(7))
                    tf.isFile && tf.absolutePath != pageFile.absolutePath
                } else target.isNotEmpty()
                if (!willWrite) continue
                val backup = File(bdir, pageFile.name)
                if (!backup.isFile) {
                    try {
                        Store.writeBytes(backup, pageFile.readBytes())
                    } catch (e: Exception) {
                        log(a, "backup fail $bookHash/$chKey/$page: ${e.message}")
                        continue
                    }
                }
                aUrl = "file://" + backup.absolutePath
                c.put("aUrl", aUrl)
            }
        }
        var changed = 0
        for (i in pages.indices) {
            val pageFile = pages[i]
            val target = images.optString(i, "")
            if (target.isEmpty()) continue
            if (target.startsWith("file://")) {
                val tf = File(target.substring(7))
                if (tf.absolutePath == pageFile.absolutePath) continue
                if (!tf.isFile || tf.length() <= 512) {
                    log(a, "page source missing $bookHash/$chKey/$i")
                    continue
                }
                try {
                    Store.writeBytes(pageFile, tf.readBytes())
                    images.put(i, "file://" + pageFile.absolutePath)
                    changed++
                } catch (e: Exception) {
                    log(a, "page copy fail $bookHash/$chKey/$i: ${e.message}")
                }
            } else {
                val ref = refs.optString(target, "")
                val bytes = imageBytes(a, bookHash, target, ref)
                if (bytes == null || bytes.size <= 512) {
                    log(a, "page download fail $bookHash/$chKey/$i $target")
                    continue
                }
                try {
                    Store.writeBytes(pageFile, bytes)
                    images.put(i, "file://" + pageFile.absolutePath)
                    changed++
                } catch (e: Exception) {
                    log(a, "page write fail $bookHash/$chKey/$i: ${e.message}")
                }
            }
        }
        return changed
    }

    private fun clearReview(review: JSONArray) {
        while (review.length() > 0) review.remove(0)
    }

    private fun clearReviewAndBackups(a: MainActivity, bookHash: String, chKey: String, review: JSONArray) {
        clearReview(review)
        try { AppUtils.deleteTree(backupDir(a, bookHash, chKey)) } catch (e: Exception) { }
    }

    @JvmStatic
    fun migrationInProgress(): Boolean = migrating

    @JvmStatic
    fun exists(a: MainActivity, bookUrl: String, chKey: String): Boolean {
        return try { file(a, bookUrl, chKey).isFile } catch (e: Exception) { false }
    }

    @JvmStatic
    fun load(a: MainActivity, bookUrl: String, chKey: String): JSONObject? {
        return try {
            val f = file(a, bookUrl, chKey)
            if (!f.isFile) return null
            val o = JSONObject(Store.readAll(f))
            val imgs = o.optJSONArray("images")
            if (imgs == null || imgs.length() == 0) null else o
        } catch (e: Exception) { null }
    }

    @JvmStatic
    fun saveAligned(
        a: MainActivity,
        bookUrl: String,
        chKey: String,
        images: JSONArray,
        refs: JSONObject,
        summary: String,
        review: JSONArray
    ): Boolean {
        return try {
            if (images.length() == 0) return false
            val bookHash = Store.bookHash(bookUrl)
            applyToCache(a, bookHash, chKey, images, refs, review, true)
            val o = JSONObject()
            o.put("images", images)
            o.put("refs", refs)
            o.put("summary", summary)
            o.put("review", review)
            o.put("modelReviewed", false)
            o.put("ts", System.currentTimeMillis())
            Store.write(file(a, bookUrl, chKey), o.toString())
            true
        } catch (e: Exception) { false }
    }

    @JvmStatic
    fun saveModelReviewed(
        a: MainActivity,
        bookUrl: String,
        chKey: String,
        images: JSONArray,
        refs: JSONObject,
        alignSummary: String,
        review: JSONArray,
        modelSummary: String
    ): Boolean {
        return try {
            if (images.length() == 0) return false
            val bookHash = Store.bookHash(bookUrl)
            applyToCache(a, bookHash, chKey, images, refs, review, false)
            clearReviewAndBackups(a, bookHash, chKey, review)
            val o = JSONObject()
            o.put("images", images)
            o.put("refs", refs)
            o.put("summary", alignSummary)
            o.put("review", review)
            o.put("modelReviewed", true)
            o.put("modelSummary", modelSummary)
            o.put("modelTs", System.currentTimeMillis())
            Store.write(file(a, bookUrl, chKey), o.toString())
            true
        } catch (e: Exception) { false }
    }

    private fun recordFiles(a: MainActivity): ArrayList<File> {
        val out = ArrayList<File>()
        val r = root(a)
        val dirs = r.listFiles() ?: return out
        for (d in dirs) {
            if (!d.isDirectory) continue
            val fs = d.listFiles() ?: continue
            for (f in fs) {
                if (f.isFile && f.name.endsWith(".json")) out.add(f)
            }
        }
        return out
    }

    /** 一次性把旧版本已经算好的对齐/模型结果写回离线缓存。 */
    private fun migrateExistingCaches(a: MainActivity, files: List<File>) {
        var recordCount = 0
        var pageCount = 0
        var failCount = 0
        val pool = Executors.newFixedThreadPool(minOf(8, files.size))
        try {
            val futures = ArrayList<java.util.concurrent.Future<IntArray>>()
            for (f in files) {
                futures.add(pool.submit(Callable<IntArray> {
                    try {
                        val o = JSONObject(Store.readAll(f))
                        val images = o.optJSONArray("images") ?: return@Callable intArrayOf(0, 0, 0)
                        val refs = o.optJSONObject("refs") ?: JSONObject()
                        val review = o.optJSONArray("review") ?: JSONArray()
                        val reviewed = isModelReviewed(o)
                        val bookHash = f.parentFile?.name ?: return@Callable intArrayOf(0, 0, 0)
                        val key = f.name.removeSuffix(".json")
                        val n = applyToCache(a, bookHash, key, images, refs, review, !reviewed)
                        if (reviewed) clearReviewAndBackups(a, bookHash, key, review)
                        o.put("images", images)
                        o.put("refs", refs)
                        o.put("review", review)
                        Store.write(f, o.toString())
                        intArrayOf(1, n, 0)
                    } catch (e: Exception) {
                        log(a, "migrate fail ${f.absolutePath}: ${e.message}")
                        intArrayOf(0, 0, 1)
                    }
                }))
            }
            for (f in futures) {
                try {
                    val r = f.get(10, TimeUnit.MINUTES)
                    recordCount += r[0]
                    pageCount += r[1]
                    failCount += r[2]
                } catch (e: Exception) {
                    failCount++
                    try { f.cancel(true) } catch (x: Exception) { }
                }
            }
        } finally {
            pool.shutdownNow()
        }
        try { Store.write(File(a.store.dataDir, CACHE_MARK), "1") } catch (e: Exception) { }
        log(a, "migrate done records=$recordCount pages=$pageCount fail=$failCount")
        a.ui.post {
            try {
                if (pageCount > 0) a.toast("已有对齐/模型结果已覆盖原缓存：$pageCount 页")
                else if (recordCount > 0) a.toast("已有对齐结果检查完成")
            } catch (e: Exception) { }
        }
    }

    @JvmStatic
    fun migrateExistingCachesAsync(a: MainActivity) {
        try {
            val mark = File(a.store.dataDir, CACHE_MARK)
            if (mark.exists()) return
            if (!migrationStarted.compareAndSet(false, true)) return
            val files = recordFiles(a)
            if (files.isEmpty()) {
                Store.write(mark, "1")
                migrationStarted.set(false)
                return
            }
            migrating = true
            a.ui.post { try { a.toast("正在把已有对齐结果写入本地缓存…") } catch (e: Exception) { } }
            Thread {
                try {
                    migrateExistingCaches(a, files)
                } catch (e: Exception) {
                    log(a, "migrate fatal: ${e.message}")
                } finally {
                    migrating = false
                    migrationStarted.set(false)
                }
            }.start()
        } catch (e: Exception) {
            migrating = false
            migrationStarted.set(false)
        }
    }

    @JvmStatic
    fun isModelReviewed(rec: JSONObject?): Boolean {
        return try { rec?.optBoolean("modelReviewed", false) ?: false } catch (e: Exception) { false }
    }

    /** 删除单本书的全部对齐/模型记录和模型候选原图备份。 */
    @JvmStatic
    fun deleteBook(a: MainActivity, bookHash: String) {
        if (bookHash.isEmpty()) return
        try { AppUtils.deleteTree(File(root(a), bookHash)) } catch (e: Exception) { }
        try { AppUtils.deleteTree(File(File(a.store.dataDir, "clean-originals"), bookHash)) } catch (e: Exception) { }
        try { AppUtils.deleteTree(File(File(a.store.dataDir, "clean-pages"), bookHash)) } catch (e: Exception) { }
    }

    /** 删除全部对齐/模型记录和原图备份；迁移标记保留，避免重复迁移旧记录。 */
    @JvmStatic
    fun deleteAll(a: MainActivity) {
        try { AppUtils.deleteTree(root(a)) } catch (e: Exception) { }
        try { AppUtils.deleteTree(File(a.store.dataDir, "clean-originals")) } catch (e: Exception) { }
        try { AppUtils.deleteTree(File(a.store.dataDir, "clean-pages")) } catch (e: Exception) { }
    }
}
