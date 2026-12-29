package com.dsh.manhua

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Iterator

/** 本地数据：书架、缓存书籍、配置、图源（Kotlin 重构） */
class Store(ctx: Context) {

    @JvmField val dataDir: File = File(ctx.filesDir, "data").apply { mkdirs() }
    @JvmField val imgDir: File = File(dataDir, "imgcache").apply { mkdirs() }
    @JvmField val booksDir: File = File(dataDir, "books").apply { mkdirs() }
    @JvmField val sources: Sources = Sources(dataDir)

    // ---------- 小说书架 ----------
    fun novelShelf(): JSONArray {
        try {
            val f = File(dataDir, "novels.json")
            if (!f.exists()) return JSONArray()
            val a = JSONArray(readAll(f))
            val out = JSONArray()
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                if (o.optString("url", "").isEmpty()) continue
                out.put(o)
            }
            return out
        } catch (e: Exception) { return JSONArray() }
    }

    fun saveNovelShelf(arr: JSONArray) {
        try { write(File(dataDir, "novels.json"), arr.toString()) } catch (e: Exception) { }
    }

    fun addNovelShelf(item: JSONObject) {
        val cur = novelShelf()
        val out = JSONArray()
        var found = false
        for (i in 0 until cur.length()) {
            val x = cur.optJSONObject(i) ?: continue
            if (item.optString("url") == x.optString("url")) {
                try {
                    val m = JSONObject(x.toString())
                    val it = item.keys()
                    while (it.hasNext()) {
                        val k = it.next()
                        val v = item.get(k)
                        if (v is String && v.isEmpty()) continue
                        m.put(k, v)
                    }
                    out.put(m)
                } catch (e: Exception) { out.put(x) }
                found = true
            } else out.put(x)
        }
        if (!found) out.put(item)
        saveNovelShelf(out)
    }

    fun removeNovelShelf(url: String) {
        val cur = novelShelf()
        val out = JSONArray()
        for (i in 0 until cur.length()) {
            val x = cur.optJSONObject(i) ?: continue
            if (url == x.optString("url")) continue
            out.put(x)
        }
        saveNovelShelf(out)
    }

    // ---------- 书签 ----------
    fun bookmarks(): JSONArray {
        try {
            val f = File(dataDir, "bookmarks.json")
            if (!f.exists()) return JSONArray()
            return JSONArray(readAll(f))
        } catch (e: Exception) { return JSONArray() }
    }

    fun saveBookmarks(arr: JSONArray) {
        try { write(File(dataDir, "bookmarks.json"), arr.toString()) } catch (e: Exception) { }
    }

    /** 加/删书签（按 bookUrl + 章节地址 唯一） */
    fun toggleBookmark(bookUrl: String, bookName: String?, chapUrl: String, chapName: String?, idx: Int, snippet: String?): Boolean {
        val cur = bookmarks()
        val out = JSONArray()
        var removed = false
        for (i in 0 until cur.length()) {
            val o = cur.optJSONObject(i) ?: continue
            if (bookUrl == o.optString("book") && chapUrl == o.optString("curl")) {
                removed = true
                continue
            }
            out.put(o)
        }
        if (!removed) {
            try {
                val o = JSONObject()
                o.put("book", bookUrl)
                o.put("bookName", bookName ?: "")
                o.put("curl", chapUrl)
                o.put("name", chapName ?: "")
                o.put("idx", idx)
                o.put("snippet", snippet ?: "")
                o.put("t", System.currentTimeMillis())
                out.put(o)
            } catch (e: Exception) { }
        }
        saveBookmarks(out)
        return !removed
    }

    fun isBookmarked(bookUrl: String, chapUrl: String): Boolean {
        val a = bookmarks()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i)
            if (o != null && bookUrl == o.optString("book") && chapUrl == o.optString("curl")) return true
        }
        return false
    }

    // ---------- 阅读历史 ----------
    fun readHistory(): JSONArray {
        try {
            val f = File(dataDir, "read-history.json")
            if (!f.exists()) return JSONArray()
            return JSONArray(readAll(f))
        } catch (e: Exception) { return JSONArray() }
    }

    /** 记录最近阅读（按书籍去重，最多 30 条，最新在前） */
    fun addHistory(bookUrl: String?, bookName: String?, chapName: String?, idx: Int) {
        if (bookUrl.isNullOrEmpty()) return
        try {
            val cur = readHistory()
            val out = JSONArray()
            val me = JSONObject()
            me.put("book", bookUrl)
            me.put("bookName", bookName ?: "")
            me.put("chapName", chapName ?: "")
            me.put("idx", idx)
            me.put("t", System.currentTimeMillis())
            out.put(me)
            for (i in 0 until cur.length()) {
                val o = cur.optJSONObject(i) ?: continue
                if (bookUrl == o.optString("book")) continue
                if (out.length() >= 30) break
                out.put(o)
            }
            write(File(dataDir, "read-history.json"), out.toString())
        } catch (e: Exception) { }
    }

    // ---------- 搜索历史 ----------
    fun searchHistory(): JSONArray {
        try {
            return JSONArray(readAll(File(dataDir, "search-history.json")))
        } catch (e: Exception) { return JSONArray() }
    }

    fun addSearchHistory(key: String?) {
        if (key == null || key.trim().isEmpty()) return
        val k = key.trim()
        val cur = searchHistory()
        val out = JSONArray()
        out.put(k)
        for (i in 0 until cur.length()) {
            val x = cur.optString(i, "")
            if (x.isEmpty() || x == k) continue
            if (out.length() >= 20) break
            out.put(x)
        }
        try { write(File(dataDir, "search-history.json"), out.toString()) } catch (e: Exception) { }
    }

    fun clearSearchHistory() {
        try { write(File(dataDir, "search-history.json"), "[]") } catch (e: Exception) { }
    }

    // ---------- 阅读进度 ----------
    fun novelProgress(): JSONObject {
        try {
            val f = File(dataDir, "novel-progress.json")
            if (!f.exists()) return JSONObject()
            return JSONObject(readAll(f))
        } catch (e: Exception) { return JSONObject() }
    }

    fun saveNovelProgress(o: JSONObject) {
        try { write(File(dataDir, "novel-progress.json"), o.toString()) } catch (e: Exception) { }
    }

    fun shelf(): JSONArray {
        try {
            val f = File(dataDir, "shelf.json")
            if (!f.exists()) return JSONArray()
            return JSONArray(readAll(f))
        } catch (e: Exception) { return JSONArray() }
    }

    fun saveShelf(arr: JSONArray) {
        try { write(File(dataDir, "shelf.json"), arr.toString()) } catch (e: Exception) { }
    }

    /** 加入或更新书架 */
    fun addShelf(item: JSONObject) {
        val cur = shelf()
        var out = JSONArray()
        var found = false
        for (i in 0 until cur.length()) {
            val x = cur.optJSONObject(i) ?: continue
            if (item.optString("url") == x.optString("url")) {
                try {
                    val m = JSONObject(x.toString())
                    val it = item.keys()
                    while (it.hasNext()) { val k = it.next(); m.put(k, item.get(k)) }
                    out.put(m)
                } catch (e: Exception) { out.put(x) }
                found = true
            } else out.put(x)
        }
        if (!found) {
            val n = JSONArray()
            n.put(item)
            for (i in 0 until out.length()) n.put(out.opt(i))
            out = n
        }
        saveShelf(out)
    }

    fun removeShelf(url: String) {
        val cur = shelf()
        val out = JSONArray()
        for (i in 0 until cur.length()) {
            val x = cur.optJSONObject(i) ?: continue
            if (url != x.optString("url")) out.put(x)
        }
        saveShelf(out)
    }

    fun loadDownloads(): JSONArray {
        try {
            val f = File(dataDir, "downloads.json")
            if (!f.exists()) return JSONArray()
            return JSONArray(readAll(f))
        } catch (e: Exception) { return JSONArray() }
    }

    fun saveDownloads(arr: JSONArray) {
        try { write(File(dataDir, "downloads.json"), arr.toString()) } catch (e: Exception) { }
    }

    fun conf(): JSONObject {
        try {
            val f = File(dataDir, "conf.json")
            if (!f.exists()) return JSONObject()
            return JSONObject(readAll(f))
        } catch (e: Exception) { return JSONObject() }
    }

    fun saveConf(o: JSONObject) {
        try { write(File(dataDir, "conf.json"), o.toString()) } catch (e: Exception) { }
    }

    /** 缓存的详情+目录 */
    fun loadBook(url: String): JSONObject {
        try {
            val f = File(booksDir, bookHash(url) + ".json")
            if (!f.exists()) return JSONObject()
            return JSONObject(readAll(f))
        } catch (e: Exception) { return JSONObject() }
    }

    fun loadBookByHash(hash: String): JSONObject {
        try {
            val f = File(booksDir, hash + ".json")
            if (!f.exists()) return JSONObject()
            return JSONObject(readAll(f))
        } catch (e: Exception) { return JSONObject() }
    }

    fun saveBook(url: String, source: String, detail: JSONObject?, chapters: JSONArray?) {
        try {
            val o = JSONObject()
            o.put("url", url)
            o.put("source", source)
            if (detail != null) o.put("detail", detail)
            if (chapters != null) o.put("chapters", chapters)
            o.put("ts", System.currentTimeMillis())
            write(File(booksDir, bookHash(url) + ".json"), o.toString())
        } catch (e: Exception) { }
    }

    companion object {
        @JvmStatic
        @Throws(Exception::class)
        fun readAll(f: File): String {
            val ins = FileInputStream(f)
            val bo = ByteArrayOutputStream()
            val buf = ByteArray(16384)
            var n: Int
            while (ins.read(buf).also { n = it } > 0) bo.write(buf, 0, n)
            ins.close()
            return bo.toString("UTF-8")
        }

        @JvmStatic
        @Throws(Exception::class)
        fun writeBytes(f: File, data: ByteArray) {
            f.parentFile?.mkdirs()
            val fo = FileOutputStream(f)
            fo.write(data)
            fo.close()
        }

        @JvmStatic
        @Throws(Exception::class)
        fun write(f: File, s: String) {
            f.parentFile?.mkdirs()
            val fo = FileOutputStream(f)
            fo.write(s.toByteArray(Charsets.UTF_8))
            fo.close()
        }

        @JvmStatic
        fun md5(s: String): String {
            try {
                val md = MessageDigest.getInstance("MD5")
                val b = md.digest(s.toByteArray(Charsets.UTF_8))
                val sb = StringBuilder()
                for (x in b) sb.append(String.format("%02x", x))
                return sb.toString()
            } catch (e: Exception) { return Integer.toHexString(s.hashCode()) }
        }

        @JvmStatic
        fun bookHash(url: String?): String = md5(url ?: "").substring(0, 16)
    }
}
