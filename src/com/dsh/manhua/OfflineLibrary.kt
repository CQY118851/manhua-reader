package com.dsh.manhua

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/**
 * 已缓存内容汇总：把 files/data/offline 下的目录按书聚合，供“离线缓存”页和
 * “多源对齐/本地大模型”选择器共用。
 */
object OfflineLibrary {

    data class Chapter(
        val index: Int,
        val url: String,
        val name: String,
        val count: Int,
        val bytes: Long,
        val ts: Long,
        val dir: File
    )

    data class Book(
        val hash: String,
        val url: String,
        val source: String,
        val name: String,
        val cover: String,
        val ref: String,
        val detail: JSONObject,
        val toc: JSONArray,
        val chapters: List<Chapter>,
        val bytes: Long,
        val ts: Long
    )

    @JvmStatic
    fun scan(a: MainActivity): List<Book> {
        val root = AppUtils.offlineDir(a)
        val dirs = root.listFiles() ?: return emptyList()
        val shelfByHash = HashMap<String, JSONObject>()
        try {
            val sh = a.store.shelf()
            for (i in 0 until sh.length()) {
                val e = sh.optJSONObject(i) ?: continue
                shelfByHash[Store.bookHash(e.optString("url", ""))] = e
            }
        } catch (e: Exception) { }

        val out = ArrayList<Book>()
        for (bd in dirs) {
            if (!bd.isDirectory) continue
            val hash = bd.name
            val bj = try { a.store.loadBookByHash(hash) } catch (e: Exception) { JSONObject() }
            var detail = bj.optJSONObject("detail")
            if (detail == null || detail.length() == 0) detail = JSONObject()
            val toc = bj.optJSONArray("chapters") ?: JSONArray()
            val byHash = HashMap<String, Int>()
            for (i in 0 until toc.length()) {
                val c = toc.optJSONObject(i) ?: continue
                byHash[Store.bookHash(c.optString("url", ""))] = i
            }

            val chapters = ArrayList<Chapter>()
            var totalBytes = 0L
            var latest = 0L
            val cfs = bd.listFiles() ?: continue
            for (chd in cfs) {
                if (!chd.isDirectory) continue
                val metaFile = File(chd, "meta.json")
                if (!metaFile.isFile) continue
                val meta = try { JSONObject(Store.readAll(metaFile)) } catch (e: Exception) { continue }
                val count = meta.optInt("count", 0)
                if (count <= 0) continue
                val idx = byHash[chd.name] ?: -1
                val tocEntry = if (idx >= 0) toc.optJSONObject(idx) else null
                val name = meta.optString("name", "").ifEmpty {
                    tocEntry?.optString("name", "") ?: "第${idx + 1}话"
                }
                val chUrl = tocEntry?.optString("url", "") ?: ""
                var bytes = 0L
                val files = chd.listFiles()
                if (files != null) {
                    for (f in files) {
                        if (f.isFile && f.name != "meta.json") bytes += f.length()
                    }
                }
                val ts = meta.optLong("ts", 0L)
                chapters.add(Chapter(idx, chUrl, name, count, bytes, ts, chd))
                totalBytes += bytes
                if (ts > latest) latest = ts
            }
            if (chapters.isEmpty()) continue

            var url = bj.optString("url", "")
            var source = bj.optString("source", Bzmanga.SOURCE)
            var name = detail.optString("name", "").ifEmpty { detail.optString("title", "") }
            var cover = detail.optString("cover", "")
            var ref = detail.optString("ref", "")
            val sh = shelfByHash[hash]
            if (sh != null) {
                if (name.isEmpty()) name = sh.optString("name", "")
                if (cover.isEmpty()) cover = sh.optString("cover", "")
                if (url.isEmpty()) url = sh.optString("url", "")
                if (source.isEmpty()) source = sh.optString("source", Bzmanga.SOURCE)
                if (ref.isEmpty()) ref = sh.optString("ref", "")
            }
            if (name.isEmpty()) name = "未知书籍"

            val sorted = chapters.sortedWith(
                Comparator { x, y ->
                    val xi = if (x.index >= 0) x.index else Int.MAX_VALUE
                    val yi = if (y.index >= 0) y.index else Int.MAX_VALUE
                    if (xi != yi) Integer.compare(xi, yi) else java.lang.Long.compare(y.ts, x.ts)
                }
            )
            out.add(Book(hash, url, source, name, cover, ref, detail, toc, sorted, totalBytes, latest))
        }
        out.sortWith(Comparator { x, y -> java.lang.Long.compare(y.ts, x.ts) })
        return out
    }

    @JvmStatic
    fun sizeText(bytes: Long): String {
        if (bytes >= 1024L * 1024L * 1024L) {
            return String.format(Locale.US, "%.2f GB", bytes.toDouble() / (1024.0 * 1024.0 * 1024.0))
        }
        if (bytes >= 1024L * 1024L) {
            return String.format(Locale.US, "%.1f MB", bytes.toDouble() / (1024.0 * 1024.0))
        }
        if (bytes >= 1024L) return String.format(Locale.US, "%.1f KB", bytes.toDouble() / 1024.0)
        return "$bytes B"
    }
}
